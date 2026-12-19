package com.mapmory.backend.admin.member;

import com.mapmory.backend.member.api.AdminMemberSummary;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.member.api.AdminMemberQuery;
import com.mapmory.backend.travelrecord.api.MemberRecordCount;
import com.mapmory.backend.travelrecord.api.RecordDetail;
import com.mapmory.backend.travelrecord.api.TravelRecordQuery;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminMemberService {

    private final AdminMemberQuery adminMemberQuery;
    private final TravelRecordQuery travelRecordQuery;

    public AdminMemberService(
            AdminMemberQuery adminMemberQuery,
            TravelRecordQuery travelRecordQuery
    ) {
        this.adminMemberQuery = adminMemberQuery;
        this.travelRecordQuery = travelRecordQuery;
    }

    @Transactional(readOnly = true)
    public AdminMemberListResponse getMembers(String keyword, AuthProvider provider, int page, int size) {
        String normalizedKeyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        Long memberId = parseMemberId(normalizedKeyword);

        // 순서(가입 최신순, 같으면 id 큰 순)는 회원 창구가 정한다. 회원 엔티티의 필드 이름을 admin이 알지 않게 한다.
        Page<AdminMemberSummary> result = adminMemberQuery.searchForAdmin(
                normalizedKeyword,
                provider,
                memberId,
                PageRequest.of(page, size)
        );

        List<Long> memberIds = result.getContent().stream()
                .map(AdminMemberSummary::id)
                .toList();
        Map<Long, Long> recordCounts = memberIds.isEmpty()
                ? Map.of()
                : travelRecordQuery.countsByMembers(memberIds).stream()
                        .collect(Collectors.toMap(
                                MemberRecordCount::memberId,
                                MemberRecordCount::recordCount
                        ));

        List<AdminMemberListResponse.MemberItem> members = result.getContent().stream()
                .map(member -> new AdminMemberListResponse.MemberItem(
                        member.id(),
                        displayName(member),
                        member.provider(),
                        member.createdAt(),
                        recordCounts.getOrDefault(member.id(), 0L)
                ))
                .toList();

        return new AdminMemberListResponse(
                members,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }

    @Transactional(readOnly = true)
    public AdminMemberDetailResponse getMemberDetail(Long memberId, int page, int size) {
        AdminMemberSummary member = adminMemberQuery.getForAdmin(memberId);

        Page<RecordDetail> recordPage = travelRecordQuery.recordDetailsOf(memberId, PageRequest.of(page, size));

        List<AdminMemberDetailResponse.TravelRecordItem> records = recordPage.getContent().stream()
                .map(record -> new AdminMemberDetailResponse.TravelRecordItem(
                        record.recordId(),
                        record.createdAt(),
                        record.photoCount()
                ))
                .toList();

        return new AdminMemberDetailResponse(
                new AdminMemberDetailResponse.MemberSummary(
                        member.id(),
                        displayName(member),
                        member.provider(),
                        member.createdAt()
                ),
                recordPage.getTotalElements(),
                travelRecordQuery.countMedia(memberId),
                records,
                recordPage.getNumber(),
                recordPage.getSize(),
                recordPage.getTotalElements(),
                recordPage.getTotalPages()
        );
    }

    private Long parseMemberId(String keyword) {
        if (keyword == null) {
            return null;
        }
        try {
            return Long.valueOf(keyword);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * 이름이 기본 이름이면(비었거나 "회원12345" 형식, 판단은 회원 컨텍스트) 이름 대신 회원 id를 보여 준다.
     */
    static String displayName(AdminMemberSummary member) {
        if (member.defaultName()) {
            return String.valueOf(member.id());
        }
        return member.name();
    }
}
