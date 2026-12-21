package com.mapmory.backend.travelrecord.infrastructure;

import com.mapmory.backend.travelrecord.domain.TravelRecord;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 지도 요약용으로 회원 기록을 저장된 지역별로 센다. 결과는 많아야 지역 수만큼이다.
 *
 * <p>region과 조인하지 않는다. 자기·부모·국가로 올려 세는 것은 지도 요약이 메모리에서 한다(ADR 0009 보완 2026-12-19).
 * 예전에 region과 OR로 조인했을 때 MySQL이 조건 없는 해시 조인(기록 수 × 지역 수)을 골랐다.
 * 회원 인덱스(idx_record_member_region)만 타는지는 리포지토리 테스트가 실행 계획으로 지킨다.
 */
interface RegionRecordCountRepository extends Repository<TravelRecord, Long> {

    @Query(value = """
            SELECT tr.region_id AS regionId,
                   COUNT(*) AS recordCount
            FROM travel_record tr
            WHERE tr.member_id = :memberId
              AND (:tagId IS NULL OR EXISTS (
                  SELECT 1
                  FROM travel_record_tag trt
                  WHERE trt.travel_record_id = tr.id
                    AND trt.tag_id = :tagId
              ))
            GROUP BY tr.region_id
            """, nativeQuery = true)
    List<Row> countByRegion(@Param("memberId") Long memberId, @Param("tagId") Long tagId);

    interface Row {

        Long getRegionId();

        long getRecordCount();
    }
}
