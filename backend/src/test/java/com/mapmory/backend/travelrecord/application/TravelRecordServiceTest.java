package com.mapmory.backend.travelrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.mapmory.backend.common.cache.DeploymentCacheControl;
import com.mapmory.backend.common.exception.AcceptedLockConflictException;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.common.monitoring.MonitoredOperation;
import com.mapmory.backend.common.monitoring.OperationTimer;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.member.application.ActiveMemberGuard;
import com.mapmory.backend.place.application.port.PlaceLookupPort;
import com.mapmory.backend.place.domain.PlaceDetails;
import com.mapmory.backend.place.domain.PlaceId;
import com.mapmory.backend.place.domain.PlaceProvider;
import com.mapmory.backend.recordmedia.ExpiringUrl;
import com.mapmory.backend.recordmedia.RecordMediaUrlService;
import com.mapmory.backend.region.application.RegionResolver;
import com.mapmory.backend.region.application.RegionSuggester;
import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.region.domain.RegionAddress;
import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.tag.Tag;
import com.mapmory.backend.tag.TagRepository;
import com.mapmory.backend.tag.TagService;
import com.mapmory.backend.travelrecord.TravelRecordChangedEvent;
import com.mapmory.backend.travelrecord.application.listcache.TravelRecordListCache;
import com.mapmory.backend.travelrecord.application.listcache.TravelRecordListCacheProperties;
import com.mapmory.backend.travelrecord.domain.ObjectKeys;
import com.mapmory.backend.travelrecord.domain.OrphanedMediaRepository;
import com.mapmory.backend.travelrecord.domain.RecordMedia;
import com.mapmory.backend.travelrecord.domain.RecordedPlace;
import com.mapmory.backend.travelrecord.domain.TravelRecord;
import com.mapmory.backend.travelrecord.domain.TravelRecordListMediaSummary;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import com.mapmory.backend.upload.service.UploadedObjectVerifier;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.hibernate.exception.LockTimeoutException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
class TravelRecordServiceTest {

    private static final PlaceProvider GOOGLE =
            new PlaceProvider("GOOGLE", "Google Maps", "https://www.google.com/maps");
    private static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDate TODAY = LocalDate.of(2026, 8, 27);
    // 기록에는 사진이 1장 이상 있어야 한다. 사진 자체를 보지 않는 테스트가 쓰는 한 장이다.
    private static final List<String> PHOTOS = List.of("mapmory/travel-records/10/photo.jpg");
    private static final Clock FIXED_CLOCK = Clock.fixed(
            TODAY.atStartOfDay(SERVICE_ZONE).toInstant(),
            SERVICE_ZONE
    );

    @Mock
    private TravelRecordRepository travelRecordRepository;

    @Mock
    private RegionResolver regionResolver;

    @Mock
    private TagRepository tagRepository;

    @Mock
    private TagService tagService;

    @Mock
    private RecordMediaUrlService recordMediaUrlService;

    @Mock
    private UploadedObjectVerifier uploadedObjectVerifier;
    @Mock
    private PlaceLookupPort placeLookupPort;
    @Mock
    private RegionSuggester regionSuggester;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private ActiveMemberGuard activeMemberGuard;
    @Spy
    private OperationTimer operationTimer = new OperationTimer(new SimpleMeterRegistry());

    private TravelRecordService travelRecordService;

    private final TravelRecordListCache travelRecordListCache = new TravelRecordListCache(
            new TravelRecordListCacheProperties(1_000, Duration.ofMinutes(30)),
            new SimpleMeterRegistry(),
            new DeploymentCacheControl(DeploymentCacheControl.Mode.NORMAL)
    );

    private Member member;

    @BeforeEach
    void setUp() {
        member = mock(Member.class);
        lenient().when(member.getId()).thenReturn(10L);
        // 수정·삭제는 기록 행을 잠근 뒤 읽는다. 잠금은 행이 있으면 id를 돌려주고, 없는 기록은 뒤의 조회에서 걸러진다.
        lenient().when(travelRecordRepository.lockByIdAndMemberId(anyLong(), anyLong()))
                .thenAnswer(invocation -> Optional.of(invocation.getArgument(0)));
        lenient().when(recordMediaUrlService.createViewUrl(anyString()))
                .thenAnswer(invocation -> new ExpiringUrl(
                        "https://download.example/" + invocation.getArgument(0),
                        300L
                ));
        travelRecordService = new TravelRecordService(
                travelRecordRepository,
                regionResolver,
                tagRepository,
                tagService,
                operationTimer,
                new TravelRecordAssembler(
                        travelRecordRepository,
                        recordMediaUrlService
                ),
                FIXED_CLOCK,
                uploadedObjectVerifier,
                placeLookupPort,
                regionSuggester,
                mock(PlatformTransactionManager.class),
                eventPublisher,
                travelRecordListCache,
                activeMemberGuard,
                mock(OrphanedMediaRepository.class),
                mock(com.mapmory.backend.upload.storage.DerivedObjectKeys.class),
                mock(PhotoRecordNotificationOutboxWriter.class)
        );
    }

