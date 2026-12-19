package com.mapmory.backend.group.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.auth.token.jwt.JwtProvider;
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
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 그룹 흐름에서 사진 보기 URL 서명은 트랜잭션 밖(커넥션을 쥐지 않은 상태)에서 한다. 그룹 잠금 아래에서는 서명하지 않는다. (#802)
 *
 * <p>dev는 CloudFront 서명(RSA)을 쓴다. 30개 동시 담기에서 커넥션을 쥔 시간의 약 63%가 앨범 상세 읽기였고, 그 대부분이 커넥션을
 * 쥔 채 하는 서명이었다. 서명은 DB가 필요 없으니 데이터를 읽고 커넥션을 돌려준 뒤에 한다(기록 목록의 {@code signThumbnails}와 같다).
 *
 * <p>확인 방법: 서명할 때마다 그 순간 트랜잭션이 열려 있는지, 읽기 전용인지, 영속성 컨텍스트(커넥션)가 묶여 있는지를 남긴다.
 * {@code open-in-view: false}라 트랜잭션 밖에서는 아무것도 묶여 있지 않아야 한다.
 */
class AlbumMediaSigningOutsideTransactionIntegrationTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);
    private static final String OUTSIDE = "트랜잭션 밖";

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
    private EntityManagerFactory entityManagerFactory;

    private final List<String> signings = new CopyOnWriteArrayList<>();

    private Member jisu;
    private Member minho;
    private TravelGroup group;
    private Region seoul;

    @BeforeEach
    void setUp() {
        willAnswer(invocation -> {
            signings.add(whereSigned());
            return new ExpiringUrl("https://cdn.test/" + invocation.getArgument(0), 300);
        }).given(recordMediaUrlService).createViewUrl(anyString());
        jisu = socialMember("지수");
        minho = socialMember("민호");
        group = groupWith(jisu, minho);
        Long provinceId = jdbcTemplate.queryForObject(
                "SELECT id FROM region WHERE region_type = 'PROVINCE' ORDER BY id LIMIT 1", Long.class);
        seoul = regionRepository.findById(provinceId).orElseThrow();
    }

    @Test
    @DisplayName("앨범을 열 때 사진 URL 서명은 모두 트랜잭션 밖에서 한다")
    void 앨범을_열_때_사진_URL_서명은_모두_트랜잭션_밖에서_한다() throws Exception {
        TravelRecord record = record(jisu, "a.jpg", "b.jpg");
        signings.clear();

        open(jisu, record.getId()).andExpect(status().isCreated());

        assertSignedOnlyOutsideTransaction();
    }

    @Test
    @DisplayName("앨범에 담을 때 사진 URL 서명은 모두 트랜잭션 밖에서 한다")
    void 앨범에_담을_때_사진_URL_서명은_모두_트랜잭션_밖에서_한다() throws Exception {
        Long albumId = openedAlbumId(jisu, record(jisu, "a.jpg"));
        TravelRecord minhoRecord = record(minho, "b.jpg", "c.jpg");
        signings.clear();

        addEntry(minho, albumId, minhoRecord.getId()).andExpect(status().isCreated());

        assertSignedOnlyOutsideTransaction();
    }

    @Test
    @DisplayName("앨범을 바꿀 때 사진 URL 서명은 모두 트랜잭션 밖에서 한다")
    void 앨범을_바꿀_때_사진_URL_서명은_모두_트랜잭션_밖에서_한다() throws Exception {
        Long albumId = openedAlbumId(jisu, record(jisu, "a.jpg", "b.jpg"));
        signings.clear();

        mockMvc.perform(patch("/api/v1/groups/{groupId}/albums/{albumId}", group.getId(), albumId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(jisu))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"도쿄 봄\"}"))
                .andExpect(status().isOk());

        assertSignedOnlyOutsideTransaction();
    }

    @Test
    @DisplayName("앨범 상세를 조회할 때 사진 URL 서명은 모두 트랜잭션 밖에서 한다")
    void 앨범_상세를_조회할_때_사진_URL_서명은_모두_트랜잭션_밖에서_한다() throws Exception {
        Long albumId = openedAlbumId(jisu, record(jisu, "a.jpg", "b.jpg"));
        signings.clear();

        mockMvc.perform(get("/api/v1/groups/{groupId}/albums/{albumId}", group.getId(), albumId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(minho)))
                .andExpect(status().isOk());

        assertSignedOnlyOutsideTransaction();
    }

    // 앨범 상세를 고쳐도 "내 기록 맞나" 확인(findOwned)이 쓰기 트랜잭션 안에서 서명하면 남는다. 그 확인만 따로 본다.
    @Test
    @DisplayName("앨범을 열거나 담을 때 그룹 잠금을 쥔 쓰기 트랜잭션 안에서는 서명하지 않는다")
    void 앨범을_열거나_담을_때_그룹_잠금을_쥔_쓰기_트랜잭션_안에서는_서명하지_않는다() throws Exception {
        TravelRecord jisuRecord = record(jisu, "a.jpg");
        TravelRecord minhoRecord = record(minho, "b.jpg");
        signings.clear();

        Long albumId = openedAlbumId(jisu, jisuRecord);
        addEntry(minho, albumId, minhoRecord.getId()).andExpect(status().isCreated());

        assertThat(signings).isNotEmpty().noneMatch("쓰기 트랜잭션 안"::equals);
    }

    private void assertSignedOnlyOutsideTransaction() {
        assertThat(signings).isNotEmpty().allMatch(OUTSIDE::equals);
    }

    private String whereSigned() {
        boolean bound = TransactionSynchronizationManager.hasResource(entityManagerFactory);
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return bound ? "트랜잭션 없이 커넥션을 쥠" : OUTSIDE;
        }
        return TransactionSynchronizationManager.isCurrentTransactionReadOnly() ? "읽기 트랜잭션 안" : "쓰기 트랜잭션 안";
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

    private TravelRecord record(Member member, String... fileNames) {
        TravelRecord record = TravelRecord.of(member, seoul, "도쿄", "본문", LocalDate.of(2026, 3, 1), null, TODAY);
        record.synchronizeMedia(ObjectKeys.from(java.util.Arrays.stream(fileNames)
                .map(fileName -> "travel-records/" + member.getId() + "/" + UUID.randomUUID() + "-" + fileName)
                .toList()));
        return travelRecordRepository.save(record);
    }

    private Long openedAlbumId(Member member, TravelRecord record) throws Exception {
        String body = open(member, record.getId())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }

    private ResultActions open(Member member, Long travelRecordId) throws Exception {
        return mockMvc.perform(post("/api/v1/groups/{groupId}/albums", group.getId())
                .header(HttpHeaders.AUTHORIZATION, bearer(member))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"travelRecordId\": " + travelRecordId + ", \"name\": \"도쿄\"}"));
    }

    private ResultActions addEntry(Member member, Long albumId, Long travelRecordId) throws Exception {
        return mockMvc.perform(post("/api/v1/groups/{groupId}/albums/{albumId}/entries", group.getId(), albumId)
                .header(HttpHeaders.AUTHORIZATION, bearer(member))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"travelRecordId\": " + travelRecordId + "}"));
    }

    private String bearer(Member member) {
        return "Bearer " + jwtProvider.issueAccessToken(member.getId());
    }
}
