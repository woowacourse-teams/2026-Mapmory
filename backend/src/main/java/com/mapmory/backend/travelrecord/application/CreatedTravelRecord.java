package com.mapmory.backend.travelrecord.application;

import com.mapmory.backend.travelrecord.domain.TravelRecord;

/**
 * 기록 저장 결과. replayed가 true면 같은 회원이 같은 사진 키 묶음으로 다시 보낸 저장이라
 * 새로 만들지 않고 이미 있던 기록을 돌려준 것이다(#783). 웹 계층은 새 기록이면 201, 아니면 200으로 답한다.
 */
public record CreatedTravelRecord(TravelRecord travelRecord, boolean replayed) {

    static CreatedTravelRecord created(TravelRecord travelRecord) {
        return new CreatedTravelRecord(travelRecord, false);
    }

    static CreatedTravelRecord replayed(TravelRecord travelRecord) {
        return new CreatedTravelRecord(travelRecord, true);
    }
}
