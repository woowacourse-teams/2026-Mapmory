package com.mapmory.backend.group.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.auth.token.jwt.JwtProvider;
import com.mapmory.backend.group.api.AlbumUpdated;
import com.mapmory.backend.group.domain.TravelGroup;
import com.mapmory.backend.group.domain.TravelGroupRepository;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.travelrecord.api.ExpiringUrl;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.travelrecord.domain.ObjectKeys;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 앨범 흐름은 사진 URL 서명을 그룹 잠금 밖에서 한다. (#800, #803, 문서 21)
 *
 * <p>그룹 행은 서로 다른 사용자(최대 30명)가 같이 잠그는 유일한 곳이다. 잠금을 쥔 채 서명하면 몰린 요청이 그 시간만큼 더 줄을 선다
 * (dev: 앨범 담기 요청 177ms 중 DB 21ms, 나머지 대부분이 응답 조립과 서명).
 *
 * <p>#800에서는 응답(상세 조회 포함)을 모두 커밋 뒤에 만들었다. 그런데 커밋 뒤 커넥션을 다시 빌리다 실패하면 저장됐는데 503이 됐다.
 * 그래서 서명 전 상세(SQL 4개, CI 측정 p95 3.2ms, 기록 70개)는 쓰기 트랜잭션 안에서 만들고, 서명만 커밋 뒤에 한다
 * ({@code NoFalseFailureAfterCommitIntegrationTest}). 그룹 이름 바꾸기·초대 수락은 서명이 없어 응답 전체가 잠금 안이다.
 *
 * <p>확인 방법: 서명({@link com.mapmory.backend.travelrecord.infrastructure.RecordMediaUrlService#createViewUrl})하는 순간
 * 다른 커넥션으로 그룹 행을 {@code FOR UPDATE NOWAIT}로 잠가 본다. 잠금을 쥔 채 서명하면 MySQL이 바로 오류(3572)를 주고,
 * 커밋한 뒤 서명하면 잠긴다. 그냥 {@code FOR UPDATE}는 요청과 서로 기다리다 잠금 대기 한도가 지나서야 끝나므로 {@code NOWAIT}로 묻는다.
 *
 * <p>커밋 뒤 훅을 이 클래스에만 두므로 이 클래스는 컨텍스트를 따로 띄운다.
 */
@Import(GroupLockReleasedBeforeResponseIntegrationTest.AlbumUpdatedAfterCommitHook.class)
class GroupLockReleasedBeforeResponseIntegrationTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private TravelGroupRepository travelGroupRepository;

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private RegionRepository regionRepository;

    @Autowired
    private JwtProvider jwtProvider;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    private final ExecutorService otherConnection = Executors.newSingleThreadExecutor();
    private final List<String> probes = new CopyOnWriteArrayList<>();

    private Member jisu;
    private Member minho;
    private TravelGroup group;
    private Region seoul;

    @BeforeEach
    void setUp() {
        willAnswer(invocation -> new ExpiringUrl("https://cdn.test/" + invocation.getArgument(0), 300))
                .given(recordMediaUrlService).createViewUrl(anyString());
        jisu = socialMember("지수");
        minho = socialMember("민호");
        group = groupWith(jisu, minho);
        Long provinceId = jdbcTemplate.queryForObject(
                "SELECT id FROM region WHERE region_type = 'PROVINCE' ORDER BY id LIMIT 1", Long.class);
        seoul = regionRepository.findById(provinceId).orElseThrow();
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        AlbumUpdatedAfterCommitHook.clear();
        otherConnection.shutdownNow();
        assertThat(otherConnection.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("앨범에 기록을 담을 때 사진 URL을 서명하는 동안 그룹 잠금이 풀려 있다")
    void 앨범에_기록을_담을_때_서명하는_동안_그룹_잠금이_풀려_있다() throws Exception {
        Long albumId = openedAlbumId(jisu, record(jisu));
        TravelRecord minhoRecord = record(minho);
        probeGroupLockWhileSigning(group.getId());

        addEntry(minho, group.getId(), albumId, minhoRecord.getId()).andExpect(status().isCreated());

        assertGroupWasLockableWhileSigning();
    }

    @Test
    @DisplayName("앨범을 열 때 사진 URL을 서명하는 동안 그룹 잠금이 풀려 있다")
    void 앨범을_열_때_서명하는_동안_그룹_잠금이_풀려_있다() throws Exception {
        TravelRecord record = record(jisu);
        probeGroupLockWhileSigning(group.getId());

        open(jisu, group.getId(), record.getId()).andExpect(status().isCreated());

        assertGroupWasLockableWhileSigning();
    }

    @Test
    @DisplayName("앨범을 바꿀 때 사진 URL을 서명하는 동안 그룹 잠금이 풀려 있다")
    void 앨범을_바꿀_때_서명하는_동안_그룹_잠금이_풀려_있다() throws Exception {
        Long albumId = openedAlbumId(jisu, record(jisu));
        probeGroupLockWhileSigning(group.getId());

        mockMvc.perform(patch("/api/v1/groups/{groupId}/albums/{albumId}", group.getId(), albumId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(jisu))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"도쿄 봄\"}"))
                .andExpect(status().isOk());

        assertGroupWasLockableWhileSigning();
    }

    // 담기가 커밋된 직후 마지막 멤버가 나가 앨범이 지워진 경우. #800에서는 응답을 커밋 뒤에 읽어 404였다.
    // 이제 응답은 커밋 전에 만들므로, 담기는 성공했고 응답은 커밋한 순간의 앨범이다. 커밋 직후(AFTER_COMMIT) 다른 커넥션으로 앨범을 지워 그 틈을 만든다.
    @Test
    @DisplayName("담기를 커밋한 직후 앨범이 지워져도 담기는 성공이고 응답은 커밋한 순간의 앨범이다")
    void 담기를_커밋한_직후_앨범이_지워져도_담기는_성공이고_응답은_커밋한_순간의_앨범이다() throws Exception {
        Long albumId = openedAlbumId(jisu, record(jisu));
        TravelRecord minhoRecord = record(minho);
        AlbumUpdatedAfterCommitHook.runOnce(() -> onOtherConnection(() -> {
            jdbcTemplate.update("DELETE FROM album_entry WHERE album_id = ?", albumId);
            jdbcTemplate.update("DELETE FROM album WHERE id = ?", albumId);
            return null;
        }));

        addEntry(minho, group.getId(), albumId, minhoRecord.getId())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(albumId))
                .andExpect(jsonPath("$.data.entries.length()").value(2));
    }

    private void probeGroupLockWhileSigning(Long groupId) {
        willAnswer(invocation -> {
            probes.add(onOtherConnection(() -> tryLockNowait(groupId)));
            return new ExpiringUrl("https://cdn.test/" + invocation.getArgument(0), 300);
        }).given(recordMediaUrlService).createViewUrl(anyString());
    }

    private void assertGroupWasLockableWhileSigning() {
        assertThat(probes).isNotEmpty().allMatch("locked"::equals);
    }

    private String tryLockNowait(Long groupId) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id FROM travel_group WHERE id = ? FOR UPDATE NOWAIT")) {
                statement.setLong(1, groupId);
                statement.executeQuery().close();
                return "locked";
            } catch (SQLException exception) {
                return "busy(" + exception.getErrorCode() + ")";
            } finally {
                connection.rollback();
            }
        }
    }

    // 요청 스레드의 트랜잭션에 섞이지 않게 다른 스레드(다른 커넥션)에서 한다.
    private <T> T onOtherConnection(java.util.concurrent.Callable<T> work) {
        try {
            return otherConnection.submit(work).get(5, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private Member socialMember(String nickname) {
        Member member = Member.ofOAuth(AuthProvider.KAKAO, UUID.randomUUID().toString(), nickname, UUID.randomUUID());
        member.changeNickname(nickname);
        return memberRepository.save(member);
    }

    private TravelGroup groupWith(Member owner, Member... others) {
        LocalDateTime joinedAt = LocalDateTime.now().minusMinutes(others.length + 1);
        TravelGroup created = travelGroupRepository.save(TravelGroup.create("도쿄 친구들", owner.getId(), joinedAt));
        for (Member other : others) {
            joinedAt = joinedAt.plusMinutes(1);
            jdbcTemplate.update("INSERT INTO group_member (group_id, member_id, joined_at) VALUES (?, ?, ?)",
                    created.getId(), other.getId(), joinedAt);
        }
        jdbcTemplate.update("UPDATE travel_group SET member_count = ? WHERE id = ?", others.length + 1, created.getId());
        return created;
    }

    private TravelRecord record(Member member) {
        TravelRecord record = TravelRecord.of(member, seoul, "도쿄", "본문", LocalDate.of(2026, 3, 1), null, TODAY);
        record.synchronizeMedia(ObjectKeys.from(
                List.of("travel-records/" + member.getId() + "/" + UUID.randomUUID() + "-a.jpg")));
        return travelRecordRepository.save(record);
    }

    private Long openedAlbumId(Member member, TravelRecord record) throws Exception {
        String body = open(member, group.getId(), record.getId())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }

    private ResultActions open(Member member, Long groupId, Long travelRecordId) throws Exception {
        return mockMvc.perform(post("/api/v1/groups/{groupId}/albums", groupId)
                .header(HttpHeaders.AUTHORIZATION, bearer(member))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"travelRecordId\": " + travelRecordId + ", \"name\": \"도쿄\"}"));
    }

    private ResultActions addEntry(Member member, Long groupId, Long albumId, Long travelRecordId) throws Exception {
        return mockMvc.perform(post("/api/v1/groups/{groupId}/albums/{albumId}/entries", groupId, albumId)
                .header(HttpHeaders.AUTHORIZATION, bearer(member))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"travelRecordId\": " + travelRecordId + "}"));
    }

    private String bearer(Member member) {
        return "Bearer " + jwtProvider.issueAccessToken(member.getId());
    }

    /**
     * 앨범 쓰기가 커밋된 직후에 테스트가 정한 일을 한 번 한다. 정한 일이 없으면 아무것도 하지 않는다.
     * 쓰기와 응답 읽기 사이의 틈을 만들려고 쓴다.
     */
    @TestComponent
    static class AlbumUpdatedAfterCommitHook {

        private static final AtomicReference<Runnable> ACTION = new AtomicReference<>();

        static void runOnce(Runnable action) {
            ACTION.set(action);
        }

        static void clear() {
            ACTION.set(null);
        }

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        void afterCommit(AlbumUpdated event) {
            Runnable action = ACTION.getAndSet(null);
            if (action != null) {
                action.run();
            }
        }
    }
}
