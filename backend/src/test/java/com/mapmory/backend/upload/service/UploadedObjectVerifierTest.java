package com.mapmory.backend.upload.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.common.monitoring.OperationTimer;
import com.mapmory.backend.upload.UploadErrorCode;
import com.mapmory.backend.upload.service.port.UploadedObjectChecker;
import com.mapmory.backend.upload.storage.S3ObjectKeyGenerator;
import com.mapmory.backend.upload.storage.S3StorageProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;

class UploadedObjectVerifierTest {

    private static final Long MEMBER_ID = 10L;
    private static final String A = "mapmory/travel-records/10/a.jpg";
    private static final String B = "mapmory/travel-records/10/b.jpg";
    private static final String C = "mapmory/travel-records/10/c.jpg";

    private static UploadedObjectVerifier verifier(UploadedObjectChecker checker, int concurrency, int maxInFlight,
                                                   Duration timeout) {
        return new UploadedObjectVerifier(
                new S3ObjectKeyGenerator(new S3StorageProperties(
                        "mapmory-test", "ap-northeast-2", "mapmory", Duration.ofMinutes(5), null)),
                checker,
                new OperationTimer(new SimpleMeterRegistry()),
                new UploadVerifyProperties(concurrency, maxInFlight, timeout)
        );
    }

    private static List<String> keys(int count) {
        return IntStream.range(0, count).mapToObj(i -> "mapmory/travel-records/10/p" + i + ".jpg").toList();
    }

    /**
     * concurrency 1은 예전 동작(한 장씩 차례로, 첫 실패에서 멈춤)과 같다. 문제가 생기면 이 값으로 되돌린다.
     */
    @Nested
    class 차례로_확인할_때 {

        private final UploadedObjectChecker uploadedObjectChecker = mock(UploadedObjectChecker.class);
        private final UploadedObjectVerifier verifier = verifier(uploadedObjectChecker, 1, 32, Duration.ofSeconds(10));

        @Test
        void 모든_객체가_있으면_순서대로_확인한다() {
            when(uploadedObjectChecker.exists(A)).thenReturn(true);
            when(uploadedObjectChecker.exists(B)).thenReturn(true);

            verifier.verifyAllUploaded(MEMBER_ID, List.of(A, B));

            InOrder order = inOrder(uploadedObjectChecker);
            order.verify(uploadedObjectChecker).exists(A);
            order.verify(uploadedObjectChecker).exists(B);
        }

