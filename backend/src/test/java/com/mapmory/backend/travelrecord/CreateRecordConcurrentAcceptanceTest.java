package com.mapmory.backend.travelrecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 같은 저장이 동시에 두 번 와도 기록은 하나이고, 늦은 쪽은 처음 기록을 200으로 받는다(#805).
 *
 * <p>앱이 응답을 기다리는 사이 사용자가 다시 누르면, 첫 요청이 커밋되기 전에 같은 사진 키 묶음이 한 번 더 온다.
 * 두 요청 모두 "이미 있는 기록 없음"을 본 뒤 저장 트랜잭션에서 만나게 하려고 S3 확인에서 서로를 기다리게 한다.
 * 사진 2장은 요청 안에서 동시에 확인하므로 요청 2개 × 사진 2장이 모두 들어와야 풀린다.
 *
 * <p>두 요청은 사진 키를 서로 반대 순서로 보낸다. 잠그지 않고 각자 INSERT하면 유일 인덱스 잠금이 엇갈려
 * 데드락이 날 수 있는 순서다(#846에서 한 번 통과, 한 번 실패). 겹치는 순간이 매번 생기지는 않아 여러 번 돌린다.
 */
class CreateRecordConcurrentAcceptanceTest extends IntegrationTest {

    private static final int ROUNDS = 20;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void 같은_저장이_동시에_두_번_와도_매번_201과_200을_받고_기록은_하나다() throws Exception {
        List<String> failures = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            String accessToken = guestAccessToken();
            String photoA = photoKeyOfLatestMember(UUID.randomUUID() + ".jpg");
            String photoB = photoKeyOfLatestMember(UUID.randomUUID() + ".jpg");
            CountDownLatch bothChecking = new CountDownLatch(4);
            willAnswer(invocation -> {
                bothChecking.countDown();
                if (!bothChecking.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("두 요청이 S3 확인에서 만나지 못했다");
                }
                return true;
            }).given(uploadedObjectChecker).exists(anyString());

            List<MvcResult> results = runAtOnce(
                    () -> create(accessToken, photoA, photoB),
                    () -> create(accessToken, photoB, photoA));

            List<Integer> statuses = results.stream().map(result -> result.getResponse().getStatus()).toList();
            List<Long> ids = results.stream().map(this::idOrNull).toList();
            int records = recordCountOfLatestMember();
            boolean ok = statuses.containsAll(List.of(201, 200))
                    && ids.get(0) != null && ids.get(0).equals(ids.get(1))
                    && records == 1;
            if (!ok) {
                failures.add("round %d: statuses=%s ids=%s records=%d".formatted(round, statuses, ids, records));
            }
        }

        assertThat(failures).as("%d번 중 실패한 경우", ROUNDS).isEmpty();
    }

    @SafeVarargs
    private List<MvcResult> runAtOnce(java.util.concurrent.Callable<MvcResult>... requests) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(requests.length);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcResult>> futures = new ArrayList<>();
        for (java.util.concurrent.Callable<MvcResult> request : requests) {
            futures.add(executor.submit(() -> {
                start.await();
                return request.call();
            }));
        }
        start.countDown();
        try {
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            futures.forEach(future -> future.cancel(true));
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private MvcResult create(String token, String... photoKeys) throws Exception {
        String photos = Arrays.stream(photoKeys)
                .map("{ \"objectKey\": \"%s\", \"capturedDate\": null }"::formatted)
                .collect(Collectors.joining(", "));
        return mockMvc.perform(post("/api/v2/travel-records")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"countryCode": "JP", "title": "도쿄 여행", "startDate": "2026-08-01", "photos": [%s]}
                                """.formatted(photos)))
                .andReturn();
    }

    private Long idOrNull(MvcResult result) {
        try {
            return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.data.id")).longValue();
        } catch (Exception exception) {
            return null;
        }
    }

    private int recordCountOfLatestMember() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM travel_record WHERE member_id = (SELECT MAX(id) FROM member)", Integer.class);
    }

    private String guestAccessToken() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login/guest"))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }
}
