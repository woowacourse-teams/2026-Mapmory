package com.mapmory.backend.mapsummary.domain;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 저장된 지역별 기록 수를 지도에 칠할 지역으로 올려 센다(ADR 0009).
 *
 * <p>기록은 자기 지역, 바로 위 지역, 국가에 한 번씩 센다. 시·도 기록은 바로 위 지역과 국가가 같으므로 국가에 한 번만 센다.
 * 바로 위 지역이나 국가가 자기 자신이어도 두 번 세지 않는다. 기록 목록 필터(TravelRecordRepository.findByMemberIdInRegion)와 같은 포함 관계다.
 */
public final class RegionRollup {

    private RegionRollup() {
    }

    /**
     * @param recordCountsByRegionId 저장된 지역 ID별 기록 수. 계층에 있는 지역만 담아 부른다
     * @return 지도에 칠할 지역 ID별 기록 수. 기록이 닿지 않은 지역은 없다
     */
    public static Map<Long, Long> rollUp(Map<Long, Long> recordCountsByRegionId, RegionHierarchy hierarchy) {
        Map<Long, Long> totals = new HashMap<>();
        recordCountsByRegionId.forEach((regionId, recordCount) -> {
            for (Long target : targetsOf(regionId, hierarchy)) {
                totals.merge(target, recordCount, Long::sum);
            }
        });
        return Map.copyOf(totals);
    }

    private static Set<Long> targetsOf(Long regionId, RegionHierarchy hierarchy) {
        Set<Long> targets = new LinkedHashSet<>();
        targets.add(regionId);
        Long parentId = hierarchy.parentOf(regionId);
        if (parentId != null) {
            targets.add(parentId);
        }
        Long rootId = hierarchy.rootOf(regionId);
        if (rootId != null) {
            targets.add(rootId);
        }
        return targets;
    }
}
