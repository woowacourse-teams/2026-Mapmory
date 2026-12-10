package com.mapmory.backend.travelrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.mapmory.backend.travelrecord.domain.OrphanedMediaRepository;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import com.mapmory.backend.upload.service.port.UploadedObjectLister;
import com.mapmory.backend.upload.service.port.UploadedObjectLister.StoredObject;
import com.mapmory.backend.upload.service.port.UploadedObjectLister.StoredObjectPage;
import com.mapmory.backend.upload.storage.S3ObjectKeyGenerator;
import com.mapmory.backend.upload.storage.S3StorageProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;

class UnattachedUploadReconciliationTest {

    private static final Instant NOW = Instant.parse("2026-12-10T19:00:00Z");
    private static final Duration GRACE = Duration.ofDays(7);
    private static final Instant OLD = NOW.minus(GRACE).minusSeconds(1);

    private final UploadedObjectLister lister = mock(UploadedObjectLister.class);
    private final TravelRecordRepository travelRecordRepository = mock(TravelRecordRepository.class);
    private final OrphanedMediaRepository orphanedMediaRepository = mock(OrphanedMediaRepository.class);
    private final List<String> enqueued = new ArrayList<>();

    @BeforeEach
    void setUp() {
        given(travelRecordRepository.findObjectKeysIn(anyCollection())).willReturn(List.of());
        given(orphanedMediaRepository.findObjectKeysIn(anyCollection())).willReturn(List.of());
        given(orphanedMediaRepository.enqueueIfUnattached(anyString())).willAnswer(invocation -> {
            enqueued.add(invocation.getArgument(0));
            return 1;
        });
    }

    @Test
    void 유예_기간이_막_지난_키만_큐에_넣는다() {
        String expired = upload("expired.jpg");
        String exactlyGrace = upload("exactly-grace.jpg");
        String recent = upload("recent.jpg");
        givenPages(page(null,
                object(expired, NOW.minus(GRACE).minusSeconds(1)),
                object(exactlyGrace, NOW.minus(GRACE)),
                object(recent, NOW.minus(Duration.ofDays(1)))));

        UnattachedUploadReconciliation.Result result = reconciliation(false, 1000).run();

        assertThat(enqueued).containsExactly(expired);
        assertThat(result.candidates()).isEqualTo(1);
    }

    @Test
    void 썸네일과_접두사_밖과_낯선_형식의_키는_건드리지_않는다() {
        String upload = upload("a.jpg");
        givenPages(page(null,
                object(upload, OLD),
                object("mapmory/derived/thumb/10/a.webp", OLD),
                object("other-team/travel-records/10/a.jpg", OLD),
                object("mapmory/travel-records/10/nested/a.jpg", OLD),
                object("mapmory/travel-records/legacy.jpg", OLD)));

        UnattachedUploadReconciliation.Result result = reconciliation(false, 1000).run();

        assertThat(enqueued).containsExactly(upload);
        assertThat(result.unrecognized()).isEqualTo(4);
    }

    @Test
    void 기록에_붙은_키와_이미_큐에_있는_키는_넣지_않는다() {
        String attached = upload("attached.jpg");
        String queued = upload("queued.jpg");
        String unattached = upload("unattached.jpg");
        givenPages(page(null, object(attached, OLD), object(queued, OLD), object(unattached, OLD)));
        given(travelRecordRepository.findObjectKeysIn(anyCollection())).willReturn(List.of(attached));
        given(orphanedMediaRepository.findObjectKeysIn(anyCollection())).willReturn(List.of(queued));

        UnattachedUploadReconciliation.Result result = reconciliation(false, 1000).run();

        assertThat(enqueued).containsExactly(unattached);
        assertThat(result.candidates()).isEqualTo(1);
    }

    @Test
    void dry_run이면_후보를_세기만_하고_큐에_넣지_않는다() {
        String first = upload("a.jpg");
        String second = upload("b.jpg");
        givenPages(page(null, object(first, OLD), object(second, OLD)));

        UnattachedUploadReconciliation.Result result = reconciliation(true, 1000).run();

        verify(orphanedMediaRepository, never()).enqueueIfUnattached(anyString());
        assertThat(result.dryRun()).isTrue();
        assertThat(result.candidates()).isEqualTo(2);
        assertThat(result.enqueued()).isZero();
        assertThat(result.sampleKeys()).containsExactly(first, second);
    }

