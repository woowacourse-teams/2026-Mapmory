package com.mapmory.backend.group.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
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
import com.mapmory.backend.member.api.MemberQuery;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 그룹 행을 잠그는 흐름은 쓰기와 판단만 잠금 아래에서 하고, 응답(그룹·앨범 상세)은 커밋 뒤에 만든다. (#800)
 *
 * <p>그룹 행은 서로 다른 사용자(최대 30명)가 같이 잠그는 유일한 곳이다. 응답을 잠금 안에서 만들면 앨범 상세(기록·사진 URL·닉네임)를
 * 만드는 동안에도 잠금을 쥐어, 몰린 요청이 그 시간만큼 더 줄을 선다(dev: 앨범 담기 요청 177ms 중 DB 21ms).
 *
 * <p>확인 방법: 다섯 흐름은 응답을 만들 때 모두 닉네임을 조회한다({@link MemberQuery#nicknamesOf}). 잠금 아래의 쓰기·판단에서는
 * 부르지 않는다. 그 순간 다른 커넥션으로 그룹 행을 {@code FOR UPDATE NOWAIT}로 잠가 본다. 잠금을 쥔 채 응답을 만들면
 * MySQL이 바로 오류(3572)를 주고, 커밋한 뒤 만들면 잠긴다. 그냥 {@code FOR UPDATE}는 요청과 서로 기다리다 잠금 대기 한도가
 * 지나서야 끝나므로 {@code NOWAIT}로 묻는다.
 *
 * <p>MemberQuery spy와 커밋 뒤 훅을 이 클래스에만 두므로 이 클래스는 컨텍스트를 따로 띄운다.
 */
@Import(GroupLockReleasedBeforeResponseIntegrationTest.AlbumUpdatedAfterCommitHook.class)
class GroupLockReleasedBeforeResponseIntegrationTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);

    @MockitoSpyBean
    private MemberQuery memberQuery;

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
    @DisplayName("앨범에 기록을 담을 때 응답을 만드는 동안 그룹 잠금이 풀려 있다")
    void 앨범에_기록을_담을_때_응답을_만드는_동안_그룹_잠금이_풀려_있다() throws Exception {
        Long albumId = openedAlbumId(jisu, record(jisu));
        TravelRecord minhoRecord = record(minho);
        probeGroupLockWhileBuildingResponse(group.getId());

        addEntry(minho, group.getId(), albumId, minhoRecord.getId()).andExpect(status().isCreated());

        assertGroupWasLockableWhileBuildingResponse();
    }

    @Test
    @DisplayName("앨범을 열 때 응답을 만드는 동안 그룹 잠금이 풀려 있다")
    void 앨범을_열_때_응답을_만드는_동안_그룹_잠금이_풀려_있다() throws Exception {
        TravelRecord record = record(jisu);
        probeGroupLockWhileBuildingResponse(group.getId());

        open(jisu, group.getId(), record.getId()).andExpect(status().isCreated());

        assertGroupWasLockableWhileBuildingResponse();
    }

    @Test
    @DisplayName("앨범을 바꿀 때 응답을 만드는 동안 그룹 잠금이 풀려 있다")
    void 앨범을_바꿀_때_응답을_만드는_동안_그룹_잠금이_풀려_있다() throws Exception {
        Long albumId = openedAlbumId(jisu, record(jisu));
        probeGroupLockWhileBuildingResponse(group.getId());

        mockMvc.perform(patch("/api/v1/groups/{groupId}/albums/{albumId}", group.getId(), albumId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(jisu))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"도쿄 봄\"}"))
                .andExpect(status().isOk());

        assertGroupWasLockableWhileBuildingResponse();
    }

    @Test
    @DisplayName("그룹 이름을 바꿀 때 응답을 만드는 동안 그룹 잠금이 풀려 있다")
    void 그룹_이름을_바꿀_때_응답을_만드는_동안_그룹_잠금이_풀려_있다() throws Exception {
        probeGroupLockWhileBuildingResponse(group.getId());

        mockMvc.perform(patch("/api/v1/groups/{groupId}", group.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(jisu))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"도쿄 가족\"}"))
                .andExpect(status().isOk());

        assertGroupWasLockableWhileBuildingResponse();
    }

    @Test
    @DisplayName("초대를 수락할 때 응답을 만드는 동안 그룹 잠금이 풀려 있다")
    void 초대를_수락할_때_응답을_만드는_동안_그룹_잠금이_풀려_있다() throws Exception {
        TravelGroup jisuOnly = groupWith(jisu);
        Member yuna = socialMember("유나");
        String code = JsonPath.read(mockMvc.perform(post("/api/v1/groups/{groupId}/invitations", jisuOnly.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(jisu)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.data.code");
        probeGroupLockWhileBuildingResponse(jisuOnly.getId());

        mockMvc.perform(post("/api/v1/invitations/{tokenOrCode}/accept", code)
                        .header(HttpHeaders.AUTHORIZATION, bearer(yuna)))
                .andExpect(status().isOk());

        assertGroupWasLockableWhileBuildingResponse();
    }

    // 담기가 커밋된 뒤 응답을 읽기 전에 마지막 멤버가 나가 앨범이 지워진 경우. 앨범이 지워지면 담은 항목도 함께 지워지므로
    // 지금 상태대로 404다(#800에서 정함). 커밋 직후(AFTER_COMMIT) 다른 커넥션으로 앨범을 지워 그 틈을 만든다.
    @Test
    @DisplayName("담기를 커밋한 뒤 응답을 읽기 전에 앨범이 지워지면 404다")
    void 담기를_커밋한_뒤_응답을_읽기_전에_앨범이_지워지면_404다() throws Exception {
        Long albumId = openedAlbumId(jisu, record(jisu));
        TravelRecord minhoRecord = record(minho);
        AlbumUpdatedAfterCommitHook.runOnce(() -> onOtherConnection(() -> {
            jdbcTemplate.update("DELETE FROM album_entry WHERE album_id = ?", albumId);
            jdbcTemplate.update("DELETE FROM album WHERE id = ?", albumId);
            return null;
        }));

        addEntry(minho, group.getId(), albumId, minhoRecord.getId())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ALBUM_NOT_FOUND"));
    }

    private void probeGroupLockWhileBuildingResponse(Long groupId) {
        willAnswer(invocation -> {
            probes.add(onOtherConnection(() -> tryLockNowait(groupId)));
            return invocation.callRealMethod();
        }).given(memberQuery).nicknamesOf(anyCollection());
    }

    private void assertGroupWasLockableWhileBuildingResponse() {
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
