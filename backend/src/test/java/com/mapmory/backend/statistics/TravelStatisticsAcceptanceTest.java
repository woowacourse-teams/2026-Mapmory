package com.mapmory.backend.statistics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.travelrecord.api.ExpiringUrl;
import com.mapmory.backend.support.SqlStatementCounter;
import jakarta.persistence.EntityManagerFactory;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 여행 통계가 서버 캐시를 거쳐도 기록 변경 직후 바로 바뀌고, 다시 부르면 DB에 가지 않는지 API로 확인한다.
 *
 * <p>통계는 회원별 메모리 캐시에 남는다. 기록 변경 이벤트가 커밋된 뒤 그 회원 캐시를 지우지 않으면
 * 변경 뒤 조회부터 옛 수가 나온다.
 */
class TravelStatisticsAcceptanceTest extends IntegrationTest {

    private static final String STATISTICS_URL = "/api/v1/travel-records/statistics";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void 기록을_만들고_사진을_바꾸고_지우면_다음_통계에_바로_반영된다() throws Exception {
        String token = guestAccessToken();
        statistics(token)
                .andExpect(jsonPath("$.data.recordCount").value(0))
                .andExpect(jsonPath("$.data.mediaCount").value(0));

        long recordId = createRecord(token, body("종로 여행", newPhotoKey()));
        statistics(token)
                .andExpect(jsonPath("$.data.recordCount").value(1))
                .andExpect(jsonPath("$.data.mediaCount").value(1))
                .andExpect(jsonPath("$.data.visitedKoreaDistrictCount").value(1));

        mockMvc.perform(put("/api/v1/travel-records/" + recordId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("사진을 더한 여행", newPhotoKey(), newPhotoKey())))
                .andExpect(status().isOk());
        statistics(token)
                .andExpect(jsonPath("$.data.recordCount").value(1))
                .andExpect(jsonPath("$.data.mediaCount").value(2));

        mockMvc.perform(delete("/api/v1/travel-records/" + recordId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().is2xxSuccessful());
        statistics(token)
                .andExpect(jsonPath("$.data.recordCount").value(0))
                .andExpect(jsonPath("$.data.mediaCount").value(0));
    }

    @Test
    void 같은_회원이_다시_부르면_SQL을_보내지_않는다() throws Exception {
        String token = guestAccessToken();
        createRecord(token, body("종로 여행", newPhotoKey()));
        SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);

        long first = counter.count(() -> statisticsUnchecked(token));
        long second = counter.count(() -> statisticsUnchecked(token));

        // 쿼리 개수는 고정하지 않는다. 지역 계층을 처음 읽는 조회에는 지역 표 쿼리가 하나 더 붙어 실행 순서에 따라 달라진다.
        assertThat(first).as("첫 조회는 DB에서 읽는다").isPositive();
        assertThat(second).as("다시 부르면 캐시에서 나온다").isZero();
    }

    private ResultActions statistics(String token) throws Exception {
        return mockMvc.perform(get(STATISTICS_URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
    }

    private void statisticsUnchecked(String token) {
        try {
            statistics(token);
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private long createRecord(String token, String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/travel-records")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        Integer id = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return id.longValue();
    }

    private String body(String title, String... objectKeys) {
        return """
                {
                  "countryCode": "KR",
                  "provinceCode": "11",
                  "districtCode": "11110",
                  "title": "%s",
                  "content": "기록 본문",
                  "startDate": "2026-08-01",
                  "objectKeys": [%s]
                }
                """.formatted(title, String.join(", ", Arrays.stream(objectKeys)
                .map(key -> "\"" + key + "\"").toList()));
    }

    // 기록에는 사진이 1장 이상 있어야 한다. S3 확인은 통과시키고 조회 URL 서명은 대신한다.
    private String newPhotoKey() {
        willReturn(true).given(uploadedObjectChecker).exists(anyString());
        willReturn(new ExpiringUrl("https://download.example/photo.jpg", 300L))
                .given(recordMediaUrlService).createViewUrl(anyString());
        return photoKeyOfLatestMember(UUID.randomUUID() + ".jpg");
    }

    private String guestAccessToken() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login/guest"))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }
}