    @Test
    void 모든_쪽을_끝까지_읽는다() {
        String first = upload("a.jpg");
        String second = upload("b.jpg");
        given(lister.list(null)).willReturn(page("next", object(first, OLD)));
        given(lister.list("next")).willReturn(page(null, object(second, OLD)));

        UnattachedUploadReconciliation.Result result = reconciliation(false, 1000).run();

        assertThat(enqueued).containsExactly(first, second);
        assertThat(result.scanned()).isEqualTo(2);
    }

    @Test
    void 한_번에_넣는_키_수에_상한이_있고_다음_쪽은_읽지_않는다() {
        List<StoredObject> objects = IntStream.range(0, 5).mapToObj(index -> object(upload(index + ".jpg"), OLD)).toList();
        given(lister.list(null)).willReturn(new StoredObjectPage(objects, "next"));

        UnattachedUploadReconciliation.Result result = reconciliation(false, 3).run();

        assertThat(enqueued).hasSize(3);
        assertThat(result.enqueued()).isEqualTo(3);
        verify(lister, never()).list("next");
    }

    @Test
    void 나열_뒤_기록에_붙어_큐에_들어가지_않은_키는_넣은_수에서_뺀다() {
        String attachedMeanwhile = upload("a.jpg");
        givenPages(page(null, object(attachedMeanwhile, OLD)));
        willReturn(0).given(orphanedMediaRepository).enqueueIfUnattached(attachedMeanwhile);

        UnattachedUploadReconciliation.Result result = reconciliation(false, 1000).run();

        assertThat(result.candidates()).isEqualTo(1);
        assertThat(result.enqueued()).isZero();
    }

    // 기록 저장이 같은 키를 붙이는 중이면 잠금을 기다리다 실패할 수 있다. 그 키는 내일 다시 보고 나머지는 계속 넣는다.
    @Test
    void 잠금_대기로_실패한_키는_건너뛰고_나머지를_넣는다() {
        String locked = upload("locked.jpg");
        String other = upload("other.jpg");
        givenPages(page(null, object(locked, OLD), object(other, OLD)));
        willThrow(new CannotAcquireLockException("Lock wait timeout exceeded"))
                .given(orphanedMediaRepository).enqueueIfUnattached(locked);

        UnattachedUploadReconciliation.Result result = reconciliation(false, 1000).run();

        assertThat(enqueued).containsExactly(other);
        assertThat(result.lockSkipped()).isEqualTo(1);
    }

    @Test
    void 오래된_키가_없는_쪽은_DB를_보지_않는다() {
        givenPages(page(null, object(upload("recent.jpg"), NOW)));

        reconciliation(false, 1000).run();

        verify(travelRecordRepository, never()).findObjectKeysIn(anyCollection());
        verify(orphanedMediaRepository, never()).findObjectKeysIn(anyCollection());
    }

    @Test
    void 쪽마다_DB를_한_번씩_본다() {
        given(lister.list(null)).willReturn(page("next", object(upload("a.jpg"), OLD)));
        given(lister.list("next")).willReturn(page(null, object(upload("b.jpg"), OLD)));

        reconciliation(false, 1000).run();

        verify(travelRecordRepository, times(2)).findObjectKeysIn(any(Collection.class));
        verify(orphanedMediaRepository, times(2)).findObjectKeysIn(any(Collection.class));
        verify(lister).list(eq(null));
    }

    private UnattachedUploadReconciliation reconciliation(boolean dryRun, int maxKeysPerRun) {
        return new UnattachedUploadReconciliation(
                lister,
                new S3ObjectKeyGenerator(storageProperties()),
                travelRecordRepository,
                orphanedMediaRepository,
                new UnattachedUploadProperties(true, dryRun, GRACE, maxKeysPerRun),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private void givenPages(StoredObjectPage page) {
        given(lister.list(null)).willReturn(page);
    }

    private static StoredObjectPage page(String next, StoredObject... objects) {
        return new StoredObjectPage(List.of(objects), next);
    }

    private static StoredObject object(String key, Instant lastModified) {
        return new StoredObject(key, lastModified);
    }

    private static String upload(String fileName) {
        return "mapmory/travel-records/10/" + fileName;
    }

    private static S3StorageProperties storageProperties() {
        return new S3StorageProperties("bucket", "ap-northeast-2", "mapmory", Duration.ofMinutes(5),
                new S3StorageProperties.Client(Duration.ofSeconds(1), Duration.ofSeconds(3), 3,
                        Duration.ofSeconds(10), Duration.ofSeconds(30), Duration.ofSeconds(10), Duration.ofSeconds(30)));
    }
}
