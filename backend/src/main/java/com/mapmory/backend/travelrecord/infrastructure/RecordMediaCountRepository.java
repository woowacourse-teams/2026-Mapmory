package com.mapmory.backend.travelrecord.infrastructure;

import com.mapmory.backend.travelrecord.domain.TravelRecord;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 통계용으로 회원 기록에 달린 사진을 모두 센다. 지역과 관계없이 센다(예전 통계 쿼리의 사진 수 서브쿼리와 같다).
 */
interface RecordMediaCountRepository extends Repository<TravelRecord, Long> {

    @Query(value = """
            SELECT COUNT(record_media.id)
            FROM record_media
            JOIN travel_record
              ON travel_record.id = record_media.travel_record_id
            WHERE travel_record.member_id = :memberId
            """, nativeQuery = true)
    long countByMemberId(@Param("memberId") Long memberId);
}
