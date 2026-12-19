package com.mapmory.backend.travelrecord.infrastructure;

import org.springframework.stereotype.Component;

/**
 * 통계가 쓰는 회원 사진 수. 리포지토리는 이 패키지 밖에 열지 않는다.
 */
@Component
public class RecordMediaCounter {

    private final RecordMediaCountRepository recordMediaCountRepository;

    RecordMediaCounter(RecordMediaCountRepository recordMediaCountRepository) {
        this.recordMediaCountRepository = recordMediaCountRepository;
    }

    public long count(Long memberId) {
        return recordMediaCountRepository.countByMemberId(memberId);
    }
}
