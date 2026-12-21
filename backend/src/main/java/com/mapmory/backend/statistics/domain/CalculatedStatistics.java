package com.mapmory.backend.statistics.domain;

import java.util.List;

/**
 * @param visitedCountryCodes 기록이 닿은 국가 코드. 중복 없이 코드 순
 * @param topRegions          기록 수가 많은 묶음 지역 3개까지. 수 내림차순, 같으면 ID 오름차순
 */
public record CalculatedStatistics(
        long recordCount,
        long mediaCount,
        List<String> visitedCountryCodes,
        long visitedKoreaDistrictCount,
        List<RegionTotal> topRegions
) {

    public CalculatedStatistics {
        visitedCountryCodes = List.copyOf(visitedCountryCodes);
        topRegions = List.copyOf(topRegions);
    }

    public long visitedCountryCount() {
        return visitedCountryCodes.size();
    }

    public record RegionTotal(Long regionId, long recordCount) {
    }
}