        @Test
        void 하나라도_없으면_나머지를_확인하지_않고_거절한다() {
            String missing = "mapmory/travel-records/10/missing.jpg";
            when(uploadedObjectChecker.exists(A)).thenReturn(true);
            when(uploadedObjectChecker.exists(missing)).thenReturn(false);

            assertThatThrownBy(() -> verifier.verifyAllUploaded(MEMBER_ID, List.of(A, missing, C)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(exception -> ((BusinessException) exception).getErrorCode())
                    .isEqualTo(UploadErrorCode.MEDIA_NOT_UPLOADED);
            verify(uploadedObjectChecker, never()).exists(C);
        }
    }

    @Nested
    class 동시에_확인할_때 {

        @Test
        void 모든_객체가_있으면_각_키를_한_번씩_확인한다() {
            Set<String> checked = ConcurrentHashMap.newKeySet();
            UploadedObjectVerifier verifier = verifier(key -> checked.add(key), 8, 32, Duration.ofSeconds(10));
            List<String> keys = keys(30);

            verifier.verifyAllUploaded(MEMBER_ID, keys);

            assertThat(checked).containsExactlyInAnyOrderElementsOf(keys);
        }

        @Test
        void 하나라도_없으면_업로드되지_않은_사진으로_거절한다() {
            List<String> keys = keys(20);
            String missing = keys.get(13);
            UploadedObjectVerifier verifier = verifier(key -> !key.equals(missing), 8, 32, Duration.ofSeconds(10));

            assertThatThrownBy(() -> verifier.verifyAllUploaded(MEMBER_ID, keys))
                    .isInstanceOf(BusinessException.class)
                    .extracting(exception -> ((BusinessException) exception).getErrorCode())
                    .isEqualTo(UploadErrorCode.MEDIA_NOT_UPLOADED);
        }

        @Test
        void 저장소_오류는_그대로_전달한다() {
            List<String> keys = keys(10);
            UploadedObjectVerifier verifier = verifier(key -> {
                if (key.equals(keys.get(4))) {
                    throw new BusinessException(UploadErrorCode.STORAGE_UNAVAILABLE);
                }
                return true;
            }, 4, 32, Duration.ofSeconds(10));

            assertThatThrownBy(() -> verifier.verifyAllUploaded(MEMBER_ID, keys))
                    .isInstanceOf(BusinessException.class)
                    .extracting(exception -> ((BusinessException) exception).getErrorCode())
                    .isEqualTo(UploadErrorCode.STORAGE_UNAVAILABLE);
        }

        @Test
        void 요청_하나가_동시에_확인하는_수는_concurrency를_넘지_않는다() {
            ConcurrencyProbe probe = new ConcurrencyProbe(20);
            UploadedObjectVerifier verifier = verifier(probe::exists, 4, 32, Duration.ofSeconds(10));

            verifier.verifyAllUploaded(MEMBER_ID, keys(24));

            assertThat(probe.max()).isLessThanOrEqualTo(4).isGreaterThan(1);
        }

        @Test
        void 서버_전체_동시_확인_수는_max_in_flight를_넘지_않는다() {
            ConcurrencyProbe probe = new ConcurrencyProbe(20);
            UploadedObjectVerifier verifier = verifier(probe::exists, 8, 3, Duration.ofSeconds(10));

            verifier.verifyAllUploaded(MEMBER_ID, keys(24));

            assertThat(probe.max()).isLessThanOrEqualTo(3);
        }

        @Test
        void 한도_안에_끝나지_않으면_기록을_저장하지_않도록_저장소_오류로_끝낸다() {
            ConcurrencyProbe slow = new ConcurrencyProbe(2_000);
            UploadedObjectVerifier verifier = verifier(slow::exists, 4, 32, Duration.ofMillis(200));

            long started = System.nanoTime();
            assertThatThrownBy(() -> verifier.verifyAllUploaded(MEMBER_ID, keys(8)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(exception -> ((BusinessException) exception).getErrorCode())
                    .isEqualTo(UploadErrorCode.STORAGE_UNAVAILABLE);
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(1));
        }
    }

    @Test
    void 차례로_확인해도_한도를_넘으면_저장소_오류로_끝낸다() {
        ConcurrencyProbe slow = new ConcurrencyProbe(150);
        UploadedObjectVerifier verifier = verifier(slow::exists, 1, 32, Duration.ofMillis(200));

        assertThatThrownBy(() -> verifier.verifyAllUploaded(MEMBER_ID, keys(5)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(UploadErrorCode.STORAGE_UNAVAILABLE);
    }

    @Test
    void 객체가_없으면_저장소를_호출하지_않는다() {
        UploadedObjectChecker uploadedObjectChecker = mock(UploadedObjectChecker.class);

        verifier(uploadedObjectChecker, 8, 32, Duration.ofSeconds(10)).verifyAllUploaded(MEMBER_ID, List.of());

        verify(uploadedObjectChecker, never()).exists(anyString());
    }

    /**
     * 남의 경로 키는 객체가 있는지 저장소에 묻지 않고, 업로드하지 않은 사진으로 거절한다.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "mapmory/travel-records/11/a.jpg",
            "mapmory/travel-records/1/a.jpg",
            "mapmory/travel-records/100/a.jpg",
            "mapmory/share-videos/15/travel-timeline.mp4",
            "mapmory/dev/travel-records/10/a.jpg",
            "travel-records/10/a.jpg",
            "other-team/travel-records/10/a.jpg",
            "mapmory/travel-records/10/",
            "mapmory/travel-records/10/../11/a.jpg",
            "mapmory/travel-records/10/nested/a.jpg"
    })
    void 이_회원에게_발급한_키가_아니면_저장소를_부르지_않고_거절한다(String foreignKey) {
        UploadedObjectChecker uploadedObjectChecker = mock(UploadedObjectChecker.class);
        when(uploadedObjectChecker.exists(anyString())).thenReturn(true);
        UploadedObjectVerifier verifier = verifier(uploadedObjectChecker, 8, 32, Duration.ofSeconds(10));

        assertThatThrownBy(() -> verifier.verifyAllUploaded(MEMBER_ID, List.of(A, foreignKey)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(UploadErrorCode.MEDIA_NOT_UPLOADED);
        verify(uploadedObjectChecker, never()).exists(anyString());
    }

    // 확인 하나가 정해진 시간만큼 걸리는 저장소. 동시에 몇 개가 들어와 있었는지 최댓값을 센다.
    private static final class ConcurrencyProbe {

        private final long delayMillis;
        private final AtomicInteger current = new AtomicInteger();
        private final AtomicInteger max = new AtomicInteger();

        ConcurrencyProbe(long delayMillis) {
            this.delayMillis = delayMillis;
        }

        boolean exists(String key) {
            int now = current.incrementAndGet();
            max.accumulateAndGet(now, Math::max);
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                current.decrementAndGet();
            }
            return true;
        }

        int max() {
            return max.get();
        }
    }
}
