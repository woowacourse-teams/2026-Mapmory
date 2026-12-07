package com.mapmory.backend.group.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.auth.token.jwt.JwtProvider;
import com.mapmory.backend.group.domain.TravelGroup;
import com.mapmory.backend.group.domain.TravelGroupRepository;
import com.mapmory.backend.member.AuthProvider;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.recordmedia.ExpiringUrl;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.travelrecord.domain.ObjectKeys;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 앨범 만들기에 선택 헤더 {@code Idempotency-Key}(UUID)를 붙이면, 같은 회원이 같은 키로 다시 보내도 앨범은 하나만 생긴다. (#804)
 *
 * <p>앨범은 한 기록으로 여럿을 만들 수 있어 자연 키가 없다. 그래서 응답을 못 받은 앱이 다시 보낸 것과 새로 만든 것을
 * 서버가 구별하려면 앱이 보낸 키가 필요하다. 다시 오면 처음 만든 앨범을 지금 상태로 201로 돌려준다.
 *
 * <p>헤더가 없으면 지금과 같다(매번 새 앨범). 범위는 (회원, 작업 종류, 키)라 다른 회원의 같은 키는 따로 센다.
 */
class AlbumCreateIdempotencyIntegrationTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 26);
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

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

    private final ExecutorService executor = Executors.newFixedThreadPool(2);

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
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    @DisplayName("같은 키로 두 번 앨범을 만들면 앨범은 하나이고 두 번째도 201로 같은 앨범을 돌려준다")
    void sameKeyTwiceCreatesOneAlbum() throws Exception {
        TravelRecord record = record(jisu);
        String key = UUID.randomUUID().toString();

        Long firstId = albumIdOf(open(jisu, record, "도쿄", key)
                .andExpect(status().isCreated()));
        open(jisu, record, "도쿄", key)
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        "/api/v1/groups/" + group.getId() + "/albums/" + firstId))
                .andExpect(jsonPath("$.data.id").value(firstId))
                .andExpect(jsonPath("$.data.name").value("도쿄"))
                .andExpect(jsonPath("$.data.entries.length()").value(1));

        assertThat(albumCountOf(group)).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 키로 동시에 두 번 앨범을 만들어도 앨범은 하나이고 둘 다 201로 같은 앨범을 돌려준다")
    void sameKeyConcurrentlyCreatesOneAlbum() throws Exception {
        TravelRecord record = record(jisu);
        String key = UUID.randomUUID().toString();
        CountDownLatch start = new CountDownLatch(1);
        Callable<MockHttpServletResponse> request = () -> {
            start.await();
            return mockMvc.perform(openRequest(jisu, record, "도쿄", key)).andReturn().getResponse();
        };

        Future<MockHttpServletResponse> first = executor.submit(request);
        Future<MockHttpServletResponse> second = executor.submit(request);
        start.countDown();
        MockHttpServletResponse firstResponse = first.get(10, TimeUnit.SECONDS);
        MockHttpServletResponse secondResponse = second.get(10, TimeUnit.SECONDS);

        assertThat(List.of(firstResponse.getStatus(), secondResponse.getStatus())).containsOnly(201);
        assertThat(albumIdOf(secondResponse)).isEqualTo(albumIdOf(firstResponse));
        assertThat(albumCountOf(group)).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 키에 다른 본문을 보내면 409 IDEMPOTENCY_KEY_REUSED이고 처음 앨범은 그대로다")
    void sameKeyWithDifferentBodyIsConflict() throws Exception {
        TravelRecord record = record(jisu);
        String key = UUID.randomUUID().toString();
        Long firstId = albumIdOf(open(jisu, record, "도쿄", key)
                .andExpect(status().isCreated()));

        open(jisu, record, "오사카", key)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        assertThat(albumCountOf(group)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM album WHERE id = ?", String.class, firstId))
                .isEqualTo("도쿄");
    }

    @Test
    @DisplayName("다른 회원이 같은 키로 앨범을 만들면 각자 만들어진다")
    void sameKeyFromAnotherMemberCreatesItsOwnAlbum() throws Exception {
        String key = UUID.randomUUID().toString();

        Long jisuAlbumId = albumIdOf(open(jisu, record(jisu), "도쿄", key)
                .andExpect(status().isCreated()));
        Long minhoAlbumId = albumIdOf(open(minho, record(minho), "도쿄", key)
                .andExpect(status().isCreated()));

        assertThat(minhoAlbumId).isNotEqualTo(jisuAlbumId);
        assertThat(albumCountOf(group)).isEqualTo(2);
    }

    @Test
    @DisplayName("키 없이 두 번 앨범을 만들면 지금처럼 두 개가 만들어진다")
    void withoutKeyEveryRequestCreatesAnAlbum() throws Exception {
        TravelRecord record = record(jisu);

        open(jisu, record, "도쿄", null).andExpect(status().isCreated());
        open(jisu, record, "도쿄", null).andExpect(status().isCreated());

        assertThat(albumCountOf(group)).isEqualTo(2);
    }

    @Test
    @DisplayName("키가 UUID 형식이 아니면 400이고 앨범을 만들지 않는다")
    void nonUuidKeyIsBadRequest() throws Exception {
        open(jisu, record(jisu), "도쿄", "not-a-uuid")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(IDEMPOTENCY_KEY));

        assertThat(albumCountOf(group)).isZero();
    }

    @Test
    @DisplayName("처음 만든 앨범이 지워진 뒤 같은 키로 다시 보내면 404 ALBUM_NOT_FOUND이고 새로 만들지 않는다")
    void sameKeyAfterAlbumRemovedIsNotFound() throws Exception {
        TravelRecord record = record(jisu);
        String key = UUID.randomUUID().toString();
        open(jisu, record, "도쿄", key).andExpect(status().isCreated());
        // 앨범의 하나뿐인 기록을 지우면 빈 앨범도 지워진다(AlbumEntryCleaner).
        mockMvc.perform(delete("/api/v1/travel-records/{id}", record.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(jisu)))
                .andExpect(status().isNoContent());
        assertThat(albumCountOf(group)).isZero();

        open(jisu, record, "도쿄", key)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ALBUM_NOT_FOUND"));

        assertThat(albumCountOf(group)).isZero();
    }

    private ResultActions open(Member member, TravelRecord record, String name, String key) throws Exception {
        return mockMvc.perform(openRequest(member, record, name, key));
    }

    private MockHttpServletRequestBuilder openRequest(Member member, TravelRecord record, String name, String key) {
        MockHttpServletRequestBuilder request = post("/api/v1/groups/{groupId}/albums", group.getId())
                .header(HttpHeaders.AUTHORIZATION, bearer(member))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"travelRecordId\": " + record.getId() + ", \"name\": \"" + name + "\"}");
        if (key != null) {
            request.header(IDEMPOTENCY_KEY, key);
        }
        return request;
    }

    private Long albumIdOf(ResultActions result) throws Exception {
        return albumIdOf(result.andReturn().getResponse());
    }

    private Long albumIdOf(MockHttpServletResponse response) throws Exception {
        return ((Number) JsonPath.read(response.getContentAsString(), "$.data.id")).longValue();
    }

    private long albumCountOf(TravelGroup travelGroup) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM album WHERE group_id = ?", Long.class,
                travelGroup.getId());
    }

    private Member socialMember(String nickname) {
        Member member = Member.ofOAuth(AuthProvider.KAKAO, UUID.randomUUID().toString(), nickname, UUID.randomUUID());
        member.changeNickname(nickname);
        return memberRepository.save(member);
    }

    private TravelGroup groupWith(Member owner, Member other) {
        LocalDateTime joinedAt = LocalDateTime.now().minusMinutes(2);
        TravelGroup created = travelGroupRepository.save(TravelGroup.create("도쿄 친구들", owner.getId(), joinedAt));
        jdbcTemplate.update("INSERT INTO group_member (group_id, member_id, joined_at) VALUES (?, ?, ?)",
                created.getId(), other.getId(), joinedAt.plusMinutes(1));
        jdbcTemplate.update("UPDATE travel_group SET member_count = 2 WHERE id = ?", created.getId());
        return created;
    }

    private TravelRecord record(Member member) {
        TravelRecord record = TravelRecord.of(member, seoul, "도쿄", "본문", LocalDate.of(2026, 3, 1), null, TODAY);
        record.synchronizeMedia(ObjectKeys.from(
                List.of("travel-records/" + member.getId() + "/" + UUID.randomUUID() + "-a.jpg")));
        return travelRecordRepository.save(record);
    }

    private String bearer(Member member) {
        return "Bearer " + jwtProvider.issueAccessToken(member.getId());
    }
}
