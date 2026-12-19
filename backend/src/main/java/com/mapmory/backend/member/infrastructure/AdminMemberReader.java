package com.mapmory.backend.member.infrastructure;

import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberName;
import com.mapmory.backend.member.api.AdminMemberSummary;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.member.exception.MemberErrorCode;
import java.time.LocalDateTime;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

/**
 * 관리자 화면용 회원 조회. 리포지토리는 이 패키지 밖에 열지 않고, 엔티티 대신 창구의 값으로 바꿔 준다.
 */
@Component
public class AdminMemberReader {

    /** 가입 최신순, 같으면 id 큰 순. 엔티티 필드 이름은 회원 컨텍스트 안에만 둔다. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt")
            .and(Sort.by(Sort.Direction.DESC, "id"));

    private final AdminMemberQueryRepository repository;

    AdminMemberReader(AdminMemberQueryRepository repository) {
        this.repository = repository;
    }

    public long countActive() {
        return repository.countActive();
    }

    public long countActiveByProvider(AuthProvider provider) {
        return repository.countActiveByProvider(provider);
    }

    public long countJoinedBetween(LocalDateTime fromInclusive, LocalDateTime toExclusive) {
        return repository.countCreatedBetween(fromInclusive, toExclusive);
    }

    /**
     * pageable에서는 쪽 번호와 크기만 쓰고 순서는 여기서 정한다.
     */
    public Page<AdminMemberSummary> search(String keyword, AuthProvider provider, Long memberId, Pageable pageable) {
        PageRequest newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), NEWEST_FIRST);
        return repository.searchForAdmin(provider, keyword, memberId, newestFirst)
                .map(AdminMemberReader::toSummary);
    }

    public AdminMemberSummary get(Long memberId) {
        return repository.findById(memberId)
                .map(AdminMemberReader::toSummary)
                .orElseThrow(() -> new BusinessException(MemberErrorCode.MEMBER_NOT_FOUND));
    }

    private static AdminMemberSummary toSummary(Member member) {
        return new AdminMemberSummary(
                member.getId(),
                member.getName(),
                MemberName.isDefaultName(member.getName()),
                member.getProvider(),
                member.getCreatedAt()
        );
    }
}
