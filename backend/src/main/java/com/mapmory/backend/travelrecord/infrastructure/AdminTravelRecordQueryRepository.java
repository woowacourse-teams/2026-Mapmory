package com.mapmory.backend.travelrecord.infrastructure;

import com.mapmory.backend.travelrecord.domain.TravelRecord;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 관리자 화면이 쓰는 여행 기록 집계 조회.
 *
 * <p>여행 기록 애그리거트의 상태를 바꾸지 않고 읽기만 하므로(개수 집계, 회원별 기록·사진 수 목록),
 * ADR 0017 결정 3의 조회 전용 리포지토리 예외에 따라 TravelRecordRepository와 따로 둔다.
 * 이 예외는 같은 컨텍스트 안에서 루트당 리포지토리 하나라는 규칙에 대한 것이라 여행 기록 컨텍스트 안에 둔다.
 * 관리자(운영 컨텍스트)는 이 리포지토리를 직접 쓰지 않고 {@code TravelRecordQuery} 창구로 읽는다.
 * 쓰기 메서드가 없도록 JpaRepository가 아닌 Repository를 상속한다.
 */
interface AdminTravelRecordQueryRepository extends Repository<TravelRecord, Long> {

    interface MemberRecordCount {
        Long getMemberId();

        Long getRecordCount();
    }

    interface MemberRecordDetail {
        Long getRecordId();

        LocalDateTime getCreatedAt();

        Long getPhotoCount();
    }

    long count();

    @Query("SELECT COUNT(tr) FROM TravelRecord tr WHERE tr.createdAt >= :from AND tr.createdAt < :to")
    long countCreatedBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("SELECT COUNT(rm) FROM RecordMedia rm")
    long countAllMedia();

    @Query("""
        SELECT tr.member.id AS memberId, COUNT(tr.id) AS recordCount
        FROM TravelRecord tr
        WHERE tr.member.id IN :memberIds
        GROUP BY tr.member.id
    """)
    List<MemberRecordCount> countByMemberIds(@Param("memberIds") Collection<Long> memberIds);

    @Query(value = """
        SELECT tr.id AS recordId, tr.createdAt AS createdAt, COUNT(rm.id) AS photoCount
        FROM TravelRecord tr
        LEFT JOIN tr.media rm
        WHERE tr.member.id = :memberId
        GROUP BY tr.id, tr.createdAt
        ORDER BY tr.createdAt DESC, tr.id DESC
    """, countQuery = """
        SELECT COUNT(tr)
        FROM TravelRecord tr
        WHERE tr.member.id = :memberId
    """)
    Page<MemberRecordDetail> findAdminRecordDetailsByMemberId(
            @Param("memberId") Long memberId,
            Pageable pageable
    );
}
