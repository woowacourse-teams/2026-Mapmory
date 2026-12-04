package com.mapmory.backend.travelrecord.statistics.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.common.cache.DeploymentCacheControl;
import com.mapmory.backend.common.cache.DeploymentCacheEndpoint;
import com.mapmory.backend.travelrecord.statistics.model.TravelStatistics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("여행 통계 캐시")
class TravelStatisticsCacheTest {

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final TravelStatisticsCache cache = new TravelStatisticsCache(
            new TravelStatisticsCacheProperties(100, Duration.ofMinutes(30)),
            meterRegistry,
            new DeploymentCacheControl(DeploymentCacheControl.Mode.NORMAL)
    );

    @Test
    @DisplayName("같은 회원이 다시 부르면 DB를 다시 읽지 않는다")
    void returnsCachedStatisticsForSameMember() {
        AtomicInteger loads = new AtomicInteger();

        TravelStatistics first = cache.get(1L, () -> load(loads));
        TravelStatistics second = cache.get(1L, () -> load(loads));

        assertThat(loads).hasValue(1);
        assertThat(second).isEqualTo(first);
    }

    @Test
    @DisplayName("한 회원을 비우면 그 회원만 다시 읽고 다른 회원 캐시는 남는다")
    void evictsOnlyThatMember() {
        AtomicInteger loads = new AtomicInteger();

        cache.get(1L, () -> load(loads));
        cache.get(2L, () -> load(loads));
        cache.evictMember(1L);
        cache.get(1L, () -> load(loads));
        cache.get(2L, () -> load(loads));

        assertThat(loads).hasValue(3);
        assertThat(cache.size()).isEqualTo(2);
    }

    @Test
    @DisplayName("적중과 미스를 cache.gets 메트릭으로 남긴다")
    void recordsHitAndMiss() {
        AtomicInteger loads = new AtomicInteger();

        cache.get(1L, () -> load(loads));
        cache.get(1L, () -> load(loads));

        assertThat(meterRegistry.get("cache.gets").tag("cache", "travelStatistics").tag("result", "hit")
                .functionCounter().count()).isEqualTo(1.0);
        assertThat(meterRegistry.get("cache.gets").tag("cache", "travelStatistics").tag("result", "miss")
                .functionCounter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("회원 수가 상한을 넘으면 덜 쓰인 항목을 버려 상한 안으로 맞춘다")
    void evictsBySize() {
        TravelStatisticsCache small = new TravelStatisticsCache(
                new TravelStatisticsCacheProperties(3, Duration.ofMinutes(30)),
                new SimpleMeterRegistry(),
                new DeploymentCacheControl(DeploymentCacheControl.Mode.NORMAL)
        );

        for (long memberId = 1; memberId <= 10; memberId++) {
            small.get(memberId, () -> statistics(1));
        }

        assertThat(small.size()).isLessThanOrEqualTo(3);
    }

    /**
     * 조회가 DB에서 옛 값을 읽은 뒤 캐시에 넣기 전에, 같은 회원의 기록 생성이 커밋되고 무효화가 도는 경우다.
     * 조회를 loader 안에서 멈춰 이 순서를 고정한다. 세대로 막지 않으면 옛 통계가 TTL 동안 남는다.
     */
    @Test
    @DisplayName("무효화보다 먼저 시작한 조회가 늦게 끝나도 옛 값을 캐시에 남기지 않는다")
    void doesNotKeepLoadStartedBeforeEviction() throws Exception {
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch evicted = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<TravelStatistics> staleLoad = executor.submit(() -> cache.get(1L, () -> {
                loading.countDown();
                awaitEviction(evicted);
                return statistics(1);
            }));
            assertThat(loading.await(5, TimeUnit.SECONDS)).isTrue();

            cache.evictMember(1L);
            evicted.countDown();
            staleLoad.get(5, TimeUnit.SECONDS);

            assertThat(cache.get(1L, () -> statistics(2)).recordCount())
                    .as("무효화 뒤 조회는 새로 읽어야 한다").isEqualTo(2);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("조회 중에 배포 캐시 모드가 바뀌면 그 조회 결과를 남기지 않는다")
    void dropsLoadWhoseDeploymentGenerationChanged() {
        DeploymentCacheControl control = new DeploymentCacheControl(DeploymentCacheControl.Mode.NORMAL);
        DeploymentCacheEndpoint endpoint = new DeploymentCacheEndpoint(control);
        TravelStatisticsCache switching = new TravelStatisticsCache(
                new TravelStatisticsCacheProperties(100, Duration.ofMinutes(30)), new SimpleMeterRegistry(), control);

        TravelStatistics result = switching.get(1L, () -> {
            endpoint.changeMode(DeploymentCacheControl.Mode.BYPASS);
            return statistics(5);
        });

        assertThat(result.recordCount()).isEqualTo(5);
        assertThat(switching.size()).isZero();
    }

    // 무효화 신호를 받기 전에는 loader가 끝나면 안 된다. 그냥 지나가면 무효화보다 먼저 끝난 조회를 보게 되어 세대 없이도 통과한다.
    private static void awaitEviction(CountDownLatch evicted) {
        try {
            if (!evicted.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("loader가 무효화 신호를 받지 못했다");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("loader가 무효화 신호를 기다리다 중단됐다", exception);
        }
    }

    private static TravelStatistics load(AtomicInteger loads) {
        return statistics(loads.incrementAndGet());
    }

    private static TravelStatistics statistics(long recordCount) {
        return new TravelStatistics(recordCount, recordCount, 1, 0, List.of("KR"), List.of());
    }
}
