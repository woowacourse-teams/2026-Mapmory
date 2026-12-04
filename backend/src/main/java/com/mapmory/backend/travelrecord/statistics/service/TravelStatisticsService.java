package com.mapmory.backend.travelrecord.statistics.service;

import com.mapmory.backend.member.Member;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.travelrecord.statistics.cache.TravelStatisticsCache;
import com.mapmory.backend.travelrecord.statistics.model.TopRegionStatistics;
import com.mapmory.backend.travelrecord.statistics.model.TravelStatistics;
import com.mapmory.backend.travelrecord.statistics.repository.TopRegionQueryResult;
import com.mapmory.backend.travelrecord.statistics.repository.TravelStatisticsRepository;
import com.mapmory.backend.travelrecord.statistics.repository.TravelStatisticsSummaryQueryResult;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TravelStatisticsService {

    private final TravelStatisticsRepository travelStatisticsRepository;
    private final TravelStatisticsCache travelStatisticsCache;
    private final TransactionTemplate readOnlyTransactionTemplate;

    public TravelStatisticsService(
            TravelStatisticsRepository travelStatisticsRepository,
            TravelStatisticsCache travelStatisticsCache,
            PlatformTransactionManager transactionManager
    ) {
        this.travelStatisticsRepository = travelStatisticsRepository;
        this.travelStatisticsCache = travelStatisticsCache;
        this.readOnlyTransactionTemplate = new TransactionTemplate(transactionManager);
        this.readOnlyTransactionTemplate.setReadOnly(true);
    }

    /**
     * 캐시가 맞으면 트랜잭션을 열지 않아 DB 커넥션도 빌리지 않는다. 미스일 때만 읽기 전용 트랜잭션 하나에서 쿼리 3개를 돈다.
     */
    public TravelStatistics getStatistics(Member member) {
        Long memberId = member.getId();
        return travelStatisticsCache.get(memberId,
                () -> readOnlyTransactionTemplate.execute(status -> loadStatistics(memberId)));
    }

    private TravelStatistics loadStatistics(Long memberId) {
        TravelStatisticsSummaryQueryResult summary = travelStatisticsRepository.findSummary(memberId, Region.KOREA);
        List<String> visitedCountryCodes = travelStatisticsRepository.findVisitedCountryCodes(memberId);
        List<TopRegionStatistics> topRegions = travelStatisticsRepository.findTopRegions(memberId, Region.KOREA).stream()
                .map(TravelStatisticsService::toTopRegionStatistics)
                .toList();

        return new TravelStatistics(
                summary.getRecordCount(),
                summary.getMediaCount(),
                visitedCountryCodes.size(),
                summary.getVisitedKoreaDistrictCount(),
                visitedCountryCodes,
                topRegions
        );
    }

    private static TopRegionStatistics toTopRegionStatistics(TopRegionQueryResult result) {
        return new TopRegionStatistics(
                result.getRegionId(),
                result.getRegionCode(),
                RegionType.valueOf(result.getRegionType()),
                result.getName(),
                result.getRecordCount()
        );
    }
}
