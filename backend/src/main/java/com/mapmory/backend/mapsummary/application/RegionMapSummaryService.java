package com.mapmory.backend.mapsummary.application;

import com.mapmory.backend.common.monitoring.MonitoredOperation;
import com.mapmory.backend.common.monitoring.OperationTimer;
import com.mapmory.backend.mapsummary.domain.LevelPolicy;
import com.mapmory.backend.mapsummary.domain.RegionHierarchy;
import com.mapmory.backend.mapsummary.domain.RegionRollup;
import com.mapmory.backend.mapsummary.infrastructure.MapSummaryCache;
import com.mapmory.backend.region.application.RegionResolver;
import com.mapmory.backend.region.application.RegionTree;
import com.mapmory.backend.region.domain.RegionNode;
import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.travelrecord.api.RegionRecordCount;
import com.mapmory.backend.travelrecord.api.TravelRecordQuery;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * 지도 요약. 여행 기록 창구에서 저장된 지역별 기록 수를 받아, 지역 계층으로 올려 세고 색상 단계를 붙인다.
 *
 * <p>기록 테이블은 직접 읽지 않는다. 계층 조회와 전체 조회는 같은 올려 센 결과에서 고르기만 다르다.
 */
@Service
public class RegionMapSummaryService {

    /** 전체 조회는 단계(국가 → 시·도 → 그 밖) 순서, 같은 단계에서는 코드 순서다. */
    private static final Comparator<RegionNode> LEVEL_THEN_CODE = Comparator
            .comparingInt((RegionNode node) -> levelOrder(node.regionType()))
            .thenComparing(RegionNode::regionCode);
    private static final Comparator<RegionNode> CODE = Comparator.comparing(RegionNode::regionCode);

    private final RegionResolver regionResolver;
    private final TravelRecordQuery travelRecordQuery;
    private final RegionTree regionTree;
    private final LevelPolicy levelPolicy;
    private final OperationTimer operationTimer;
    private final MapSummaryCache mapSummaryCache;

    public RegionMapSummaryService(
            RegionResolver regionResolver,
            TravelRecordQuery travelRecordQuery,
            RegionTree regionTree,
            LevelPolicy levelPolicy,
            OperationTimer operationTimer,
            MapSummaryCache mapSummaryCache
    ) {
        this.regionResolver = regionResolver;
        this.travelRecordQuery = travelRecordQuery;
        this.regionTree = regionTree;
        this.levelPolicy = levelPolicy;
        this.operationTimer = operationTimer;
        this.mapSummaryCache = mapSummaryCache;
    }

    /**
     * 부모의 직속 하위(부모가 없으면 국가) 중 기록이 있는 지역을 코드 순으로 준다.
     *
     * <p>캐시에 있으면 DB에 가지 않는다. 트랜잭션도 열지 않아 커넥션을 빌리지 않는다.
     * 캐시에 있다는 건 같은 회원이 같은 지역·태그로 검증을 통과했다는 뜻이다. 지역은 바뀌지 않고,
     * 태그가 삭제되면 그 회원 캐시를 비우므로 검증을 다시 하지 않는다.
     */
    public List<RegionMapSummary> getSummaries(Long memberId, Long parentRegionId, Long tagId) {
        return mapSummaryCache.get(memberId, parentRegionId, tagId,
                () -> loadSummaries(memberId, parentRegionId, tagId));
    }

    /**
     * 국가·시도·시군구 요약을 한 번에 준다. 지도 화면이 단계마다 따로 부르지 않게 한다.
     * 캐시와 태그 검증 규칙은 {@link #getSummaries}와 같다.
     */
    public List<RegionMapSummary> getAllSummaries(Long memberId, Long tagId) {
        return mapSummaryCache.getAll(memberId, tagId, () -> loadAllSummaries(memberId, tagId));
    }

    private List<RegionMapSummary> loadSummaries(Long memberId, Long parentRegionId, Long tagId) {
        if (parentRegionId != null) {
            regionResolver.validateExists(parentRegionId);
        }
        return summaries(memberId, tagId, node -> Objects.equals(node.parentId(), parentRegionId), CODE);
    }

    private List<RegionMapSummary> loadAllSummaries(Long memberId, Long tagId) {
        return summaries(memberId, tagId, node -> true, LEVEL_THEN_CODE);
    }

    private List<RegionMapSummary> summaries(
            Long memberId,
            Long tagId,
            Predicate<RegionNode> selected,
            Comparator<RegionNode> order
    ) {
        List<RegionRecordCount> counts = operationTimer.record(
                MonitoredOperation.MAP_SUMMARY_QUERY,
                () -> travelRecordQuery.countsByRegion(memberId, tagId)
        );
        Map<Long, RegionNode> regions = regionTree.covering(
                counts.stream().map(RegionRecordCount::regionId).toList());
        // 계층에 없는 지역의 기록은 뺀다. 예전 쿼리가 region과 inner join해서 뺀 것과 같다.
        Map<Long, Long> recordCounts = counts.stream()
                .filter(count -> regions.containsKey(count.regionId()))
                .collect(Collectors.toMap(RegionRecordCount::regionId, RegionRecordCount::recordCount));
        Map<Long, Long> totals = RegionRollup.rollUp(recordCounts, hierarchyOf(regions));
        return totals.entrySet().stream()
                // 부모·국가가 계층에 없으면 그 줄은 뺀다. 예전 쿼리도 region과 inner join해서 뺐다.
                .filter(total -> regions.containsKey(total.getKey()))
                .map(total -> Map.entry(regions.get(total.getKey()), total.getValue()))
                .filter(total -> selected.test(total.getKey()))
                .sorted(Map.Entry.comparingByKey(order))
                .map(total -> toSummary(total.getKey(), total.getValue()))
                .toList();
    }

    private RegionMapSummary toSummary(RegionNode region, long recordCount) {
        return new RegionMapSummary(
                region.id(),
                region.parentId(),
                region.regionCode(),
                region.regionType(),
                region.name(),
                recordCount,
                levelPolicy.levelFor(recordCount)
        );
    }

    private static RegionHierarchy hierarchyOf(Map<Long, RegionNode> regions) {
        return new RegionHierarchy() {
            @Override
            public Long parentOf(Long regionId) {
                return regions.get(regionId).parentId();
            }

            @Override
            public Long rootOf(Long regionId) {
                return regions.get(regionId).rootId();
            }
        };
    }

    private static int levelOrder(RegionType regionType) {
        return switch (regionType) {
            case COUNTRY -> 0;
            case PROVINCE -> 1;
            default -> 2;
        };
    }
}
