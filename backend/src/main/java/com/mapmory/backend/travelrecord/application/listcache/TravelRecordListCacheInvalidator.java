package com.mapmory.backend.travelrecord.application.listcache;

import com.mapmory.backend.tag.api.TagChanged;
import com.mapmory.backend.travelrecord.api.TravelRecordChanged;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 커밋된 뒤에 지운다. 커밋 전에 지우면 그사이 다른 요청이 옛 데이터를 읽어 다시 채울 수 있다.
 */
@Component
class TravelRecordListCacheInvalidator {

    private final TravelRecordListCache travelRecordListCache;

    TravelRecordListCacheInvalidator(TravelRecordListCache travelRecordListCache) {
        this.travelRecordListCache = travelRecordListCache;
    }

    @TransactionalEventListener(fallbackExecution = true)
    void onTravelRecordChanged(TravelRecordChanged event) {
        travelRecordListCache.evictMember(event.memberId());
    }

    @TransactionalEventListener(fallbackExecution = true)
    void onTagChanged(TagChanged event) {
        travelRecordListCache.evictMember(event.memberId());
    }
}
