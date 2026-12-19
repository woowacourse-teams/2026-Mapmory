package com.mapmory.backend.statistics.application;

import com.mapmory.backend.region.application.RegionTree;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionNode;
import com.mapmory.backend.statistics.domain.CalculatedStatistics;
import com.mapmory.backend.statistics.domain.CalculatedStatistics.RegionTotal;
import com.mapmory.backend.statistics.domain.StatisticsRegion;
import com.mapmory.backend.statistics.domain.TravelStatisticsCalculator;
import com.mapmory.backend.statistics.infrastructure.TravelStatisticsCache;
import com.mapmory.backend.travelrecord.api.RegionRecordCount;
import com.mapmory.backend.travelrecord.api.TravelRecordQuery;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 여행 통계. 여행 기록 창구에서 지역별 기록 수와 사진 수를 받아 계산한다. 기록 테이블은 직접 읽지 않는다.
 */
@Service
public class TravelStatisticsService {

    private final TravelRecordQuery travelRecordQuery;
    private final RegionTree regionTree;
    private final TravelStatisticsCache travelStatisticsCache;
    private final TransactionTemplate readOnlyTransactionTemplate;

    public TravelStatisticsService(
            TravelRecordQuery travelRecordQuery,
            RegionTree regionTree,
            TravelStatisticsCache travelStatisticsCache,
            PlatformTransactionManager transactionManager
    ) {
        this.travelRecordQuery = travelRecordQuery;
        this.regionTree = regionTree;
        this.travelStatisticsCache = travelStatisticsCache;
        this.readOnlyTransactionTemplate = new TransactionTemplate(transactionManager);
        this.readOnlyTransactionTemplate.setReadOnly(true);
    }

    /**
     * 캐시가 맞으면 트랜잭션을 열지 않아 DB 커넥션도 빌리지 않는다.
     *
     * <p>미스일 때 지역별 기록 수와 사진 수는 읽기 전용 트랜잭션 하나에서 읽어 같은 스냅샷으로 맞춘다
     * (창구의 읽기 트랜잭션이 여기에 합류한다). 지역 계층과 계산은 트랜잭션이 끝난 뒤에 한다.
     * 지역은 배포 마이그레이션으로만 바뀌는 기준 데이터라 기록과 같은 스냅샷일 필요가 없고, 그만큼 커넥션을 일찍 돌려준다.
     */
    public TravelStatistics getStatistics(Long memberId) {
        return travelStatisticsCache.get(memberId, () -> loadStatistics(memberId));
    }

    private TravelStatistics loadStatistics(Long memberId) {
        RecordCounts counts = readOnlyTransactionTemplate.execute(status -> new RecordCounts(
                travelRecordQuery.countsByRegion(memberId, null),
                travelRecordQuery.countMedia(memberId)
        ));
        Map<Long, RegionNode> regions = regionTree.covering(
                counts.byRegion().stream().map(RegionRecordCount::regionId).toList());
        CalculatedStatistics calculated = TravelStatisticsCalculator.calculate(
                counts.byRegion().stream().collect(
                        Collectors.toMap(RegionRecordCount::regionId, RegionRecordCount::recordCount)),
                counts.media(),
                regions.values().stream().collect(
                        Collectors.toMap(RegionNode::id, TravelStatisticsService::toStatisticsRegion)),
                Region.KOREA
        );
        return new TravelStatistics(
                calculated.recordCount(),
                calculated.mediaCount(),
                calculated.visitedCountryCount(),
                calculated.visitedKoreaDistrictCount(),
                calculated.visitedCountryCodes(),
                calculated.topRegions().stream()
                        .map(total -> toTopRegionStatistics(regions.get(total.regionId()), total))
                        .toList()
        );
    }

    private static StatisticsRegion toStatisticsRegion(RegionNode node) {
        return new StatisticsRegion(
                node.id(),
                node.parentId(),
                node.rootId(),
                node.regionCode(),
                StatisticsRegion.Level.valueOf(node.regionType().name())
        );
    }

    private static TopRegionStatistics toTopRegionStatistics(RegionNode region, RegionTotal total) {
        return new TopRegionStatistics(
                region.id(),
                region.regionCode(),
                region.regionType(),
                region.name(),
                total.recordCount()
        );
    }

    private record RecordCounts(List<RegionRecordCount> byRegion, long media) {
    }
}
