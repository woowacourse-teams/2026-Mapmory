package com.mapmory.backend.travelrecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mapmory.backend.IntegrationTest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 같은 회원이 같은 사진 키 묶음으로 저장을 다시 보내면 새 기록을 만들지 않고 처음 기록을 돌려준다(#783).
 *
 * <p>앱은 저장 응답을 못 받으면 결과를 모른 채 실패로 보여 주고, 사용자가 다시 누르면 같은 키가 온다.
 * 예전에는 이미 저장됐는데도 INVALID_OBJECT_KEY(400)라 실패로 보였다.
 */
class CreateRecordReplayAcceptanceTest extends IntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String accessToken;
    private String photoA;
    private String photoB;

    @BeforeEach
    void setUp() throws Exception {
        willReturn(true).given(uploadedObjectChecker).exists(anyString());
        accessToken = guestAccessToken();
        photoA = photoKeyOfLatestMember(UUID.randomUUID() + ".jpg");
        photoB = photoKeyOfLatestMember(UUID.randomUUID() + ".jpg");
    }

    @Test
    void 같은_사진_키로_다시_저장하면_처음_기록을_200으로_돌려주고_S3는_다시_확인하지_않는다() throws Exception {
        long recordId = idOf(create(accessToken, "도쿄 여행", photoA, photoB).andExpect(status().isCreated()));

        create(accessToken, "제목을 바꿔 다시 누름", photoB, photoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(recordId));

        assertThat(recordCountOfLatestMember()).isEqualTo(1);
        assertThat(titleOf(recordId)).isEqualTo("도쿄 여행");
        verify(uploadedObjectChecker, times(2)).exists(anyString());
    }

    @Test
    void v1으로_다시_저장해도_처음_기록을_돌려준다() throws Exception {
        long recordId = idOf(create(accessToken, "도쿄 여행", photoA).andExpect(status().isCreated()));

        mockMvc.perform(post("/api/v1/travel-records")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"countryCode": "JP", "title": "도쿄 여행", "startDate": "2026-08-01",
                                 "objectKeys": ["%s"]}
                                """.formatted(photoA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(recordId));
    }

    @Test
    void 사진_키가_일부만_같으면_지금처럼_거절한다() throws Exception {
        create(accessToken, "도쿄 여행", photoA, photoB).andExpect(status().isCreated());
        String photoC = photoKeyOfLatestMember(UUID.randomUUID() + ".jpg");

        create(accessToken, "도쿄 여행", photoA, photoC)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OBJECT_KEY"));
        create(accessToken, "도쿄 여행", photoA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OBJECT_KEY"));
        create(accessToken, "도쿄 여행", photoA, photoB, photoC)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OBJECT_KEY"));
        assertThat(recordCountOfLatestMember()).isEqualTo(1);
    }

    @Test
    void 다른_회원의_기록에_붙은_사진_키로는_그_기록을_돌려받지_못한다() throws Exception {
        create(accessToken, "도쿄 여행", photoA, photoB).andExpect(status().isCreated());
        String otherToken = guestAccessToken();

        create(otherToken, "도쿄 여행", photoA, photoB)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data").doesNotExist());
        assertThat(recordCountOfLatestMember()).isZero();
    }

    @Test
    void 같은_저장이_동시에_두_번_와도_기록은_하나이고_둘_다_성공한다() throws Exception {
        // 두 요청이 모두 "이미 있는 기록 없음"을 본 뒤 S3 확인에서 만나게 해, 둘 다 저장까지 가게 한다.
        // 사진 2장은 요청 안에서 동시에 확인하므로 요청 2개 × 사진 2장이 모두 들어와야 풀린다.
        // 그래서 200은 사전 판정이 아니라, 저장에서 진 쪽이 다시 판정한 결과다.
        CountDownLatch bothChecking = new CountDownLatch(4);
        willAnswer(invocation -> {
            bothChecking.countDown();
            if (!bothChecking.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("두 요청이 S3 확인에서 만나지 못했다");
            }
            return true;
        }).given(uploadedObjectChecker).exists(anyString());

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<MvcResult>> requests = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                requests.add(executor.submit(() -> create(accessToken, "도쿄 여행", photoA, photoB).andReturn()));
            }
            List<Integer> statuses = new ArrayList<>();
            List<Long> ids = new ArrayList<>();
            for (Future<MvcResult> request : requests) {
                MvcResult result = request.get(30, TimeUnit.SECONDS);
                statuses.add(result.getResponse().getStatus());
                ids.add(((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data.id")).longValue());
            }

            assertThat(statuses).containsExactlyInAnyOrder(201, 200);
            assertThat(ids.get(0)).isEqualTo(ids.get(1));
            assertThat(recordCountOfLatestMember()).isEqualTo(1);
            verify(uploadedObjectChecker, times(4)).exists(anyString());
        } finally {
            executor.shutdownNow();
        }
    }

    private ResultActions create(String token, String title, String... photoKeys) throws Exception {
        String photos = Arrays.stream(photoKeys)
                .map("{ \"objectKey\": \"%s\", \"capturedDate\": null }"::formatted)
                .collect(Collectors.joining(", "));
        return mockMvc.perform(post("/api/v2/travel-records")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"countryCode": "JP", "title": "%s", "startDate": "2026-08-01", "photos": [%s]}
                        """.formatted(title, photos)));
    }

    private long idOf(ResultActions actions) throws Exception {
        return ((Number) JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.data.id")).longValue();
    }

    private int recordCountOfLatestMember() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM travel_record WHERE member_id = (SELECT MAX(id) FROM member)", Integer.class);
    }

    private String titleOf(long recordId) {
        return jdbcTemplate.queryForObject("SELECT title FROM travel_record WHERE id = ?", String.class, recordId);
    }

    private String guestAccessToken() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login/guest"))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }
}
