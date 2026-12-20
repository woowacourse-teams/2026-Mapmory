package com.mapmory.backend.travelrecord.application;

import com.mapmory.backend.common.exception.AcceptedLockConflictException;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.common.exception.LockWaitTimeouts;
import com.mapmory.backend.common.monitoring.MonitoredOperation;
import com.mapmory.backend.common.monitoring.OperationTimer;
import com.mapmory.backend.common.time.ServiceTime;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.application.ActiveMemberGuard;
import com.mapmory.backend.place.application.port.PlaceLookupPort;
import com.mapmory.backend.place.domain.PlaceDetails;
import com.mapmory.backend.place.domain.PlaceId;
import com.mapmory.backend.region.application.RegionResolver;
import com.mapmory.backend.region.application.RegionSuggester;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.tag.Tag;
import com.mapmory.backend.tag.TagRepository;
import com.mapmory.backend.tag.TagService;
import com.mapmory.backend.travelrecord.api.TravelRecordChanged;
import com.mapmory.backend.travelrecord.api.TravelRecordDeleted;
import com.mapmory.backend.travelrecord.application.listcache.TravelRecordListCache;
import com.mapmory.backend.travelrecord.domain.MediaOwner;
import com.mapmory.backend.travelrecord.domain.ObjectKeys;
import com.mapmory.backend.travelrecord.domain.OrphanedMediaRepository;
import com.mapmory.backend.travelrecord.domain.PhotoCaptureDates;
import com.mapmory.backend.travelrecord.domain.RecordTagIds;
import com.mapmory.backend.travelrecord.domain.RecordedPlace;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import com.mapmory.backend.travelrecord.exception.TravelRecordErrorCode;
import com.mapmory.backend.upload.api.UploadVerifier;
import com.mapmory.backend.upload.api.DerivedObjectKeys;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TravelRecordService {

    private static final Logger log = LoggerFactory.getLogger(TravelRecordService.class);
    private static final int MAX_PAGE_SIZE = 100;

    private final TravelRecordRepository travelRecordRepository;
    private final RegionResolver regionResolver;
    private final TagRepository tagRepository;
    private final TagService tagService;
    private final OperationTimer operationTimer;
    private final TravelRecordAssembler travelRecordAssembler;
    private final Clock clock;
    private final UploadVerifier uploadedObjectVerifier;
    private final PlaceLookupPort placeLookupPort;
    private final RegionSuggester regionSuggester;
    private final TransactionTemplate transactionTemplate;
    private final TransactionTemplate readOnlyTransactionTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final TravelRecordListCache travelRecordListCache;
    private final ActiveMemberGuard activeMemberGuard;
    private final OrphanedMediaRepository orphanedMediaRepository;
    private final DerivedObjectKeys derivedObjectKeys;
    private final PhotoRecordNotificationOutboxWriter notificationOutboxWriter;

    public TravelRecordService(
            TravelRecordRepository travelRecordRepository,
            RegionResolver regionResolver,
            TagRepository tagRepository,
            TagService tagService,
            OperationTimer operationTimer,
            TravelRecordAssembler travelRecordAssembler,
            Clock clock,
            UploadVerifier uploadedObjectVerifier,
            PlaceLookupPort placeLookupPort,
            RegionSuggester regionSuggester,
            PlatformTransactionManager transactionManager,
            ApplicationEventPublisher eventPublisher,
            TravelRecordListCache travelRecordListCache,
            ActiveMemberGuard activeMemberGuard,
            OrphanedMediaRepository orphanedMediaRepository,
            DerivedObjectKeys derivedObjectKeys,
            PhotoRecordNotificationOutboxWriter notificationOutboxWriter
    ) {
        this.travelRecordRepository = travelRecordRepository;
        this.regionResolver = regionResolver;
        this.tagRepository = tagRepository;
        this.tagService = tagService;
        this.operationTimer = operationTimer;
        this.travelRecordAssembler = travelRecordAssembler;
        this.clock = clock;
        this.uploadedObjectVerifier = uploadedObjectVerifier;
        this.placeLookupPort = placeLookupPort;
        this.regionSuggester = regionSuggester;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.readOnlyTransactionTemplate = new TransactionTemplate(transactionManager);
        this.eventPublisher = eventPublisher;
        this.travelRecordListCache = travelRecordListCache;
        this.activeMemberGuard = activeMemberGuard;
        this.orphanedMediaRepository = orphanedMediaRepository;
        this.derivedObjectKeys = derivedObjectKeys;
        this.notificationOutboxWriter = notificationOutboxWriter;
        this.readOnlyTransactionTemplate.setReadOnly(true);
    }

    /**
     * 외부 호출(Google 장소 조회, S3 업로드 확인)은 트랜잭션 밖에서 먼저 하고, DB 일만 트랜잭션으로 묶는다.
     * 트랜잭션은 시작할 때 커넥션을 빌려 끝날 때 돌려주므로, 안에서 외부를 기다리면 그동안 커넥션을 쥐고 있게 된다.
     *
     * <p>탈퇴 뒤 남은 access token으로는 만들지 못한다. 회원 확인은 커넥션을 더 빌리지 않도록 트랜잭션 안에서 한다.
     *
     * <p>같은 회원이 이미 저장된 기록과 똑같은 사진 키 묶음으로 다시 보내면 새로 만들지 않고 그 기록을 돌려준다(#783).
     * 앱은 저장 응답을 못 받으면 결과를 모른 채 실패로 보여 주고, 사용자가 다시 누르면 같은 키가 온다.
     * 사진 키는 업로드마다 새로 발급하므로 같은 키 묶음이면 같은 저장 시도다. 그래서 제목·내용이 달라도 처음 기록을 그대로 돌려준다.
     * 외부 호출(장소 조회, S3 확인) 전에 먼저 본다.
     *
     * <p>같은 저장이 동시에 두 번 오면 둘 다 앞의 확인을 지나칠 수 있다(#805). 그래서 저장 트랜잭션은 첫 쿼리로 회원 행을 잠그고,
     * 잠근 뒤 같은 저장을 한 번 더 본다. 늦은 요청은 앞 요청이 커밋할 때까지 기다렸다가 그 기록을 돌려받는다.
     * 잠그지 않으면 두 요청이 사진 키를 엇갈린 순서로 넣을 때 데드락(503)이, 아니면 유일 제약 위반(500)이 났다.
     * 일부만 겹치거나, 다른 회원의 기록이거나, 정리 큐의 키면 지금처럼 INVALID_OBJECT_KEY로 거절한다.
     */
    public CreatedTravelRecord create(Member member, TravelRecordCommand command) {
        LocalDate today = ServiceTime.today(clock);
        TravelRecord.validatePeriod(command.startDate(), command.endDate(), today);
        ObjectKeys objectKeys = ObjectKeys.from(command.objectKeys());
        PhotoCaptureDates captureDates = PhotoCaptureDates.from(command.capturedDates(), today);
        RecordTagIds tagIds = RecordTagIds.from(command.tagIds());
        Optional<TravelRecord> sameUpload = findSameUpload(member.getId(), objectKeys);
        if (sameUpload.isPresent()) {
            return replayed(member, command, sameUpload.get(), objectKeys);
        }
        PlaceDetails place = resolvePlace(command);
        uploadedObjectVerifier.verifyAllUploaded(member.getId(), objectKeys.values());

        return createInTransaction(member, command, objectKeys, captureDates, tagIds, place, today);
    }

    private CreatedTravelRecord createInTransaction(
            Member member,
            TravelRecordCommand command,
            ObjectKeys objectKeys,
            PhotoCaptureDates captureDates,
            RecordTagIds tagIds,
            PlaceDetails place,
            LocalDate today
    ) {
        return transactionTemplate.execute(status -> {
            // 첫 쿼리로 잠근다(#713). 같은 회원의 저장은 여기서 한 줄로 선다.
            activeMemberGuard.requireLocked(member.getId());
            Optional<TravelRecord> sameUpload = sameUploadOf(member.getId(), objectKeys);
            if (sameUpload.isPresent()) {
                return replayed(member, command, sameUpload.get(), objectKeys);
            }
            validateObjectKeysAreAvailable(objectKeys.values());
            Region region = resolveRegion(command, place);
            TravelRecord travelRecord = TravelRecord.of(
                    member,
                    region,
                    command.title(),
                    command.content(),
                    command.startDate(),
                    command.endDate(),
                    today
            );
            setPlace(travelRecord, place);
            travelRecord.synchronizeMedia(objectKeys, captureDates);
            travelRecord.retag(tagIds, findTags(member, tagIds));

            TravelRecord savedTravelRecord = travelRecordRepository.save(travelRecord);
            notificationOutboxWriter.save(savedTravelRecord.getId(), member.getId(), command.pushTokenId());
            eventPublisher.publishEvent(new TravelRecordChanged(member.getId()));

            return CreatedTravelRecord.created(savedTravelRecord);
        });
    }

    // 요청 키가 모두 이 회원의 한 기록에 붙어 있고, 그 기록의 사진이 요청 키와 정확히 같을 때만 그 기록이다.
    // 다른 회원의 기록이면 비어 있다고 답해 원래 검사(INVALID_OBJECT_KEY)로 보낸다. 누구 기록인지 응답으로 드러내지 않는다.
    private Optional<TravelRecord> findSameUpload(Long memberId, ObjectKeys objectKeys) {
        List<String> keys = objectKeys.values();
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        return readOnlyTransactionTemplate.execute(status -> {
            Optional<TravelRecord> sameUpload = sameUploadOf(memberId, objectKeys);
            if (sameUpload.isPresent()) {
                activeMemberGuard.require(memberId);
            }
            return sameUpload;
        });
    }

    // 트랜잭션 안에서 부른다. 저장 전 빠른 확인과, 회원 행을 잠근 뒤 다시 보는 확인이 같은 기준을 쓴다.
    private Optional<TravelRecord> sameUploadOf(Long memberId, ObjectKeys objectKeys) {
        List<String> keys = objectKeys.values();
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        List<MediaOwner> owners = travelRecordRepository.findMediaOwnersByObjectKeyIn(keys);
        if (owners.size() != keys.size()) {
            return Optional.empty();
        }
        Long travelRecordId = owners.getFirst().travelRecordId();
        boolean oneRecordOfMember = owners.stream().allMatch(owner ->
                owner.travelRecordId().equals(travelRecordId) && owner.memberId().equals(memberId));
        if (!oneRecordOfMember || travelRecordRepository.countMediaByTravelRecordId(travelRecordId) != keys.size()) {
            return Optional.empty();
        }
        return travelRecordRepository.findById(travelRecordId);
    }

    // 다시 온 저장인데 제목·내용·날짜가 처음과 다르면 WARN으로 남긴다. 처음 기록을 그대로 돌려주므로 두 번째 값은 버려진다.
    // 같은 저장 시도라는 가정이 깨지는 신호라 건수를 본다. 값은 개인 정보라 남기지 않고 다른 칸 이름만 남긴다.
    private CreatedTravelRecord replayed(
            Member member,
            TravelRecordCommand command,
            TravelRecord travelRecord,
            ObjectKeys objectKeys
    ) {
        List<String> mismatchedFields = mismatchedFields(command, travelRecord);
        (mismatchedFields.isEmpty() ? log.atInfo() : log.atWarn())
                .addKeyValue("event", "TRAVEL_RECORD_CREATE_REPLAYED")
                .addKeyValue("memberId", member.getId())
                .addKeyValue("travelRecordId", travelRecord.getId())
                .addKeyValue("photoCount", objectKeys.values().size())
                .addKeyValue("mismatchedFields", String.join(",", mismatchedFields))
                .log(mismatchedFields.isEmpty()
                        ? "같은 사진 키 묶음으로 다시 온 저장에 이미 있던 기록을 돌려준다"
                        : "같은 사진 키 묶음으로 다시 온 저장의 내용이 처음과 달라, 처음 기록을 그대로 돌려준다");
        return CreatedTravelRecord.replayed(travelRecord);
    }

    // 저장할 때와 같은 기준으로 맞춰 비교한다. 빈 제목은 "", 없는 내용은 ""로 저장된다(TravelTitle, TravelRecord).
    static List<String> mismatchedFields(TravelRecordCommand command, TravelRecord travelRecord) {
        List<String> fields = new ArrayList<>();
        String title = command.title() == null || command.title().isBlank() ? "" : command.title();
        if (!title.equals(travelRecord.getTitle())) {
            fields.add("title");
        }
        String content = command.content() == null ? "" : command.content();
        if (!content.equals(travelRecord.getContent())) {
            fields.add("content");
        }
        if (!Objects.equals(command.startDate(), travelRecord.getStartDate())) {
            fields.add("startDate");
        }
        if (!Objects.equals(command.endDate(), travelRecord.getEndDate())) {
            fields.add("endDate");
        }
        return fields;
    }

    @Transactional(readOnly = true)
    public TravelRecordDetail findById(Member member, Long travelRecordId) {
        TravelRecord travelRecord = findOwnedTravelRecord(member, travelRecordId);
        return travelRecordAssembler.assembleDetail(travelRecord);
    }

    /**
     * 외부 호출을 트랜잭션 밖에 두려고 읽기와 쓰기를 두 트랜잭션으로 나눈다.
     * 읽기에서 새로 추가된 사진을 구해 S3로 확인하고, 쓰기에서 기록을 다시 읽어 그사이 삭제됐으면 TRAVEL_RECORD_NOT_FOUND로 끝낸다.
     * 그사이 사진 목록이 바뀌어 확인하지 않은 키가 새 사진으로 보이더라도, 그 키는 읽을 때 기록에 붙어 있던 사진이라
     * 처음 붙일 때 확인을 거쳤으므로 다시 확인하지 않는다. 떨어져 나간 키는 정리 큐에 있는 동안 다시 붙이지 못하므로
     * ({@link #validateObjectKeysAreAvailable}), 읽기와 쓰기 사이의 몇 초에 배치가 지우고 큐에서도 없앤 드문 경우에만
     * 객체가 없는 키가 붙을 수 있다.
     *
     * <p>쓰기는 기록 행을 먼저 잠근다({@link #lockOwnedTravelRecord}). 같은 기록을 동시에 고치면 늦은 요청이
     * 앞 요청이 커밋한 사진·태그와 비교하므로, 두 요청의 몫이 합쳐지거나(상한 초과) 같은 행을 두 번 넣고 지우다 실패하지 않는다.
     * 결과는 나중에 끝난 요청 그대로다.
     *
     * <p>뺄 태그가 그 순간 지워지면 수정이 실패할 수 있다(#753). 태그 삭제의 ON DELETE CASCADE가 연결 행을 먼저 지워 수정이 그 행을
     * 다시 지우려다 0행이 되거나({@link OptimisticLockingFailureException}), 연결 행의 PK와 유니크 인덱스를 서로 반대 순서로 잠가
     * 데드락이 난다({@link PessimisticLockingFailureException}). 둘 다 바로 실패하므로 그때는 한 번 다시 한다.
     * 같은 예외로 오는 잠금 대기 시간 초과는 다시 하지 않는다({@link LockWaitTimeouts}). 실패한 시도는 통째로 롤백되고, 수정은 전체 교체라
     * 다시 해도 결과가 같으며, 두 번째는 태그 삭제가 커밋된 뒤를 본다. 다시 해도 실패하면 받아들인 충돌
     * ({@link AcceptedLockConflictException})로 감싸 던져, {@code LockConflictExceptionHandler}가 503 + Retry-After로 응답하고 WARN으로 남긴다.
     * 태그를 미리 잠가 이 경합을 없애지 않은 이유는 #753에 있다. 같은 사용자가 몇 ms 안에 두 기기로 겹쳐야 생기고, 실패해도 데이터는
     * 그대로인데, 잠금을 넣으면 기록 수정마다 태그를 잠그고 잠금 순서 규칙이 하나 늘어서다.
     */
    public TravelRecordDetail update(
            Member member,
            Long travelRecordId,
            TravelRecordCommand command
    ) {
        try {
            return updateOnce(member, travelRecordId, command);
        } catch (PessimisticLockingFailureException | OptimisticLockingFailureException exception) {
            // 잠금 대기 시간 초과는 한도까지 기다린 뒤라 다시 하면 요청이 두 배로 길어진다. 다시 하지 않는다.
            if (LockWaitTimeouts.isLockWaitTimeout(exception)) {
                throw exception;
            }
            log.atInfo()
                    .addKeyValue("event", "TRAVEL_RECORD_UPDATE_RETRIED")
                    .addKeyValue("travelRecordId", travelRecordId)
                    .addKeyValue("exception", exception.getClass().getSimpleName())
                    .log("기록 수정이 겹친 요청과 잠금 충돌해 한 번 다시 한다");
            try {
                return updateOnce(member, travelRecordId, command);
            } catch (PessimisticLockingFailureException | OptimisticLockingFailureException again) {
                if (LockWaitTimeouts.isLockWaitTimeout(again)) {
                    throw again;
                }
                // 받아들이기로 한 경합이라 WARN으로 남기게 감싼다. 감싸지 않은 잠금 충돌은 순서 위반 신호로 보고 ERROR로 남는다.
                throw new AcceptedLockConflictException("#753", again);
            }
        }
    }

    private TravelRecordDetail updateOnce(
            Member member,
            Long travelRecordId,
            TravelRecordCommand command
    ) {
        LocalDate today = ServiceTime.today(clock);
        TravelRecord.validatePeriod(command.startDate(), command.endDate(), today);
        ObjectKeys objectKeys = ObjectKeys.from(command.objectKeys());
        PhotoCaptureDates captureDates = PhotoCaptureDates.from(command.capturedDates(), today);
        RecordTagIds tagIds = RecordTagIds.from(command.tagIds());
        PlaceDetails place = resolvePlace(command);

        List<String> newObjectKeys = readOnlyTransactionTemplate.execute(status -> {
            TravelRecord travelRecord = findOwnedTravelRecord(member, travelRecordId);
            List<String> keys = travelRecord.newObjectKeys(objectKeys);
            validateObjectKeysAreAvailable(keys);
            return keys;
        });
        uploadedObjectVerifier.verifyAllUploaded(member.getId(), newObjectKeys);

        return transactionTemplate.execute(status -> {
            TravelRecord travelRecord = lockOwnedTravelRecord(member, travelRecordId);
            validateObjectKeysAreAvailable(travelRecord.newObjectKeys(objectKeys));
            Region region = resolveRegion(command, place);

            travelRecord.update(
                    region,
                    command.title(),
                    command.content(),
                    command.startDate(),
                    command.endDate(),
                    today
            );
            setPlace(travelRecord, place);
            List<String> removedKeys = travelRecord.mediaKeysRemovedBy(objectKeys);
            operationTimer.record(
                    MonitoredOperation.MEDIA_SYNC,
                    () -> {
                        travelRecord.synchronizeMedia(objectKeys, captureDates);
                        travelRecordRepository.flush();
                        return travelRecord.getMedia();
                    }
            );
            enqueueOrphaned(removedKeys);
            // 태그 변경은 커밋 때 함께 나간다. 타이머 안에서 바꾸면 MEDIA_SYNC에 태그 쓰기가 섞인다.
            List<Tag> tags = findTags(member, tagIds);
            travelRecord.retag(tagIds, tags);
            eventPublisher.publishEvent(new TravelRecordChanged(member.getId()));

            return travelRecordAssembler.assembleDetail(travelRecord, tags);
        });
    }

    /**
     * 수정과 같이 기록 행을 먼저 잠근다. 잠그지 않으면 겹친 수정이 붙인 사진을 읽지 못해 정리 큐에 넣지 않고,
     * 사진 행은 DB의 ON DELETE CASCADE로 사라져 그 S3 객체를 아무도 지우지 않는다.
     */
    @Transactional
    public void delete(Member member, Long travelRecordId) {
        TravelRecord travelRecord = lockOwnedTravelRecord(member, travelRecordId);

        enqueueOrphaned(travelRecord.allMediaKeys());
        travelRecordRepository.delete(travelRecord);
        eventPublisher.publishEvent(new TravelRecordChanged(member.getId()));
        eventPublisher.publishEvent(new TravelRecordDeleted(travelRecordId, member.getId()));
    }

    /**
     * 캐시에 있으면 DB에 가지 않고 트랜잭션도 열지 않는다. 썸네일 URL만 매번 새로 서명한다.
     * 캐시에 있다는 건 같은 회원이 같은 조건으로 검증을 통과했다는 뜻이다. 지역은 바뀌지 않고,
     * 태그가 바뀌거나 삭제되면 그 회원 캐시를 비우므로 검증을 다시 하지 않는다.
     */
    public TravelRecordSummaries findAll(
            Member member,
            String countryCode,
            String provinceCode,
            String districtCode,
            Long tagId,
            int page,
            int size
    ) {
        validatePagination(page, size);
        TravelRecordListCache.Key key = new TravelRecordListCache.Key(
                member.getId(), countryCode, provinceCode, districtCode, tagId, page, size);
        TravelRecordListPage listPage = travelRecordListCache.get(key, () -> readOnlyTransactionTemplate.execute(
                status -> loadListPage(member, countryCode, provinceCode, districtCode, tagId, page, size)));
        return travelRecordAssembler.signThumbnails(listPage);
    }

    private TravelRecordListPage loadListPage(
            Member member,
            String countryCode,
            String provinceCode,
            String districtCode,
            Long tagId,
            int page,
            int size
    ) {
        Long memberId = member.getId();
        Pageable pageable = createPageable(page, size);
        if (tagId != null) {
            tagService.getOwnedTag(member, tagId);
        }

        Page<TravelRecord> travelRecords = regionResolver.resolveIfPresent(countryCode, provinceCode, districtCode)
                .map(region -> travelRecordRepository.findByMemberIdInRegion(memberId, region, tagId, pageable))
                .orElseGet(() -> travelRecordRepository.findByMemberIdAndOptionalTagId(memberId, tagId, pageable));

        return travelRecordAssembler.assembleListPage(travelRecords);
    }

    // 트랜잭션의 첫 조회로 불러야 한다. 그래야 잠금을 기다린 뒤 앞 요청이 커밋한 상태를 읽는다.
    private TravelRecord lockOwnedTravelRecord(Member member, Long travelRecordId) {
        travelRecordRepository.lockByIdAndMemberId(travelRecordId, member.getId())
                .orElseThrow(() -> new BusinessException(TravelRecordErrorCode.TRAVEL_RECORD_NOT_FOUND));
        return findOwnedTravelRecord(member, travelRecordId);
    }

    private TravelRecord findOwnedTravelRecord(Member member, Long travelRecordId) {
        return travelRecordRepository.findByIdAndMemberId(travelRecordId, member.getId())
                .orElseThrow(() -> new BusinessException(TravelRecordErrorCode.TRAVEL_RECORD_NOT_FOUND));
    }

    private void validatePagination(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(
                    TravelRecordErrorCode.INVALID_PAGINATION,
                    "page는 0 이상이고 size는 1 이상 %d 이하여야 합니다.".formatted(MAX_PAGE_SIZE)
            );
        }
    }

    private Pageable createPageable(int page, int size) {
        return PageRequest.of(
                page,
                size,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
    }

    private Region resolveRegion(TravelRecordCommand command, PlaceDetails place) {
        if (!command.hasRegion()) {
            if (place == null) {
                throw new BusinessException(TravelRecordErrorCode.REGION_REQUIRED);
            }
            return regionSuggester.suggest(place.address())
                    .orElseThrow(() -> new BusinessException(TravelRecordErrorCode.REGION_REQUIRED,
                            "장소의 지역을 자동으로 찾지 못했습니다. 지역을 직접 선택해 주세요."));
        }
        return regionResolver.resolve(command.countryCode(), command.provinceCode(), command.districtCode());
    }

    private PlaceDetails resolvePlace(TravelRecordCommand command) {
        if (command.placeId() == null) {
            return null;
        }
        // 지역이 없으면 장소로 지역을 정해야 해서 제공자에 다시 조회한다. 있으면 다시 조회하지 않고 ID와 출처만 붙인다.
        // 이때 장소 국가를 모르므로 요청 지역과 맞는지 확인하지 않는다. 앱을 고쳐 다른 나라 장소를 붙여도 그 회원의 기록에만 영향이 간다.
        PlaceId placeId = PlaceId.from(command.placeId());
        return !command.hasRegion()
                ? placeLookupPort.findDetails(placeId, null)
                : PlaceDetails.withoutLookup(placeId, placeLookupPort.provider());
    }

    private void setPlace(TravelRecord travelRecord, PlaceDetails place) {
        travelRecord.setPlace(place == null ? null : new RecordedPlace(
                place.provider().code(), place.id().value(), place.name(),
                place.provider().attribution(), place.provider().attributionUrl()));
    }

    /**
     * 회원의 태그만 조회한다. 애그리거트도 소유를 확인하지만, 남의 태그가 있는지 드러내지 않도록 조회부터 회원으로 거른다.
     * 붙이는 동안 태그가 지워지지 않도록 공유 잠금으로 읽는다({@link TagRepository#findAllForShareByMemberIdAndIdIn}).
     */
    private List<Tag> findTags(Member member, RecordTagIds tagIds) {
        if (tagIds.isEmpty()) {
            return List.of();
        }
        return tagRepository.findAllForShareByMemberIdAndIdIn(member.getId(), tagIds.values());
    }

    /**
     * 다른 기록이 쓰는 키와 정리 큐에 있는 키는 붙이지 않는다.
     *
     * <p>정리 큐의 키는 기록에서 뺀 사진이다. 예전 화면이 남은 다른 기기가 저장하면 이 키가 다시 온다.
     * 정리 배치는 "붙어 있지 않음"을 확인한 뒤 S3에서 지우므로, 그 사이에 다시 붙으면 기록에 붙은 사진의 파일이 지워진다.
     * 배치는 S3에서 지운 뒤에야 큐에서 행을 없애므로, 큐에 있는 동안 거절하면 그 틈에 붙지 않는다.
     * 배치가 끝난 뒤에는 S3 확인에서 거절되므로({@code MEDIA_NOT_UPLOADED}) 뺀 사진은 언제 와도 다시 붙지 않는다.
     * 같은 사진을 사진첩에서 다시 고르면 새 키로 올라가므로 막히지 않는다.
     */
    private void validateObjectKeysAreAvailable(List<String> newObjectKeys) {
        if (newObjectKeys.isEmpty()) {
            return;
        }
        if (travelRecordRepository.existsMediaByObjectKeyIn(newObjectKeys)) {
            throw new BusinessException(TravelRecordErrorCode.INVALID_OBJECT_KEY);
        }
        if (orphanedMediaRepository.existsByObjectKeyIn(newObjectKeys)) {
            throw new BusinessException(TravelRecordErrorCode.INVALID_OBJECT_KEY,
                    "기록에서 뺀 사진은 다시 붙일 수 없습니다. 사진을 다시 골라 주세요.");
        }
    }

    // 썸네일 워커(렌더러)가 이 트랜잭션과 겹쳐 thumb_key를 채울 수 있다. 여기서 읽은 키에는 그 썸네일이 없으므로,
    // 원본에서 만들어질 썸네일 키도 함께 넣는다. 없는 객체를 지우는 것은 S3에서 성공한다(ADR 0029).
    private void enqueueOrphaned(Collection<String> keys) {
        keys.stream()
                .flatMap(key -> Stream.concat(Stream.of(key), derivedObjectKeys.thumbnailOf(key).stream()))
                .distinct()
                .forEach(orphanedMediaRepository::enqueue);
    }

}
