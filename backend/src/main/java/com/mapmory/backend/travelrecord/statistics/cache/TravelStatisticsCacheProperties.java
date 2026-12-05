package com.mapmory.backend.travelrecord.statistics.cache;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "travel-record.statistics.cache")
public record TravelStatisticsCacheProperties(
        long maximumSize,
        Duration timeToLive
) {
    public TravelStatisticsCacheProperties {
        if (maximumSize < 1 || timeToLive == null || timeToLive.isNegative() || timeToLive.isZero()) {
            throw new IllegalArgumentException("여행 통계 캐시 설정이 올바르지 않습니다.");
        }
    }
}
