package com.mapmory.backend.member.infrastructure;

import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.api.AuthProvider;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 관리자 화면이 쓰는 회원 조회. 쿼리는 MemberRepository에서 그대로 옮겼다(#839).
 *
 * <p>회원 애그리거트의 상태를 바꾸지 않고 읽기만 하므로 ADR 0017 결정 3의 조회 전용 리포지토리 예외에 따라
 * MemberRepository와 따로 둔다. 이 예외는 같은 컨텍스트 안의 규칙이라 회원 컨텍스트 안에 두고,
 * 관리자(운영 컨텍스트)는 이 리포지토리 대신 {@code MemberQuery} 창구로 읽는다.
 */
interface AdminMemberQueryRepository extends Repository<Member, Long> {

    @Query("""
        SELECT m FROM Member m
        WHERE (:provider IS NULL OR m.provider = :provider)
          AND (
              :keyword IS NULL
              OR LOWER(m.memberName.name) LIKE LOWER(CONCAT('%', :keyword, '%'))
              OR (:memberId IS NOT NULL AND m.id = :memberId)
          )
    """)
    Page<Member> searchForAdmin(
            @Param("provider") AuthProvider provider,
            @Param("keyword") String keyword,
            @Param("memberId") Long memberId,
            Pageable pageable
    );

    Optional<Member> findById(Long id);

    // 탈퇴하거나 버려져도 회원 행은 남으므로 활동 회원만 센다. (#550)
    @Query("SELECT COUNT(m) FROM Member m WHERE m.withdrawnAt IS NULL AND m.abandonedAt IS NULL")
    long countActive();

    @Query("""
            SELECT COUNT(m) FROM Member m
            WHERE m.provider = :provider AND m.withdrawnAt IS NULL AND m.abandonedAt IS NULL
            """)
    long countActiveByProvider(@Param("provider") AuthProvider provider);

    @Query("SELECT COUNT(m) FROM Member m WHERE m.createdAt >= :from AND m.createdAt < :to")
    long countCreatedBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