    @Test
    void 국가_단위_여행_일지를_생성한다() {
        Region japan = mock(Region.class);
        TravelRecordCommand command = new TravelRecordCommand(
                "JP", null, null, "일본 여행", "", LocalDate.of(2026, 8, 11), null, PHOTOS, List.of(1L), null
        );

        when(regionResolver.resolve("JP", null, null)).thenReturn(japan);
        when(tagRepository.findAllForShareByMemberIdAndIdIn(10L, List.of(1L)))
                .thenReturn(List.of(tag(1L)));
        when(travelRecordRepository.save(any(TravelRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TravelRecord result = travelRecordService.create(member, command).travelRecord();

        assertThat(result).isNotNull();
        verify(regionResolver).resolve("JP", null, null);
        verify(travelRecordRepository).save(any(TravelRecord.class));
        verify(tagRepository).findAllForShareByMemberIdAndIdIn(10L, List.of(1L));
    }

    @Test
    void 태그가_다섯_개를_넘으면_사진_확인과_태그_조회_전에_거절한다() {
        TravelRecordCommand command = new TravelRecordCommand(
                "JP", null, null, "일본 여행", "", LocalDate.of(2026, 8, 11), null,
                List.of("mapmory/travel-records/10/a.jpg"), List.of(1L, 2L, 3L, 4L, 5L, 6L), null
        );

        assertThatThrownBy(() -> travelRecordService.create(member, command))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode().code())
                .isEqualTo("TOO_MANY_TAGS");
        verify(uploadedObjectVerifier, never()).verifyAllUploaded(anyLong(), anyList());
        verifyNoInteractions(tagRepository, travelRecordRepository);
    }

    @Test
    void 빈_Object_Key는_사진_확인_전에_형식_오류로_거절한다() {
        TravelRecordCommand command = new TravelRecordCommand(
                "JP", null, null, "일본 여행", "", LocalDate.of(2026, 8, 11), null,
                List.of("mapmory/travel-records/10/a.jpg", " "), List.of(), null
        );

        assertError(() -> travelRecordService.create(member, command), "INVALID_OBJECT_KEY");
        verify(uploadedObjectVerifier, never()).verifyAllUploaded(anyLong(), anyList());
        verifyNoInteractions(travelRecordRepository);
    }

    @Test
    void 중복_Object_Key로_고치면_사진_확인과_조회_전에_거절한다() {
        String key = "mapmory/travel-records/10/a.jpg";
        TravelRecordCommand command = new TravelRecordCommand(
                "JP", null, null, "일본 여행", "", LocalDate.of(2026, 8, 11), null,
                List.of(key, key), List.of(), null
        );

        assertError(() -> travelRecordService.update(member, 101L, command), "INVALID_OBJECT_KEY");
        verify(uploadedObjectVerifier, never()).verifyAllUploaded(anyLong(), anyList());
        verifyNoInteractions(travelRecordRepository);
    }

    @Test
    void 남의_태그로는_여행_일지를_만들지_않는다() {
        TravelRecordCommand command = new TravelRecordCommand(
                "JP", null, null, "일본 여행", "", LocalDate.of(2026, 8, 11), null, PHOTOS, List.of(1L), null
        );
        when(regionResolver.resolve("JP", null, null)).thenReturn(mock(Region.class));
        when(tagRepository.findAllForShareByMemberIdAndIdIn(10L, List.of(1L)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> travelRecordService.create(member, command))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode().code())
                .isEqualTo("TAG_NOT_FOUND");
        verify(travelRecordRepository, never()).save(any(TravelRecord.class));
    }

    @Test
    void 선택한_장소를_제공자와_출처_표기와_함께_여행_일지에_저장한다() {
        Region district = mock(Region.class);
        TravelRecordCommand command = new TravelRecordCommand(
                "KR", "11", "11560", "한강 산책", "",
                LocalDate.of(2026, 8, 11), null, PHOTOS, List.of(), "ChIJ-park"
        );
        when(regionResolver.resolve("KR", "11", "11560")).thenReturn(district);
        when(placeLookupPort.provider()).thenReturn(GOOGLE);
        when(travelRecordRepository.save(any(TravelRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TravelRecord result = travelRecordService.create(member, command).travelRecord();

        assertThat(result.getRegion()).isEqualTo(district);
        assertThat(result.getPlace()).isEqualTo(new RecordedPlace(
                "GOOGLE", "ChIJ-park", null, "Google Maps", "https://www.google.com/maps"));
        verify(placeLookupPort, never()).findDetails(any(), any());
    }

    @Test
    void 장소_ID만_보내면_장소로_추천한_지역에_저장한다() {
        Region district = mock(Region.class);
        TravelRecordCommand command = new TravelRecordCommand(
                null, null, null, "한강 산책", "",
                LocalDate.of(2026, 8, 11), null, PHOTOS, List.of(), "ChIJ-park"
        );
        RegionAddress address = new RegionAddress("KR", "서울특별시", List.of("영등포구"));
        PlaceDetails place = new PlaceDetails(PlaceId.from("ChIJ-park"), null, address, GOOGLE);
        when(placeLookupPort.findDetails(PlaceId.from("ChIJ-park"), null)).thenReturn(place);
        when(regionSuggester.suggest(address)).thenReturn(Optional.of(district));
        when(travelRecordRepository.save(any(TravelRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TravelRecord result = travelRecordService.create(member, command).travelRecord();

        assertThat(result.getRegion()).isEqualTo(district);
        assertThat(result.getPlace().id()).isEqualTo("ChIJ-park");
    }

    @Test
    void 장소로_지역을_찾지_못하면_직접_지역을_고르게_한다() {
        TravelRecordCommand command = new TravelRecordCommand(
                null, null, null, "한강 산책", "",
                LocalDate.of(2026, 8, 11), null, PHOTOS, List.of(), "ChIJ-park"
        );
        PlaceDetails place = new PlaceDetails(PlaceId.from("ChIJ-park"), null,
                new RegionAddress("KR", null, List.of()), GOOGLE);
        when(placeLookupPort.findDetails(PlaceId.from("ChIJ-park"), null)).thenReturn(place);

        assertThatThrownBy(() -> travelRecordService.create(member, command))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getErrorCode().code())
                        .isEqualTo("REGION_REQUIRED"));
        verify(travelRecordRepository, never()).save(any(TravelRecord.class));
    }

    @Test
    void 본문이_null이면_빈_문자열로_정규화해_여행_일지를_생성한다() {
        Region japan = mock(Region.class);
        TravelRecordCommand command = new TravelRecordCommand(
                "JP", null, null, "일본 여행", null, LocalDate.of(2026, 8, 11), null, PHOTOS, List.of(), null
        );

        when(regionResolver.resolve("JP", null, null)).thenReturn(japan);
        when(travelRecordRepository.save(any(TravelRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TravelRecord result = travelRecordService.create(member, command).travelRecord();

        assertThat(result.getContent()).isEmpty();
    }

    @Test
    void 종료일이_시작일보다_빠르면_여행_일지를_생성하지_않는다() {
        LocalDate startDate = TODAY.minusDays(1);
        TravelRecordCommand command = createCommand(startDate, startDate.minusDays(1));

        assertInvalidTravelDates(command);
    }

    @Test
    void 시작일이_미래이면_여행_일지를_생성하지_않는다() {
        TravelRecordCommand command = createCommand(
                TODAY.plusDays(1),
                null
        );

        assertInvalidTravelDates(command);
    }

    @Test
    void 종료일이_미래이면_여행_일지를_생성하지_않는다() {
        TravelRecordCommand command = createCommand(
                TODAY,
                TODAY.plusDays(1)
        );

        assertInvalidTravelDates(command);
    }

    @Test
    void 시작일과_종료일이_오늘이면_여행_일지를_생성한다() {
        Region japan = mock(Region.class);
        TravelRecordCommand command = createCommand(TODAY, TODAY);
        when(regionResolver.resolve("JP", null, null)).thenReturn(japan);
        when(travelRecordRepository.save(any(TravelRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TravelRecord result = travelRecordService.create(member, command).travelRecord();

        assertThat(result.getStartDate()).isEqualTo(TODAY);
        assertThat(result.getEndDate()).isEqualTo(TODAY);
    }

    // 운영의 Clock 빈은 UTC다. 한국 날짜로 오늘(UTC로는 어제)이 끝나는 여행도 받는다. (#502)
    @Test
    void 서버_Clock이_UTC여도_한국_오늘이_끝나는_여행_일지를_생성한다() {
        Clock utcClock = Clock.fixed(TODAY.atTime(0, 30).atZone(SERVICE_ZONE).toInstant(), ZoneOffset.UTC);
        ReflectionTestUtils.setField(travelRecordService, "clock", utcClock);
        when(regionResolver.resolve("JP", null, null)).thenReturn(mock(Region.class));
        when(travelRecordRepository.save(any(TravelRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TravelRecord result = travelRecordService.create(member, createCommand(TODAY, TODAY)).travelRecord();

        assertThat(result.getEndDate()).isEqualTo(TODAY);
    }

    @Test
    void 대한민국_여행에_시도가_없으면_여행_일지를_생성하지_않는다() {
        TravelRecordCommand command = createCommand("KR", null, null);
        when(regionResolver.resolve("KR", null, null))
                .thenReturn(Region.of(null, null, "KR", "대한민국", RegionType.COUNTRY));

        assertInvalidRegion(command, "REGION_REQUIRED");
    }

    @Test
    void 대한민국_여행은_시군구_없이_시도_단위로도_생성한다() {
        Region busan = mock(Region.class);
        TravelRecordCommand command = createCommand("KR", "26", null);
        when(regionResolver.resolve("KR", "26", null)).thenReturn(busan);
        when(travelRecordRepository.save(any(TravelRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TravelRecord result = travelRecordService.create(member, command).travelRecord();

        assertThat(result.getRegion()).isEqualTo(busan);
        verify(travelRecordRepository).save(result);
    }

    @Test
    void 대한민국_시군구_단위_여행_일지를_생성한다() {
        Region jejuCity = mock(Region.class);
        TravelRecordCommand command = createCommand("KR", "49", "50110");
        when(regionResolver.resolve("KR", "49", "50110")).thenReturn(jejuCity);
        when(travelRecordRepository.save(any(TravelRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TravelRecord result = travelRecordService.create(member, command).travelRecord();

        assertThat(result.getRegion()).isEqualTo(jejuCity);
        verify(travelRecordRepository).save(result);
    }

    @Test
    void 지역_계층과_정렬된_Object_Key를_포함한_일지_상세를_조회한다() {
        Region country = Region.of(null, null, "KR", "대한민국", RegionType.COUNTRY);
        Region province = Region.of(country, country, "49", "제주특별자치도", RegionType.PROVINCE);
        Region district = Region.of(province, country, "50110", "제주시", RegionType.DISTRICT);
        TravelRecord travelRecord = TravelRecord.of(
                mock(Member.class),
                district,
                "제주 여행",
                "제주시를 걸었다.",
                LocalDate.of(2026, 8, 11),
                LocalDate.of(2026, 8, 13),
                TODAY
        );
        ReflectionTestUtils.setField(travelRecord, "id", 101L);
        travelRecord.synchronizeMedia(ObjectKeys.from(List.of(
                "mapmory/travel-records/a.jpg",
                "mapmory/travel-records/b.jpg"
        )));
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L))
                .thenReturn(Optional.of(travelRecord));

        TravelRecordDetail result = travelRecordService.findById(member, 101L);

        Region resolvedRegion = result.travelRecord().getRegion();
        assertThat(result.travelRecord().getId()).isEqualTo(101L);
        assertThat(result.travelRecord().getContent()).isEqualTo("제주시를 걸었다.");
        assertThat(resolvedRegion.getRoot().getRegionCode()).isEqualTo("KR");
        assertThat(resolvedRegion.getParent().getRegionCode()).isEqualTo("49");
        assertThat(resolvedRegion.getRegionCode()).isEqualTo("50110");
        assertThat(result.recordMedia())
                .extracting(RecordMedia::getObjectKey)
                .containsExactly(
                        "mapmory/travel-records/a.jpg",
                        "mapmory/travel-records/b.jpg"
                );
        assertThat(result.mediaViews())
                .extracting(mediaView -> mediaView.viewUrl().url())
                .containsExactly(
                        "https://download.example/mapmory/travel-records/a.jpg",
                        "https://download.example/mapmory/travel-records/b.jpg"
                );
        assertThat(result.mediaViews())
                .extracting(mediaView -> mediaView.viewUrl().expiresIn())
                .containsOnly(300L);
        assertThat(result.mediaViews())
                .extracting(mediaView -> mediaView.recordMedia().getSortOrder())
                .containsExactly(0, 1);
        assertThat(result.mediaViews())
                .allSatisfy(mediaView -> assertThat(mediaView.thumbnailUrl()).isEqualTo(mediaView.viewUrl()));
        verify(recordMediaUrlService).createViewUrl("mapmory/travel-records/a.jpg");
        verify(recordMediaUrlService).createViewUrl("mapmory/travel-records/b.jpg");
    }

    @Test
    void 썸네일이_있는_사진만_썸네일_키로_따로_서명한다() {
        TravelRecord travelRecord = TravelRecord.of(
                mock(Member.class),
                Region.of(null, null, "JP", "일본", RegionType.COUNTRY),
                "도쿄 여행",
                null,
                LocalDate.of(2026, 8, 11),
                null,
                TODAY
        );
        ReflectionTestUtils.setField(travelRecord, "id", 102L);
        travelRecord.synchronizeMedia(ObjectKeys.from(List.of(
                "mapmory/travel-records/a.jpg",
                "mapmory/travel-records/b.jpg"
        )));
        ReflectionTestUtils.setField(travelRecord.getMedia().getFirst(), "thumbKey", "derived/thumb/a.webp");
        when(travelRecordRepository.findByIdAndMemberId(102L, 10L))
                .thenReturn(Optional.of(travelRecord));

        TravelRecordDetail result = travelRecordService.findById(member, 102L);

        assertThat(result.mediaViews())
                .extracting(mediaView -> mediaView.thumbnailUrl().url())
                .containsExactly(
                        "https://download.example/derived/thumb/a.webp",
                        "https://download.example/mapmory/travel-records/b.jpg"
                );
        assertThat(result.mediaViews())
                .extracting(mediaView -> mediaView.viewUrl().url())
                .containsExactly(
                        "https://download.example/mapmory/travel-records/a.jpg",
                        "https://download.example/mapmory/travel-records/b.jpg"
                );
        verify(recordMediaUrlService).createViewUrl("mapmory/travel-records/a.jpg");
        verify(recordMediaUrlService).createViewUrl("derived/thumb/a.webp");
        verify(recordMediaUrlService).createViewUrl("mapmory/travel-records/b.jpg");
    }

    private Tag tag(Long id) {
        Tag tag = Tag.of(member, "태그" + id);
        ReflectionTestUtils.setField(tag, "id", id);
        return tag;
    }

    private TravelRecordCommand createCommand(LocalDate startDate, LocalDate endDate) {
        return new TravelRecordCommand(
                "JP",
                null,
                null,
                "일본 여행",
                "",
                startDate,
                endDate,
                PHOTOS,
                List.of(), null
        );
    }

    private TravelRecordCommand createCommand(
            String countryCode,
            String provinceCode,
            String districtCode
    ) {
        return new TravelRecordCommand(
                countryCode,
                provinceCode,
                districtCode,
                "여행",
                "",
                TODAY,
                null,
                PHOTOS,
                List.of(), null
        );
    }

    private void assertInvalidTravelDates(TravelRecordCommand command) {
        assertThatThrownBy(() -> travelRecordService.create(member, command))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode().code())
                                .isEqualTo("INVALID_TRAVEL_DATE_RANGE"));
        verify(travelRecordRepository, never()).save(any(TravelRecord.class));
    }

    private void assertInvalidRegion(TravelRecordCommand command, String errorCode) {
        assertThatThrownBy(() -> travelRecordService.create(member, command))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode().code()).isEqualTo(errorCode));
        verify(travelRecordRepository, never()).save(any(TravelRecord.class));
    }

    @Test
    void 미디어가_없는_일지는_빈_Object_Key_목록을_반환한다() {
        Region japan = Region.of(null, null, "JP", "일본", RegionType.COUNTRY);
        TravelRecord travelRecord = TravelRecord.of(
                mock(Member.class),
                japan,
                "일본 여행",
                "도쿄 여행",
                LocalDate.of(2026, 8, 11),
                null,
                TODAY
        );
        ReflectionTestUtils.setField(travelRecord, "id", 102L);
        when(travelRecordRepository.findByIdAndMemberId(102L, 10L))
                .thenReturn(Optional.of(travelRecord));

        TravelRecordDetail result = travelRecordService.findById(member, 102L);

        assertThat(result.travelRecord().getRegion().getRegionCode()).isEqualTo("JP");
        assertThat(result.travelRecord().getRegion().getParent()).isNull();
        assertThat(result.recordMedia()).isEmpty();
        assertThat(result.mediaViews()).isEmpty();
        verify(recordMediaUrlService, never()).createViewUrl(anyString());
    }

    @Test
    void 없거나_다른_회원의_일지_상세_조회를_거부한다() {
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L))
                .thenReturn(Optional.empty());

        assertError(() -> travelRecordService.findById(member, 101L), "TRAVEL_RECORD_NOT_FOUND");
    }

    @Test
    void 여행_일지를_수정하고_미디어를_동기화한다() {
        Region country = Region.of(null, null, "KR", "대한민국", RegionType.COUNTRY);
        Region province = Region.of(country, country, "49", "제주특별자치도", RegionType.PROVINCE);
        Region district = Region.of(province, country, "50110", "제주시", RegionType.DISTRICT);
        TravelRecord travelRecord = TravelRecord.of(
                mock(Member.class),
                province,
                "기존 제목",
                "기존 본문",
                LocalDate.of(2026, 8, 1),
                null,
                TODAY
        );
        ReflectionTestUtils.setField(travelRecord, "id", 101L);
        travelRecord.synchronizeMedia(ObjectKeys.from(List.of("travel-records/10/a.jpg", "travel-records/10/b.jpg")));
        RecordMedia mediaB = travelRecord.getMedia().getLast();
        TravelRecordCommand command = new TravelRecordCommand(
                "KR",
                "49",
                "50110",
                "수정된 제목",
                "수정된 본문",
                LocalDate.of(2026, 8, 11),
                LocalDate.of(2026, 8, 13),
                List.of("travel-records/10/b.jpg", "travel-records/10/c.jpg"),
                List.of(), null
            );
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L))
                .thenReturn(Optional.of(travelRecord));
        when(regionResolver.resolve("KR", "49", "50110")).thenReturn(district);
        when(travelRecordRepository.existsMediaByObjectKeyIn(List.of("travel-records/10/c.jpg")))
                .thenReturn(false);

        TravelRecordDetail result = travelRecordService.update(member, 101L, command);

        assertThat(result.travelRecord().getTitle()).isEqualTo("수정된 제목");
        assertThat(result.travelRecord().getContent()).isEqualTo("수정된 본문");
        assertThat(result.travelRecord().getRegion().getRegionCode()).isEqualTo("50110");
        assertThat(result.recordMedia())
                .extracting(RecordMedia::getObjectKey)
                .containsExactly(
                        "travel-records/10/b.jpg",
                        "travel-records/10/c.jpg"
                );
        assertThat(mediaB.getSortOrder()).isZero();
        assertThat(travelRecord.getMedia())
                .extracting(RecordMedia::getObjectKey)
                .doesNotContain("travel-records/10/a.jpg");
        verify(operationTimer).record(eq(MonitoredOperation.MEDIA_SYNC), any());
    }

    // 뺄 태그가 그 순간 지워지면 수정이 잠금 충돌로 실패할 수 있다(#753). 실패한 시도는 롤백되므로 한 번 다시 한다.
    @Test
    void 기록_수정이_잠금_충돌로_실패하면_한_번_다시_해서_수정한다() {
        TravelRecord travelRecord = japanRecord();
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L)).thenReturn(Optional.of(travelRecord));
        when(travelRecordRepository.lockByIdAndMemberId(101L, 10L))
                .thenThrow(new CannotAcquireLockException("Deadlock found when trying to get lock"))
                .thenReturn(Optional.of(101L));

        TravelRecordDetail result = travelRecordService.update(member, 101L, japanCommand("수정된 제목"));

        assertThat(result.travelRecord().getTitle()).isEqualTo("수정된 제목");
        verify(travelRecordRepository, times(2)).lockByIdAndMemberId(101L, 10L);
    }

    @Test
    void 이미_지워진_행을_지우려다_실패해도_한_번_다시_한다() {
        TravelRecord travelRecord = japanRecord();
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L)).thenReturn(Optional.of(travelRecord));
        when(travelRecordRepository.lockByIdAndMemberId(101L, 10L))
                .thenThrow(new ObjectOptimisticLockingFailureException("delete from travel_record_tag where id=?", null))
                .thenReturn(Optional.of(101L));

        travelRecordService.update(member, 101L, japanCommand("수정된 제목"));

        verify(travelRecordRepository, times(2)).lockByIdAndMemberId(101L, 10L);
    }

    // 다시 해도 실패하면 받아들인 경합(#753)으로 감싸, 처리기가 순서 위반 데드락(ERROR)과 구분해 WARN으로 남기게 한다.
    @Test
    void 다시_해도_잠금_충돌이면_받아들인_충돌로_감싸_던진다() {
        TravelRecord travelRecord = japanRecord();
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L)).thenReturn(Optional.of(travelRecord));
        when(travelRecordRepository.lockByIdAndMemberId(101L, 10L))
                .thenThrow(new CannotAcquireLockException("Deadlock found when trying to get lock"));

        assertThatThrownBy(() -> travelRecordService.update(member, 101L, japanCommand("수정된 제목")))
                .isInstanceOf(AcceptedLockConflictException.class)
                .hasCauseInstanceOf(CannotAcquireLockException.class)
                .extracting(exception -> ((AcceptedLockConflictException) exception).getDecision())
                .isEqualTo("#753");
        verify(travelRecordRepository, times(2)).lockByIdAndMemberId(101L, 10L);
    }

    @Test
    void 잠금_대기_시간_초과는_다시_하지_않는다() {
        TravelRecord travelRecord = japanRecord();
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L)).thenReturn(Optional.of(travelRecord));
        when(travelRecordRepository.lockByIdAndMemberId(101L, 10L))
                .thenThrow(new CannotAcquireLockException("could not execute statement",
                        new LockTimeoutException("could not execute statement",
                                new SQLException("Lock wait timeout exceeded; try restarting transaction", "HY000", 1205))));

        assertThatThrownBy(() -> travelRecordService.update(member, 101L, japanCommand("수정된 제목")))
                .isInstanceOf(CannotAcquireLockException.class);
        verify(travelRecordRepository, times(1)).lockByIdAndMemberId(101L, 10L);
    }

    @Test
    void 업무_오류는_다시_하지_않는다() {
        TravelRecord travelRecord = japanRecord();
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L)).thenReturn(Optional.of(travelRecord));
        when(travelRecordRepository.lockByIdAndMemberId(101L, 10L)).thenReturn(Optional.empty());

        assertError(() -> travelRecordService.update(member, 101L, japanCommand("수정된 제목")), "TRAVEL_RECORD_NOT_FOUND");
        verify(travelRecordRepository, times(1)).lockByIdAndMemberId(101L, 10L);
    }

    private TravelRecord japanRecord() {
        Region japan = Region.of(null, null, "JP", "일본", RegionType.COUNTRY);
        // 잠금에서 실패하는 테스트는 지역을 풀기 전에 끝나므로 쓰이지 않을 수 있다.
        lenient().when(regionResolver.resolve("JP", null, null)).thenReturn(japan);
        TravelRecord travelRecord = TravelRecord.of(mock(Member.class), japan, "기존 제목", "기존 본문",
                LocalDate.of(2026, 8, 1), null, TODAY);
        ReflectionTestUtils.setField(travelRecord, "id", 101L);
        travelRecord.synchronizeMedia(ObjectKeys.from(PHOTOS));
        return travelRecord;
    }

    private TravelRecordCommand japanCommand(String title) {
        return new TravelRecordCommand("JP", null, null, title, "본문", LocalDate.of(2026, 8, 11), null,
                PHOTOS, List.of(), null);
    }

    @Test
    void 수정_요청의_중복_Object_Key를_거부한다() {
        TravelRecordCommand command = new TravelRecordCommand(
                "JP",
                null,
                null,
                "일본 여행",
                "본문",
                LocalDate.of(2026, 8, 11),
                null,
                List.of("travel-records/10/a.jpg", "travel-records/10/a.jpg"),
                List.of(), null
            );

        assertError(() -> travelRecordService.update(member, 101L, command), "INVALID_OBJECT_KEY");
        verify(regionResolver, never()).resolve("JP", null, null);
    }

    @Test
    void 다른_일지에서_사용_중인_Object_Key를_거부한다() {
        Region japan = Region.of(null, null, "JP", "일본", RegionType.COUNTRY);
        TravelRecord travelRecord = TravelRecord.of(
                mock(Member.class),
                japan,
                "일본 여행",
                "본문",
                LocalDate.of(2026, 8, 11),
                null,
                TODAY
        );
        TravelRecordCommand command = new TravelRecordCommand(
                "JP",
                null,
                null,
                "수정된 일본 여행",
                "수정된 본문",
                LocalDate.of(2026, 8, 12),
                null,
                List.of("travel-records/20/used.jpg"),
                List.of(), null
            );
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L))
                .thenReturn(Optional.of(travelRecord));
        when(travelRecordRepository.existsMediaByObjectKeyIn(List.of("travel-records/20/used.jpg")))
                .thenReturn(true);

