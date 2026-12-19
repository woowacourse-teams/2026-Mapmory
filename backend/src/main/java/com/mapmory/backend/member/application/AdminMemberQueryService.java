package com.mapmory.backend.member.application;

import com.mapmory.backend.member.api.AdminMemberQuery;
import com.mapmory.backend.member.api.AdminMemberSummary;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.member.infrastructure.AdminMemberReader;
import java.time.LocalDateTime;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link AdminMemberQuery}의 구현. 쿼리와 값 변환은 {@link AdminMemberReader}가 맡는다.
 */
@Service
@Transactional(readOnly = true)
public class AdminMemberQueryService implements AdminMemberQuery {

    private final AdminMemberReader adminMemberReader;

    public AdminMemberQueryService(AdminMemberReader adminMemberReader) {
        this.adminMemberReader = adminMemberReader;
    }

    @Override
    public long countActive() {
        return adminMemberReader.countActive();
    }

    @Override
    public long countActiveByProvider(AuthProvider provider) {
        return adminMemberReader.countActiveByProvider(provider);
    }

    @Override
    public long countJoinedBetween(LocalDateTime fromInclusive, LocalDateTime toExclusive) {
        return adminMemberReader.countJoinedBetween(fromInclusive, toExclusive);
    }

    @Override
    public Page<AdminMemberSummary> searchForAdmin(String keyword, AuthProvider provider, Long memberId, Pageable pageable) {
        return adminMemberReader.search(keyword, provider, memberId, pageable);
    }

    @Override
    public AdminMemberSummary getForAdmin(Long memberId) {
        return adminMemberReader.get(memberId);
    }
}
