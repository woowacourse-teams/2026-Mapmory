package com.mapmory.backend.member.api;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * 다른 컨텍스트가 회원을 읽는 창구. 읽기만 하고 엔티티 대신 값을 넘긴다(ADR 0017).
 */
public interface MemberQuery {

    /**
     * id → 닉네임. 없는 id는 결과에서 빠진다. 탈퇴한 회원은 행이 남아 있어 탈퇴할 때 바꾼 닉네임("탈퇴한 회원")을 준다.
     */
    Map<Long, String> nicknamesOf(Collection<Long> memberIds);

    /**
     * 주어진 id 중 활동 중이 아닌(탈퇴했거나 버려진) 회원. 없는 id는 결과에서 빠진다.
     */
    Set<Long> inactiveAmong(Collection<Long> memberIds);

    /**
     * 활동 중인(탈퇴하지도 버려지지도 않은) 회원 수. 관리자 대시보드에서 쓴다. 이 아래 관리자용 메서드는 관리자 인증 뒤에만 부른다.
     */
    long countActive();

    /**
     * 가입 방식별 활동 회원 수. 관리자 대시보드에서 쓴다.
     */
    long countActiveByProvider(AuthProvider provider);

    /**
     * 가입 시각이 [fromInclusive, toExclusive)인 회원 수. 나중에 탈퇴해도 센다. 관리자 대시보드에서 쓴다.
     */
    long countJoinedBetween(LocalDateTime fromInclusive, LocalDateTime toExclusive);

    /**
     * 관리자 회원 검색. 이름에 keyword가 들어가거나(대소문자 무시) id가 memberId인 회원을 가입 최신순(같으면 id 큰 순)으로 준다.
     * 순서는 이 창구가 정하고, pageable에서는 쪽 번호와 크기만 쓴다. keyword가 null이면 모두, provider가 null이면 모든 가입 방식이다.
     */
    Page<AdminMemberSummary> searchForAdmin(String keyword, AuthProvider provider, Long memberId, Pageable pageable);

    /**
     * 관리자 회원 상세. 없으면 {@code MEMBER_NOT_FOUND}다.
     */
    AdminMemberSummary getForAdmin(Long memberId);
}