        assertError(() -> travelRecordService.update(member, 101L, command), "INVALID_OBJECT_KEY");
        assertThat(travelRecord.getTitle()).isEqualTo("일본 여행");
        assertThat(travelRecord.getMedia()).isEmpty();
    }

    @Test
    void 사진을_모두_빼는_수정은_사진을_지우지_않고_거절한다() {
        TravelRecord travelRecord = TravelRecord.of(
                mock(Member.class),
                Region.of(null, null, "JP", "일본", RegionType.COUNTRY),
                "기존 제목",
                "기존 본문",
                LocalDate.of(2026, 8, 11),
                null,
                TODAY
        );
        travelRecord.synchronizeMedia(ObjectKeys.from(List.of("travel-records/10/a.jpg")));
        TravelRecordCommand command = new TravelRecordCommand(
                "JP", null, null, "수정된 제목", "수정된 본문", LocalDate.of(2026, 8, 12), null, null, List.of(), null
        );

        assertError(() -> travelRecordService.update(member, 101L, command), "PHOTO_REQUIRED");
        assertThat(travelRecord.getMedia()).extracting(RecordMedia::getObjectKey)
                .containsExactly("travel-records/10/a.jpg");
        assertThat(travelRecord.getTitle()).isEqualTo("기존 제목");
        verify(uploadedObjectVerifier, never()).verifyAllUploaded(anyLong(), anyList());
        verifyNoInteractions(travelRecordRepository);
    }

    @Test
    void 사진이_없으면_사진_확인_전에_거절한다() {
        TravelRecordCommand command = new TravelRecordCommand(
                "JP", null, null, "일본 여행", "", LocalDate.of(2026, 8, 11), null, List.of(), List.of(), null
        );

        assertError(() -> travelRecordService.create(member, command), "PHOTO_REQUIRED");
        verify(uploadedObjectVerifier, never()).verifyAllUploaded(anyLong(), anyList());
        verifyNoInteractions(travelRecordRepository);
    }

    @Test
    void 없거나_다른_회원의_일지_수정을_거부한다() {
        TravelRecordCommand command = new TravelRecordCommand(
                "JP",
                null,
                null,
                "일본 여행",
                "본문",
                LocalDate.of(2026, 8, 11),
                null,
                PHOTOS,
                List.of(), null
            );
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L))
                .thenReturn(Optional.empty());

        assertError(() -> travelRecordService.update(member, 101L, command), "TRAVEL_RECORD_NOT_FOUND");
        verify(regionResolver, never()).resolve("JP", null, null);
    }

    @Test
    void 지역_필터_없이_일지_목록을_조회한다() {
        TravelRecord travelRecord = listedRecord(101L);
        Page<TravelRecord> expected = new PageImpl<>(List.of(travelRecord), PageRequest.of(0, 20), 1);
        when(travelRecordRepository.findByMemberIdAndOptionalTagId(eq(10L), eq(null), any(Pageable.class)))
                .thenReturn(expected);
        TravelRecordListMediaSummary thumbnailMedia = mediaSummary(101L, "mapmory/travel-records/a.jpg", 1L);
        when(travelRecordRepository.findListMediaSummaries(List.of(101L)))
                .thenReturn(List.of(thumbnailMedia));

        TravelRecordSummaries result = travelRecordService.findAll(member, null, null, null, null, 0, 20);

        assertThat(result.listPage().totalElements()).isEqualTo(1);
        assertThat(result.thumbnailUrlOf(entryOf(result, travelRecord)).url())
                .isEqualTo("https://download.example/mapmory/travel-records/a.jpg");
        assertThat(result.thumbnailUrlOf(entryOf(result, travelRecord)).expiresIn()).isEqualTo(300L);
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(travelRecordRepository).findByMemberIdAndOptionalTagId(eq(10L), eq(null), captor.capture());
        assertThat(captor.getValue().getPageSize()).isEqualTo(20);
        verify(recordMediaUrlService).createViewUrl("mapmory/travel-records/a.jpg");
    }

    @Test
    void 일지마다_정렬이_가장_앞선_미디어만_썸네일로_쓴다() {
        TravelRecord travelRecord = listedRecord(101L);
        Page<TravelRecord> expected = new PageImpl<>(List.of(travelRecord), PageRequest.of(0, 20), 1);
        when(travelRecordRepository.findByMemberIdAndOptionalTagId(eq(10L), eq(null), any(Pageable.class)))
                .thenReturn(expected);
        TravelRecordListMediaSummary firstMedia = mediaSummary(101L, "mapmory/first.jpg", 2L);
        when(travelRecordRepository.findListMediaSummaries(List.of(101L)))
                .thenReturn(List.of(firstMedia));

        TravelRecordSummaries result = travelRecordService.findAll(member, null, null, null, null, 0, 20);

        assertThat(result.thumbnailUrlOf(entryOf(result, travelRecord)).url())
                .isEqualTo("https://download.example/mapmory/first.jpg");
        assertThat(entryOf(result, travelRecord).photoCount()).isEqualTo(2);
        verify(recordMediaUrlService).createViewUrl("mapmory/first.jpg");
        verify(recordMediaUrlService, never()).createViewUrl("mapmory/later.jpg");
    }

    @Test
    void 일지마다_사진_개수를_따로_센다() {
        TravelRecord jeju = listedRecord(101L);
        TravelRecord busan = listedRecord(102L);
        Page<TravelRecord> expected = new PageImpl<>(List.of(jeju, busan), PageRequest.of(0, 20), 2);
        when(travelRecordRepository.findByMemberIdAndOptionalTagId(eq(10L), eq(null), any(Pageable.class)))
                .thenReturn(expected);
        List<TravelRecordListMediaSummary> media = List.of(
                mediaSummary(101L, "mapmory/jeju-1.jpg", 3L),
                mediaSummary(102L, "mapmory/busan-1.jpg", 1L)
        );
        when(travelRecordRepository.findListMediaSummaries(List.of(101L, 102L))).thenReturn(media);

        TravelRecordSummaries result = travelRecordService.findAll(member, null, null, null, null, 0, 20);

        assertThat(entryOf(result, jeju).photoCount()).isEqualTo(3);
        assertThat(entryOf(result, busan).photoCount()).isEqualTo(1);
        verify(travelRecordRepository).findListMediaSummaries(List.of(101L, 102L));
        verify(travelRecordRepository, never()).findMediaByTravelRecordIdIn(anyList());
    }

    @Test
    void 미디어가_없는_일지_목록은_썸네일_정보가_null이고_사진_개수가_0이다() {
        TravelRecord travelRecord = listedRecord(101L);
        Page<TravelRecord> expected = new PageImpl<>(List.of(travelRecord), PageRequest.of(0, 20), 1);
        when(travelRecordRepository.findByMemberIdAndOptionalTagId(eq(10L), eq(null), any(Pageable.class)))
                .thenReturn(expected);
        when(travelRecordRepository.findListMediaSummaries(List.of(101L))).thenReturn(List.of());

        TravelRecordSummaries result = travelRecordService.findAll(member, null, null, null, null, 0, 20);

        assertThat(result.thumbnailUrlOf(entryOf(result, travelRecord))).isNull();
        assertThat(entryOf(result, travelRecord).photoCount()).isZero();
        verify(recordMediaUrlService, never()).createViewUrl(anyString());
    }

    @Test
    void 지역을_고르면_그_지역_안의_일지_목록을_조회한다() {
        Region jeju = mock(Region.class);
        Page<TravelRecord> expected = Page.empty();
        when(regionResolver.resolveIfPresent("KR", "49", null)).thenReturn(Optional.of(jeju));
        when(travelRecordRepository.findByMemberIdInRegion(eq(10L), eq(jeju), eq(null), any(Pageable.class)))
                .thenReturn(expected);

        assertThat(travelRecordService.findAll(member, "KR", "49", null, null, 0, 20).listPage().entries()).isEmpty();
        verify(travelRecordRepository, never()).findListMediaSummaries(anyList());
    }

    @Test
    void 소유한_태그로_일지_목록을_필터링한다() {
        Page<TravelRecord> expected = Page.empty();
        when(travelRecordRepository.findByMemberIdAndOptionalTagId(eq(10L), eq(7L), any(Pageable.class)))
                .thenReturn(expected);

        TravelRecordSummaries result = travelRecordService.findAll(member, null, null, null, 7L, 0, 20
        );

        assertThat(result.listPage().entries()).isEmpty();
        verify(tagService).getOwnedTag(member, 7L);
        verify(travelRecordRepository).findByMemberIdAndOptionalTagId(eq(10L), eq(7L), any(Pageable.class));
    }

    @Test
    void 같은_조건의_일지_목록은_다시_DB에_가지_않고_썸네일_URL만_새로_서명한다() {
        TravelRecord travelRecord = listedRecord(101L);
        when(travelRecordRepository.findByMemberIdAndOptionalTagId(eq(10L), eq(null), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(travelRecord), PageRequest.of(0, 20), 1));
        TravelRecordListMediaSummary thumbnailMedia = mediaSummary(101L, "mapmory/a.jpg", 1L);
        when(travelRecordRepository.findListMediaSummaries(List.of(101L)))
                .thenReturn(List.of(thumbnailMedia));

        travelRecordService.findAll(member, null, null, null, null, 0, 20);
        TravelRecordSummaries second = travelRecordService.findAll(member, null, null, null, null, 0, 20);

        assertThat(second.thumbnailUrlOf(entryOf(second, travelRecord)).url())
                .isEqualTo("https://download.example/mapmory/a.jpg");
        verify(travelRecordRepository, times(1))
                .findByMemberIdAndOptionalTagId(eq(10L), eq(null), any(Pageable.class));
        verify(travelRecordRepository, times(1)).findListMediaSummaries(List.of(101L));
        verify(recordMediaUrlService, times(2)).createViewUrl("mapmory/a.jpg");
    }

    @Test
    void 회원_캐시를_비우면_일지_목록을_다시_조회한다() {
        TravelRecord travelRecord = listedRecord(101L);
        when(travelRecordRepository.findByMemberIdAndOptionalTagId(eq(10L), eq(null), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(travelRecord), PageRequest.of(0, 20), 1));

        travelRecordService.findAll(member, null, null, null, null, 0, 20);
        travelRecordListCache.evictMember(10L);
        travelRecordService.findAll(member, null, null, null, null, 0, 20);

        verify(travelRecordRepository, times(2))
                .findByMemberIdAndOptionalTagId(eq(10L), eq(null), any(Pageable.class));
    }

    @Test
    void 잘못된_페이지네이션을_거부한다() {
        assertError(() -> travelRecordService.findAll(member, null, null, null, null, -1, 20), "VALIDATION_ERROR");
        assertError(() -> travelRecordService.findAll(member, null, null, null, null, 0, 0), "VALIDATION_ERROR");
        assertError(() -> travelRecordService.findAll(member, null, null, null, null, 0, 101), "VALIDATION_ERROR");
    }

    @Test
    void 소유한_여행_일지를_삭제한다() {
        TravelRecord travelRecord = mock(TravelRecord.class);
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L))
                .thenReturn(Optional.of(travelRecord));

        travelRecordService.delete(member, 101L);

        verify(travelRecordRepository).delete(travelRecord);
        verify(eventPublisher).publishEvent(new TravelRecordChangedEvent(10L));
    }

    @Test
    void 없거나_다른_회원의_여행_일지_삭제를_거부한다() {
        when(travelRecordRepository.findByIdAndMemberId(101L, 10L))
                .thenReturn(Optional.empty());

        assertError(() -> travelRecordService.delete(member, 101L), "TRAVEL_RECORD_NOT_FOUND");
        verify(travelRecordRepository, never()).delete(any(TravelRecord.class));
        verifyNoInteractions(eventPublisher);
    }

    private TravelRecord listedRecord(Long id) {
        TravelRecord travelRecord = mock(TravelRecord.class);
        Region region = mock(Region.class);
        lenient().when(travelRecord.getId()).thenReturn(id);
        lenient().when(travelRecord.getRegion()).thenReturn(region);
        lenient().when(region.getName()).thenReturn("제주시");
        return travelRecord;
    }

    private TravelRecordListPage.Entry entryOf(TravelRecordSummaries summaries, TravelRecord travelRecord) {
        return summaries.listPage().entries().stream()
                .filter(entry -> entry.id().equals(travelRecord.getId()))
                .findFirst()
                .orElseThrow();
    }

    private TravelRecordListMediaSummary mediaSummary(Long travelRecordId, String thumbnailObjectKey, Long photoCount) {
        TravelRecordListMediaSummary summary = mock(TravelRecordListMediaSummary.class);
        when(summary.getTravelRecordId()).thenReturn(travelRecordId);
        when(summary.getPhotoCount()).thenReturn(photoCount);
        when(summary.thumbnailObjectKey()).thenReturn(thumbnailObjectKey);
        return summary;
    }

    private void assertError(Runnable action, String errorCode) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode().code())
                .isEqualTo(errorCode);
    }
}
