package com.mapmory.backend.travelrecord.application;

import com.mapmory.backend.travelrecord.api.ExpiringUrl;
import com.mapmory.backend.travelrecord.api.MemberRecordCount;
import com.mapmory.backend.travelrecord.api.OwnedRecord;
import com.mapmory.backend.travelrecord.api.RecordBrief;
import com.mapmory.backend.travelrecord.api.RecordDetail;
import com.mapmory.backend.travelrecord.api.RecordSnapshot;
import com.mapmory.backend.travelrecord.api.RecordView;
import com.mapmory.backend.travelrecord.api.RegionRecordCount;
import com.mapmory.backend.travelrecord.api.TravelRecordQuery;
import com.mapmory.backend.travelrecord.domain.RecordMedia;
import com.mapmory.backend.travelrecord.domain.RecordedPlace;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import com.mapmory.backend.travelrecord.infrastructure.AdminRecordReader;
import com.mapmory.backend.travelrecord.infrastructure.RecordMediaCounter;
import com.mapmory.backend.travelrecord.infrastructure.RecordMediaUrlService;
import com.mapmory.backend.travelrecord.infrastructure.RegionRecordCounter;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link TravelRecordQuery}의 구현. 기록은 한 번, 사진은 {@code findMediaByTravelRecordIdIn} 한 번으로 묶어 읽는다.
 *
 * <p>서명은 서버 안의 계산이라 쿼리가 아니다. 썸네일 규칙은 기록 목록 화면과 같다(썸네일 키가 없으면 원본).
 * 서명은 CPU를 쓰므로 커넥션을 쥔 채 하지 않도록 {@link #snapshotsOf}(읽기)와 {@link #sign}(서명)을 나눠 둔다(#802).
 */
@Service
@Transactional(readOnly = true)
public class TravelRecordQueryService implements TravelRecordQuery {

    private final TravelRecordRepository travelRecordRepository;
    private final RecordMediaUrlService recordMediaUrlService;
    private final RegionRecordCounter regionRecordCounter;
    private final RecordMediaCounter recordMediaCounter;
    private final AdminRecordReader adminRecordReader;

    public TravelRecordQueryService(TravelRecordRepository travelRecordRepository,
                                    RecordMediaUrlService recordMediaUrlService,
                                    RegionRecordCounter regionRecordCounter,
                                    RecordMediaCounter recordMediaCounter,
                                    AdminRecordReader adminRecordReader) {
        this.travelRecordRepository = travelRecordRepository;
        this.recordMediaUrlService = recordMediaUrlService;
        this.regionRecordCounter = regionRecordCounter;
        this.recordMediaCounter = recordMediaCounter;
        this.adminRecordReader = adminRecordReader;
    }

    @Override
    public Optional<OwnedRecord> findOwned(Long travelRecordId, Long memberId) {
        return travelRecordRepository.findByIdAndMemberId(travelRecordId, memberId)
                .map(travelRecord -> new OwnedRecord(
                        travelRecord.getId(),
                        travelRecord.memberId(),
                        travelRecord.getTitle(),
                        travelRecord.getRegion().getId(),
                        travelRecordRepository.findMediaByTravelRecordIdIn(List.of(travelRecord.getId())).size()));
    }

    @Override
    public List<RegionRecordCount> countsByRegion(Long memberId, Long tagId) {
        return regionRecordCounter.count(memberId, tagId);
    }

    @Override
    public long countMedia(Long memberId) {
        return recordMediaCounter.count(memberId);
    }

    @Override
    public long countAll() {
        return adminRecordReader.countAll();
    }

    @Override
    public long countCreatedBetween(LocalDateTime fromInclusive, LocalDateTime toExclusive) {
        return adminRecordReader.countCreatedBetween(fromInclusive, toExclusive);
    }

    @Override
    public long countAllMedia() {
        return adminRecordReader.countAllMedia();
    }

    @Override
    public List<MemberRecordCount> countsByMembers(Collection<Long> memberIds) {
        return adminRecordReader.countsByMembers(memberIds);
    }

    @Override
    public Page<RecordDetail> recordDetailsOf(Long memberId, Pageable pageable) {
        return adminRecordReader.recordDetailsOf(memberId, pageable);
    }

    @Override
    public List<RecordBrief> briefsOf(Collection<Long> travelRecordIds) {
        if (travelRecordIds.isEmpty()) {
            return List.of();
        }
        List<TravelRecord> travelRecords = travelRecordRepository.findAllByIdIn(travelRecordIds);
        Map<Long, List<RecordMedia>> media = mediaByTravelRecordId(travelRecordIds);
        return travelRecords.stream()
                .map(travelRecord -> toBrief(travelRecord, media.getOrDefault(travelRecord.getId(), List.of())))
                .toList();
    }

    @Override
    public List<RecordView> viewsOf(Collection<Long> travelRecordIds) {
        return sign(snapshotsOf(travelRecordIds));
    }

    @Override
    public List<RecordSnapshot> snapshotsOf(Collection<Long> travelRecordIds) {
        if (travelRecordIds.isEmpty()) {
            return List.of();
        }
        List<TravelRecord> travelRecords = travelRecordRepository.findAllByIdIn(travelRecordIds);
        Map<Long, List<RecordMedia>> media = mediaByTravelRecordId(travelRecordIds);
        return travelRecords.stream()
                .map(travelRecord -> toSnapshot(travelRecord, media.getOrDefault(travelRecord.getId(), List.of())))
                .toList();
    }

    // 클래스의 읽기 트랜잭션을 열지 않는다. 트랜잭션 안에서 부르면(viewsOf) 그 트랜잭션에서 그대로 서명한다.
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<RecordView> sign(List<RecordSnapshot> snapshots) {
        return snapshots.stream().map(this::toView).toList();
    }

    // 쿼리가 기록 id, sortOrder 순으로 정렬해 주므로 기록마다 묶은 목록도 sortOrder 순이다.
    private Map<Long, List<RecordMedia>> mediaByTravelRecordId(Collection<Long> travelRecordIds) {
        return travelRecordRepository.findMediaByTravelRecordIdIn(travelRecordIds).stream()
                .collect(Collectors.groupingBy(RecordMedia::travelRecordId));
    }

    private RecordBrief toBrief(TravelRecord travelRecord, List<RecordMedia> media) {
        ExpiringUrl cover = media.isEmpty()
                ? null
                : recordMediaUrlService.createViewUrl(media.getFirst().getThumbnailObjectKey());
        return new RecordBrief(
                travelRecord.getId(),
                travelRecord.memberId(),
                travelRecord.getTitle(),
                travelRecord.getRegion().getId(),
                travelRecord.getStartDate(),
                travelRecord.getEndDate() == null ? travelRecord.getStartDate() : travelRecord.getEndDate(),
                media.size(),
                cover
        );
    }

    private static RecordSnapshot toSnapshot(TravelRecord travelRecord, List<RecordMedia> media) {
        RecordedPlace place = travelRecord.getPlace();
        return new RecordSnapshot(
                travelRecord.getId(),
                travelRecord.memberId(),
                travelRecord.getTitle(),
                travelRecord.getContent(),
                travelRecord.getStartDate(),
                travelRecord.getEndDate(),
                place == null ? null : place.name(),
                media.stream()
                        .map(recordMedia -> new RecordSnapshot.PhotoKeys(
                                recordMedia.getId(),
                                recordMedia.getObjectKey(),
                                recordMedia.getThumbnailObjectKey(),
                                recordMedia.getSortOrder(),
                                recordMedia.getCapturedDate()))
                        .toList()
        );
    }

    private RecordView toView(RecordSnapshot snapshot) {
        return new RecordView(
                snapshot.id(),
                snapshot.memberId(),
                snapshot.title(),
                snapshot.content(),
                snapshot.startDate(),
                snapshot.endDate(),
                snapshot.placeName(),
                snapshot.photos().stream()
                        .map(photo -> new RecordView.PhotoView(
                                photo.id(),
                                recordMediaUrlService.createViewUrl(photo.objectKey()),
                                recordMediaUrlService.createViewUrl(photo.thumbnailObjectKey()),
                                photo.sortOrder(),
                                photo.capturedDate()))
                        .toList()
        );
    }
}
