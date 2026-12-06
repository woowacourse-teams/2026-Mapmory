package com.mapmory.backend.travelrecord.statistics.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.mapmory.backend.common.cache.DeploymentCacheControl;
import com.mapmory.backend.common.cache.MemberCacheGenerations;
import com.mapmory.backend.travelrecord.statistics.model.TravelStatistics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import java.util.function.Supplier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 회원별 여행 통계를 서버 메모리에 둔다.
 *
 * <p>통계는 회원의 기록·사진을 모두 세는 쿼리 3개다. 인덱스로 필요한 행만 읽지만 비용이 회원 데이터 양에 비례한다
 * (기록 1만·사진 5만인 회원 약 77ms). 앱은 지도 화면을 열 때마다 부르므로 같은 회원의 반복 조회를 없앤다.
 *
 * <p>지도 요약·목록 캐시와 같은 규칙을 쓴다. 기록이 바뀌어 커밋되면 {@link TravelStatisticsCacheInvalidator}가
 * 그 회원의 세대를 올리고({@link MemberCacheGenerations}), 배포 중 우회({@link DeploymentCacheControl})를 따른다.
 */
@Component
@EnableConfigurationProperties(TravelStatisticsCacheProperties.class)
public class TravelStatisticsCache {

    static final String NAME = "travelStatistics";

    private final Cache<GenerationKey, TravelStatistics> cache;
    private final DeploymentCacheControl control;
    private final MemberCacheGenerations memberGenerations;

    public TravelStatisticsCache(TravelStatisticsCacheProperties properties, MeterRegistry meterRegistry,
                                 DeploymentCacheControl control) {
        this.control = control;
        this.memberGenerations = new MemberCacheGenerations(properties.timeToLive());
        this.cache = Caffeine.newBuilder()
                // 회원 하나에 항목 하나이고 크기가 비슷하다(나라 코드 목록 + 상위 지역 3개). 항목 수로 묶는다.
                .maximumSize(properties.maximumSize())
                .expireAfterWrite(properties.timeToLive())
                .recordStats()
                .build();
        CaffeineCacheMetrics.monitor(meterRegistry, cache, NAME);
    }

    public TravelStatistics get(Long memberId, Supplier<TravelStatistics> loader) {
        DeploymentCacheControl.Snapshot snapshot = control.snapshot();
        if (snapshot.bypass()) {
            return loader.get();
        }
        // 회원 세대는 DB를 읽기 전에 정한다. 그 뒤에 무효화되면 이 조회는 옛 세대 키에 들어가 다음 조회가 읽지 않는다.
        GenerationKey key = new GenerationKey(snapshot.generation(), memberGenerations.current(memberId), memberId);
        TravelStatistics result = cache.get(key, ignored -> loader.get());
        if (control.snapshot().generation() != snapshot.generation()) {
            cache.invalidate(key);
        }
        return result;
    }

    /**
     * 세대를 먼저 올려 이후 조회가 그전 항목을 읽지 않게 한다. 남은 항목은 메모리를 비우려고 지운다.
     */
    public void evictMember(Long memberId) {
        memberGenerations.advance(memberId);
        cache.asMap().keySet().removeIf(key -> key.memberId().equals(memberId));
    }

    long size() {
        cache.cleanUp();
        return cache.estimatedSize();
    }

    private record GenerationKey(long generation, long memberGeneration, Long memberId) {
    }
}
