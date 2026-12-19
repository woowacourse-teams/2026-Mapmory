package com.mapmory.backend.member.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.support.MySqlTestContainerSupport;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;

/**
 * MemberRepositoryTest의 관리자 검색 시나리오를 쿼리와 함께 옮겼다(#839).
 */
@DataJpaTest
class AdminMemberQueryRepositoryTest extends MySqlTestContainerSupport {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private AdminMemberQueryRepository adminMemberQueryRepository;

    @Test
    void 관리자_검색은_닉네임이_아닌_이름으로_찾는다() {
        Member member = Member.ofOAuth(AuthProvider.KAKAO, "600002", "김소현", UUID.randomUUID());
        member.changeNickname("여행가지수");
        entityManager.persist(member);
        entityManager.flush();

        assertThat(adminMemberQueryRepository.searchForAdmin(null, "소현", null, PageRequest.of(0, 10)).getContent())
                .extracting(Member::getId)
                .containsExactly(member.getId());
        assertThat(adminMemberQueryRepository.searchForAdmin(null, "여행가", null, PageRequest.of(0, 10)).getContent())
                .isEmpty();
    }
}
