package com.mapmory.backend.statistics.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mapmory.backend.common.cache.DeploymentCacheControl;
import com.mapmory.backend.region.application.RegionTree;
import com.mapmory.backend.region.domain.RegionNode;
import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.statistics.infrastructure.TravelStatisticsCache;
import com.mapmory.backend.statistics.infrastructure.TravelStatisticsCacheProperties;
import com.mapmory.backend.travelrecord.api.RegionRecordCount;
import com.mapmory.backend.travelrecord.api.TravelRecordQuery;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
@DisplayName("여행 통계 서비스")
class TravelStatisticsServiceTest {

    private static final Long MEMBER_ID = 10L;
    private static final RegionNode KOREA = new RegionNode(1L, null, null, "KR", "대한민국", RegionType.COUNTRY);
    private static final RegionNode SEOUL = new RegionNode(15L, 1L, 1L, "11", "서울특별시", RegionType.PROVINCE);
    private static final RegionNode JONGNO = new RegionNode(150L, 15L, 1L, "11110", "종로구", RegionType.DISTRICT);
    private static final RegionNode JAPAN = new RegionNode(2L, null, null, "JP", "일본", RegionType.COUNTRY);
    private static final Map<Long, RegionNode> REGIONS = Map.of(1L, KOREA, 15L, SEOUL, 150L, JONGNO, 2L, JAPAN);

    @Mock
    private TravelRecordQuery travelRecordQuery;

    @Mock
    private RegionTree regionTree;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("지역별 기록 수와 사진 수로 계산한 통계에 상위 지역의 코드·종류·이름을 붙여 준다")
    void returnsTravelStatistics() {
        TravelStatisticsService service = service();
        givenRecords(List.of(count(150L, 3L), count(2L, 2L)), 4L);

        TravelStatistics statistics = service.getStatistics(MEMBER_ID);

        assertThat(statistics).isEqualTo(new TravelStatistics(
                5L,
                4L,
                2L,
                1L,
                List.of("JP", "KR"),
                List.of(
                        new TopRegionStatistics(15L, "11", RegionType.PROVINCE, "서울특별시", 3L),
                        new TopRegionStatistics(2L, "JP", RegionType.COUNTRY, "일본", 2L)
                )
        ));
    }

    @Test
    @DisplayName("기록이 없으면 0과 빈 목록을 준다")
    void returnsZerosWithoutRecords() {
        TravelStatisticsService service = service();
        when(travelRecordQuery.countsByRegion(MEMBER_ID, null)).thenReturn(List.of());
        when(travelRecordQuery.countMedia(MEMBER_ID)).thenReturn(0L);
        when(regionTree.covering(anyCollection())).thenReturn(Map.of());

        assertThat(service.getStatistics(MEMBER_ID))
                .isEqualTo(new TravelStatistics(0L, 0L, 0L, 0L, List.of(), List.of()));
    }

    @Test
    @DisplayName("같은 회원이 다시 부르면 캐시에서 돌려주고 다시 세지 않는다")
    void returnsCachedStatisticsWithoutCountingAgain() {
        TravelStatisticsService service = service();
        givenRecords(List.of(count(1L, 1L)), 1L);

        TravelStatistics first = service.getStatistics(MEMBER_ID);
        TravelStatistics second = service.getStatistics(MEMBER_ID);

        assertThat(second).isEqualTo(first);
        verify(travelRecordQuery, times(1)).countsByRegion(MEMBER_ID, null);
        verify(travelRecordQuery, times(1)).countMedia(MEMBER_ID);
    }

    @Test
    @DisplayName("지역별 기록 수와 사진 수는 읽기 트랜잭션 하나에서 읽고, 지역 계층은 트랜잭션이 끝난 뒤에 읽는다")
    void readsCountsInOneTransactionAndRegionsAfterIt() {
        TravelStatisticsService service = service();
        givenRecords(List.of(count(1L, 1L)), 1L);

        service.getStatistics(MEMBER_ID);

        InOrder order = inOrder(transactionManager, travelRecordQuery, regionTree);
        order.verify(transactionManager).getTransaction(any());
        order.verify(travelRecordQuery).countsByRegion(MEMBER_ID, null);
        order.verify(travelRecordQuery).countMedia(MEMBER_ID);
        order.verify(transactionManager).commit(any());
        order.verify(regionTree).covering(anyCollection());
        verify(transactionManager, times(1)).getTransaction(any());
    }

    private void givenRecords(List<RegionRecordCount> counts, long mediaCount) {
        when(travelRecordQuery.countsByRegion(MEMBER_ID, null)).thenReturn(counts);
        when(travelRecordQuery.countMedia(MEMBER_ID)).thenReturn(mediaCount);
        when(regionTree.covering(anyCollection())).thenReturn(REGIONS);
    }

    private TravelStatisticsService service() {
        TravelStatisticsCache cache = new TravelStatisticsCache(
                new TravelStatisticsCacheProperties(100, Duration.ofMinutes(30)),
                new SimpleMeterRegistry(),
                new DeploymentCacheControl(DeploymentCacheControl.Mode.NORMAL)
        );
        return new TravelStatisticsService(travelRecordQuery, regionTree, cache, transactionManager);
    }

    private static RegionRecordCount count(Long regionId, long recordCount) {
        return new RegionRecordCount(regionId, recordCount);
    }
}
