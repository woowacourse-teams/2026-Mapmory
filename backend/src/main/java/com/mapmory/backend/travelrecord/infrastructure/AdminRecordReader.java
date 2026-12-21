package com.mapmory.backend.travelrecord.infrastructure;

import com.mapmory.backend.travelrecord.api.MemberRecordCount;
import com.mapmory.backend.travelrecord.api.RecordDetail;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

/**
 * 관리자 화면용 기록 집계. 리포지토리는 이 패키지 밖에 열지 않고, 투영 대신 창구의 값으로 바꿔 준다.
 */
@Component
public class AdminRecordReader {

    private final AdminTravelRecordQueryRepository repository;

    AdminRecordReader(AdminTravelRecordQueryRepository repository) {
        this.repository = repository;
    }

    public long countAll() {
        return repository.count();
    }

    public long countCreatedBetween(LocalDateTime fromInclusive, LocalDateTime toExclusive) {
        return repository.countCreatedBetween(fromInclusive, toExclusive);
    }

    public long countAllMedia() {
        return repository.countAllMedia();
    }

    /**
     * 회원 목록이 비면 쿼리를 보내지 않는다(IN ()은 쓸 수 없다).
     */
    public List<MemberRecordCount> countsByMembers(Collection<Long> memberIds) {
        if (memberIds.isEmpty()) {
            return List.of();
        }
        return repository.countByMemberIds(memberIds).stream()
                .map(count -> new MemberRecordCount(count.getMemberId(), count.getRecordCount()))
                .toList();
    }

    public Page<RecordDetail> recordDetailsOf(Long memberId, Pageable pageable) {
        return repository.findAdminRecordDetailsByMemberId(memberId, pageable)
                .map(detail -> new RecordDetail(detail.getRecordId(), detail.getCreatedAt(), detail.getPhotoCount()));
    }
}
