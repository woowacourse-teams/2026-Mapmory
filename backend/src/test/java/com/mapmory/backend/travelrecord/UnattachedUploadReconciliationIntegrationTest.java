package com.mapmory.backend.travelrecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.place.domain.PlaceDetails;
import com.mapmory.backend.place.domain.PlaceId;
import com.mapmory.backend.place.domain.PlaceProvider;
import com.mapmory.backend.recordmedia.ExpiringUrl;
import com.mapmory.backend.region.domain.RegionAddress;
import com.mapmory.backend.travelrecord.application.UnattachedUploadProperties;
import com.mapmory.backend.travelrecord.application.UnattachedUploadReconciliation;
import com.mapmory.backend.travelrecord.domain.OrphanedMediaRepository;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import com.mapmory.backend.upload.service.port.ObjectKeyGenerator;
import com.mapmory.backend.upload.service.port.UploadedObjectLister;
import com.mapmory.backend.upload.service.port.UploadedObjectLister.StoredObject;
import com.mapmory.backend.upload.service.port.UploadedObjectLister.StoredObjectPage;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 기록에 한 번도 붙지 않은 업로드를 찾아 정리 큐에 넣는다. (#186, ADR 0018)
 */
class UnattachedUploadReconciliationIntegrationTest extends IntegrationTest {

    private static final String GOOGLE_PLACE_ID = "ChIJTokyoTower";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private UnattachedUploadReconciliation configuredReconciliation;

    @Autowired
    private UploadedObjectLister uploadedObjectLister;

    @Autowired
    private ObjectKeyGenerator objectKeyGenerator;

    @Autowired
    private TravelRecordRepository travelRecordRepository;

    @Autowired
    private OrphanedMediaRepository orphanedMediaRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String accessToken;
    private Long memberId;
    private Instant old;

    @BeforeEach
    void setUp() throws Exception {
        willReturn(new PlaceDetails(PlaceId.from(GOOGLE_PLACE_ID), null, new RegionAddress("JP", null, List.of()),
                new PlaceProvider("GOOGLE", "Google Maps", "https://www.google.com/maps")))
                .given(googlePlacesClient).findDetails(PlaceId.from(GOOGLE_PLACE_ID), null);
        willReturn(true).given(uploadedObjectChecker).exists(anyString());
        willReturn(new ExpiringUrl("https://download.example/image.jpg", 300L))
                .given(recordMediaUrlService).createViewUrl(anyString());
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login/guest")).andExpect(status().isOk()).andReturn();
        accessToken = JsonPath.read(login.getResponse().getContentAsString(), "$.data.accessToken");
        memberId = memberRepository.findAll().stream().map(Member::getId).max(Long::compare).orElseThrow();
        old = clock.instant().minus(Duration.ofDays(8));
    }

    @Test
    void 기록에_붙은_키는_남기고_붙지_않은_오래된_키만_큐에_넣는다() throws Exception {
        String attached = photo("attached.jpg");
        String unattached = photo("unattached.jpg");
        String recent = photo("recent.jpg");
        createRecord(attached);
        givenListed(
                new StoredObject(attached, old),
                new StoredObject(unattached, old),
                new StoredObject(recent, clock.instant().minus(Duration.ofHours(1))));

        UnattachedUploadReconciliation.Result result = reconciliation(false).run();

        assertThat(queuedKeys()).containsExactly(unattached);
        assertThat(result.enqueued()).isEqualTo(1);
    }

    @Test
    void 나열한_뒤_기록에_붙은_키는_큐에_넣지_않는다() throws Exception {
        String attachedAfterListing = photo("late.jpg");
        willAnswer(invocation -> {
            StoredObjectPage page = new StoredObjectPage(List.of(new StoredObject(attachedAfterListing, old)), null);
            createRecord(attachedAfterListing);
            return page;
        }).given(uploadedObjectLister).list(null);

        reconciliation(false).run();

        assertThat(queuedKeys()).isEmpty();
        assertThat(attachedKeys()).containsExactly(attachedAfterListing);
    }

    /**
     * 나열과 DB 대조를 지난 뒤 큐에 넣기 직전에 기록에 붙는 경우다. 대조 결과를 믿지 않고, 큐에 넣는 쿼리가 직접 record_media를 본다.
     */
    @Test
    void 대조를_지난_뒤_기록에_붙은_키도_큐에_넣지_않는다() throws Exception {
        String key = photo("raced.jpg");
        assertThat(travelRecordRepository.findObjectKeysIn(List.of(key))).as("대조 시점에는 붙어 있지 않다").isEmpty();

        createRecord(key);

        assertThat(orphanedMediaRepository.enqueueIfUnattached(key)).isZero();
        assertThat(queuedKeys()).isEmpty();
    }

    @Test
    void 이미_큐에_있는_키는_다시_넣지_않는다() {
        String queued = photo("queued.jpg");
        jdbcTemplate.update("INSERT INTO orphaned_media (object_key) VALUES (?)", queued);
        givenListed(new StoredObject(queued, old));

        UnattachedUploadReconciliation.Result result = reconciliation(false).run();

        assertThat(queuedKeys()).containsExactly(queued);
        assertThat(result.candidates()).isZero();
    }

    @Test
    void dry_run이면_큐에_넣지_않는다() {
        givenListed(new StoredObject(photo("a.jpg"), old));
        UnattachedUploadReconciliation.Result result = reconciliation(true).run();

        assertThat(result.candidates()).isEqualTo(1);
        assertThat(queuedKeys()).isEmpty();
    }

    // 운영 첫 배포는 dry-run이어야 한다. 환경 변수를 빠뜨려도 큐에 넣지 않는다.
    @Test
    void 설정이_없으면_dry_run으로_돈다() {
        givenListed(new StoredObject(photo("a.jpg"), old));

        assertThat(configuredReconciliation.run().dryRun()).isTrue();
        assertThat(queuedKeys()).isEmpty();
    }

    private UnattachedUploadReconciliation reconciliation(boolean dryRun) {
        return new UnattachedUploadReconciliation(uploadedObjectLister, objectKeyGenerator, travelRecordRepository,
                orphanedMediaRepository, new UnattachedUploadProperties(true, dryRun, Duration.ofDays(7), 1000), clock);
    }

    private void givenListed(StoredObject... objects) {
        willReturn(new StoredObjectPage(List.of(objects), null)).given(uploadedObjectLister).list(null);
    }

    private String photo(String fileName) {
        return "mapmory/travel-records/" + memberId + "/" + fileName;
    }

    private void createRecord(String objectKey) throws Exception {
        mockMvc.perform(post("/api/v1/travel-records")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "도쿄 여행",
                                  "content": "기록 본문",
                                  "startDate": "2026-08-01",
                                  "objectKeys": ["%s"],
                                  "placeId": "%s"
                                }
                                """.formatted(objectKey, GOOGLE_PLACE_ID)))
                .andExpect(status().isCreated());
    }

    private List<String> queuedKeys() {
        return jdbcTemplate.queryForList("SELECT object_key FROM orphaned_media ORDER BY id", String.class);
    }

    private List<String> attachedKeys() {
        return jdbcTemplate.queryForList("SELECT object_key FROM record_media", String.class);
    }
}
