package com.mapmory.backend.statistics.domain;

import com.mapmory.backend.statistics.domain.CalculatedStatistics.RegionTotal;
import com.mapmory.backend.statistics.domain.StatisticsRegion.Level;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 저장된 지역별 기록 수와 사진 수로 여행 통계를 계산한다(ADR 0016).
 *
 * <ul>
 *   <li>기록의 국가는 국가(root)이고, 국가가 없으면 자기 자신이다(국가 기록).</li>
 *   <li>방문 국가는 기록이 닿은 국가 코드를 중복 없이 코드 순으로 모은 것이다.</li>
 *   <li>국내 시군구는 국가가 대한민국인 시군구 중 기록이 있는 곳의 개수다.</li>
 *   <li>상위 지역은 국내 시군구는 시·도로, 국내 시·도는 자기로, 그 밖(국내 국가 기록, 해외 전부)은 국가로 묶어
 *       기록 수 내림차순, 같으면 지역 ID 오름차순으로 3개까지다.</li>
 *   <li>계층에 없는 지역이나 국가의 기록은 모든 값에서 뺀다. 묶을 지역만 계층에 없으면 상위 지역에서만 뺀다.
 *       예전 쿼리가 region과 inner join해서 뺀 것과 같다.</li>
 * </ul>
 */
public final class TravelStatisticsCalculator {

    private static final int TOP_REGION_LIMIT = 3;
    private static final Comparator<RegionTotal> MOST_RECORDS_FIRST = Comparator
            .comparingLong(RegionTotal::recordCount).reversed()
            .thenComparing(RegionTotal::regionId);

    private TravelStatisticsCalculator() {
    }

    /**
     * @param recordCountsByRegionId 저장된 지역 ID별 기록 수
     * @param mediaCount             회원 기록에 달린 사진 수
     * @param regions                지역 계층
     * @param koreaCode              대한민국 국가 코드
     */
    public static CalculatedStatistics calculate(
            Map<Long, Long> recordCountsByRegionId,
            long mediaCount,
            Map<Long, StatisticsRegion> regions,
            String koreaCode
    ) {
        long recordCount = 0;
        Set<String> visitedCountryCodes = new TreeSet<>();
        long visitedKoreaDistrictCount = 0;
        Map<Long, Long> countsByGroup = new HashMap<>();

        for (Map.Entry<Long, Long> entry : recordCountsByRegionId.entrySet()) {
            StatisticsRegion region = regions.get(entry.getKey());
            if (region == null) {
                continue;
            }
            Long countryId = countryIdOf(region);
            StatisticsRegion country = regions.get(countryId);
            if (country == null) {
                continue;
            }
            long count = entry.getValue();
            boolean korea = koreaCode.equals(country.code());

            recordCount += count;
            visitedCountryCodes.add(country.code());
            if (korea && region.level() == Level.DISTRICT) {
                visitedKoreaDistrictCount++;
            }
            Long groupId = groupIdOf(region, countryId, korea);
            if (groupId != null && regions.containsKey(groupId)) {
                countsByGroup.merge(groupId, count, Long::sum);
            }
        }

        List<RegionTotal> topRegions = countsByGroup.entrySet().stream()
                .map(entry -> new RegionTotal(entry.getKey(), entry.getValue()))
                .sorted(MOST_RECORDS_FIRST)
                .limit(TOP_REGION_LIMIT)
                .toList();
        return new CalculatedStatistics(
                recordCount,
                mediaCount,
                List.copyOf(visitedCountryCodes),
                visitedKoreaDistrictCount,
                topRegions
        );
    }

    private static Long countryIdOf(StatisticsRegion region) {
        if (region.rootId() != null) {
            return region.rootId();
        }
        return region.id();
    }

    private static Long groupIdOf(StatisticsRegion region, Long countryId, boolean korea) {
        if (korea && region.level() == Level.DISTRICT) {
            return region.parentId();
        }
        if (korea && region.level() == Level.PROVINCE) {
            return region.id();
        }
        return countryId;
    }
}
