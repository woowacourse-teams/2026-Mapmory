package com.mapmory.backend.travelrecord.statistics.cache;

import com.mapmory.backend.travelrecord.TravelRecordChangedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 커밋된 뒤에 지운다. 커밋 전에 지우면 그사이 다른 요청이 옛 데이터를 읽어 다시 채울 수 있다.
 *
 * <p>통계는 기록 수·사진 수·지역으로만 만든다. 기록 생성·수정(사진 동기화 포함)·삭제가 이 이벤트를 낸다.
 * 태그는 통계에 없어 태그 이벤트는 듣지 않는다.
 */
@Component
class TravelStatisticsCacheInvalidator {

    private final TravelStatisticsCache travelStatisticsCache;

    TravelStatisticsCacheInvalidator(TravelStatisticsCache travelStatisticsCache) {
        this.travelStatisticsCache = travelStatisticsCache;
    }

    @TransactionalEventListener(fallbackExecution = true)
    void onTravelRecordChanged(TravelRecordChangedEvent event) {
        travelStatisticsCache.evictMember(event.memberId());
    }
}
