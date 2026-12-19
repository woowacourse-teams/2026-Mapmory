package com.mapmory.backend.member.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mapmory.backend.IntegrationTest;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.member.api.AdminMemberQuery;
import com.mapmory.backend.member.api.AdminMemberSummary;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.member.exception.MemberErrorCode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/**
 * 관리자용 회원 창구. MemberQueryServiceTest의 "관리자용으로 읽을 때"를 창구를 나누면서 그대로 옮겼다.
 */
@DisplayName("관리자용 회원 창구")
class AdminMemberQueryServiceTest extends IntegrationTest {

    @Autowired
    private AdminMemberQuery adminMemberQuery;

    @Autowired
    private MemberRepository memberRepository;


    @Test
    @DisplayName("활동 회원 수와 가입 방식별 활동 회원 수는 탈퇴·버려진 회원을 빼고, 기간 내 가입 수는 탈퇴해도 센다")
    void countsMembers() {
        // 공유 컨테이너에 다른 데이터가 있을 수 있어 늘어난 수만 본다.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        long activeBefore = adminMemberQuery.countActive();
        long kakaoBefore = adminMemberQuery.countActiveByProvider(AuthProvider.KAKAO);
        long guestBefore = adminMemberQuery.countActiveByProvider(AuthProvider.GUEST);
        long joinedBefore = adminMemberQuery.countJoinedBetween(now.minusDays(1), now.plusDays(1));
        long futureBefore = adminMemberQuery.countJoinedBetween(now.plusDays(1), now.plusDays(2));
        memberRepository.save(Member.ofOAuth(AuthProvider.KAKAO, "839001", "활동", UUID.randomUUID()));
        memberRepository.save(Member.ofGuest("guest-839001", "게스트", UUID.randomUUID()));
        Member withdrawn = Member.ofOAuth(AuthProvider.KAKAO, "839002", "탈퇴", UUID.randomUUID());
        withdrawn.withdraw(now);
        memberRepository.save(withdrawn);

        assertThat(adminMemberQuery.countActive() - activeBefore).isEqualTo(2);
        assertThat(adminMemberQuery.countActiveByProvider(AuthProvider.KAKAO) - kakaoBefore).isEqualTo(1);
        assertThat(adminMemberQuery.countActiveByProvider(AuthProvider.GUEST) - guestBefore).isEqualTo(1);
        assertThat(adminMemberQuery.countJoinedBetween(now.minusDays(1), now.plusDays(1)) - joinedBefore).isEqualTo(3);
        assertThat(adminMemberQuery.countJoinedBetween(now.plusDays(1), now.plusDays(2))).isEqualTo(futureBefore);
    }

    @Test
    @DisplayName("검색은 가입 최신순(같으면 id 큰 순)으로 값의 페이지를 주고, 넘겨받은 정렬은 쓰지 않으며, 기본 이름 여부를 담는다")
    void searchesNewestFirstWithDefaultNameFlag() {
        Member named = memberRepository.save(Member.ofOAuth(AuthProvider.KAKAO, "839003", "검색가나 소현", UUID.randomUUID()));
        Member other = memberRepository.save(Member.ofOAuth(AuthProvider.GOOGLE, "839004", "검색가나 민호", UUID.randomUUID()));
        Member defaultNamed = memberRepository.save(Member.ofGuest("guest-839003", "회원12345", UUID.randomUUID()));

        Page<AdminMemberSummary> firstPage = adminMemberQuery.searchForAdmin(
                "검색가나", null, null, PageRequest.of(0, 1, Sort.by(Sort.Direction.ASC, "id")));
        Page<AdminMemberSummary> secondPage = adminMemberQuery.searchForAdmin("검색가나", null, null, PageRequest.of(1, 1));
        Page<AdminMemberSummary> byId = adminMemberQuery.searchForAdmin(
                String.valueOf(defaultNamed.getId()), null, defaultNamed.getId(), PageRequest.of(0, 10));
        Page<AdminMemberSummary> kakaoOnly = adminMemberQuery.searchForAdmin("검색가나", AuthProvider.KAKAO, null, PageRequest.of(0, 10));

        assertThat(firstPage.getContent()).singleElement().satisfies(summary -> {
            assertThat(summary.id()).isEqualTo(other.getId());
            assertThat(summary.name()).isEqualTo("검색가나 민호");
            assertThat(summary.defaultName()).isFalse();
            assertThat(summary.provider()).isEqualTo(AuthProvider.GOOGLE);
            assertThat(summary.createdAt()).isNotNull();
        });
        assertThat(secondPage.getContent()).extracting(AdminMemberSummary::id).containsExactly(named.getId());
        assertThat(firstPage.getTotalElements()).isEqualTo(2);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(byId.getContent()).singleElement().satisfies(summary -> {
            assertThat(summary.id()).isEqualTo(defaultNamed.getId());
            assertThat(summary.defaultName()).isTrue();
        });
        assertThat(kakaoOnly.getContent()).extracting(AdminMemberSummary::id).containsExactly(named.getId());
    }

    @Test
    @DisplayName("상세는 회원 값을 주고, 없는 회원이면 MEMBER_NOT_FOUND다")
    void getsMemberOrFails() {
        Member member = memberRepository.save(Member.ofOAuth(AuthProvider.APPLE, "839005", "애플 회원", UUID.randomUUID()));

        assertThat(adminMemberQuery.getForAdmin(member.getId())).satisfies(summary -> {
            assertThat(summary.id()).isEqualTo(member.getId());
            assertThat(summary.name()).isEqualTo("애플 회원");
            assertThat(summary.defaultName()).isFalse();
            assertThat(summary.provider()).isEqualTo(AuthProvider.APPLE);
        });
        assertThatThrownBy(() -> adminMemberQuery.getForAdmin(Long.MAX_VALUE))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(MemberErrorCode.MEMBER_NOT_FOUND));
    }
}
