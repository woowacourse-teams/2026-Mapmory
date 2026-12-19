package com.mapmory.backend.travelrecord.api;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * 다른 컨텍스트가 여행 기록을 읽는 창구. 읽기만 하고 엔티티 대신 값을 넘긴다(ADR 0017, ADR 0022 결정 5).
 *
 * <p>{@link #findOwned} 말고는 소유자를 확인하지 않는다. 부르는 쪽이 먼저 권한을 확인해야 한다
 * (그룹: 요청한 사람이 멤버이고, 기록이 이 그룹의 앨범에 담겨 있다). 그룹, 지도 요약·통계({@link #countsByRegion}, {@link #countMedia}), 관리자 화면({@link #countAll} 등)이 쓴다.
 *
 * <p>여러 기록을 받는 메서드는 없는(지워진) id를 오류 없이 결과에서 뺀다. 결과 순서는 정하지 않으므로 부르는 쪽이 id로 짝짓는다.
 * 쿼리 수는 id 수와 상관없이 일정하다(기록 한 번, 사진 한 번).
 */
public interface TravelRecordQuery {

    /**
     * 내 기록이면 확인 결과를, 없거나 남의 기록이면 빈 값을 준다. 앨범 열기와 담기에서 쓴다. 사진 주소는 서명하지 않는다.
     */
    Optional<OwnedRecord> findOwned(Long travelRecordId, Long memberId);

    /**
     * 앨범 목록 카드용 요약.
     */
    List<RecordBrief> briefsOf(Collection<Long> travelRecordIds);

    /**
     * 앨범 상세용. 사진 보기 주소까지 서명한다. 트랜잭션 안에서 서명하므로, 커넥션을 쥔 채 서명하지 않으려면
     * {@link #snapshotsOf}로 읽고 트랜잭션 밖에서 {@link #sign}한다.
     */
    List<RecordView> viewsOf(Collection<Long> travelRecordIds);

    /**
     * 앨범 상세용. DB에서 읽기만 하고 서명하지 않는다.
     */
    List<RecordSnapshot> snapshotsOf(Collection<Long> travelRecordIds);

    /**
     * 사진 보기 주소를 서명한다. DB를 읽지 않고 트랜잭션도 열지 않는다. 결과는 받은 순서다.
     */
    List<RecordView> sign(List<RecordSnapshot> snapshots);

    /**
     * 회원의 기록을 저장된 지역별로 센다. 위 지역으로 올려 세지 않고, 기록이 없는 지역은 빼며, 순서는 정하지 않는다. 지도 요약에서 쓴다.
     *
     * <p>tagId가 있으면 그 태그가 붙은 기록만 센다. 태그가 없거나 이 회원의 것이 아니면 {@code TAG_NOT_FOUND}다.
     */
    List<RegionRecordCount> countsByRegion(Long memberId, Long tagId);

    /**
     * 회원 기록에 달린 사진 수. 통계에서 쓴다.
     */
    long countMedia(Long memberId);

    /**
     * 전체 기록 수. 관리자 대시보드에서 쓴다. 이 아래 관리자용 메서드는 소유자를 보지 않으므로 관리자 인증 뒤에만 부른다.
     */
    long countAll();

    /**
     * 만든 시각이 [fromInclusive, toExclusive)인 기록 수. 관리자 대시보드에서 쓴다.
     */
    long countCreatedBetween(LocalDateTime fromInclusive, LocalDateTime toExclusive);

    /**
     * 전체 사진 수. 관리자 대시보드에서 쓴다.
     */
    long countAllMedia();

    /**
     * 회원별 기록 수. 기록이 없는 회원은 결과에 없고, 순서는 정하지 않는다. 관리자 회원 목록에서 쓴다.
     */
    List<MemberRecordCount> countsByMembers(Collection<Long> memberIds);

    /**
     * 회원의 기록을 만든 시각 최신순(같으면 ID 큰 순)으로 사진 수와 함께 페이지로 준다. 관리자 회원 상세에서 쓴다.
     */
    Page<RecordDetail> recordDetailsOf(Long memberId, Pageable pageable);
}
