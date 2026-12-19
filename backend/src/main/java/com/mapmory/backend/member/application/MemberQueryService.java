package com.mapmory.backend.member.application;

import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.MemberRepository;
import com.mapmory.backend.member.api.AdminMemberSummary;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.member.api.MemberQuery;
import com.mapmory.backend.member.infrastructure.AdminMemberReader;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MemberQueryService implements MemberQuery {

    private final MemberRepository memberRepository;
    private final AdminMemberReader adminMemberReader;

    public MemberQueryService(MemberRepository memberRepository, AdminMemberReader adminMemberReader) {
        this.memberRepository = memberRepository;
        this.adminMemberReader = adminMemberReader;
    }

    @Override
    public Map<Long, String> nicknamesOf(Collection<Long> memberIds) {
        if (memberIds.isEmpty()) {
            return Map.of();
        }
        return memberRepository.findAllById(memberIds).stream()
                .collect(Collectors.toMap(Member::getId, Member::getNickname));
    }

    @Override
    public Set<Long> inactiveAmong(Collection<Long> memberIds) {
        if (memberIds.isEmpty()) {
            return Set.of();
        }
        return memberRepository.findInactiveIdsAmong(memberIds);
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
