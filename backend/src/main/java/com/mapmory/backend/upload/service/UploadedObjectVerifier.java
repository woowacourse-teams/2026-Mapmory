package com.mapmory.backend.upload.service;

import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.common.monitoring.MonitoredOperation;
import com.mapmory.backend.common.monitoring.OperationTimer;
import com.mapmory.backend.upload.UploadErrorCode;
import com.mapmory.backend.upload.api.UploadVerifier;
import com.mapmory.backend.upload.service.port.ObjectKeyGenerator;
import com.mapmory.backend.upload.service.port.UploadedObjectChecker;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 기록에 붙이려는 키가 이 회원이 올린 객체인지 확인한다. (ADR 0018)
 *
 * 먼저 이 회원에게 발급한 경로의 키인지 보고, 그다음 저장소에 실제로 있는지 본다.
 * 남의 경로 키는 저장소를 부르지 않고 "업로드되지 않은 사진"으로 거절한다.
 * 그 객체가 있는지 없는지를 응답으로 드러내지 않기 위해서다.
 *
 * <p>저장소 확인은 한 요청에서 최대 {@code concurrency}장씩 동시에 하고, 서버 전체로는 {@code maxInFlight}개를 넘지 않는다.
 * 한 장씩 차례로 확인하면 사진 수에 비례해 느려져 100장 저장이 2초를 넘었다(2026-12-01 dev, 장당 약 20ms). (#480)
 * 전체 확인은 {@code timeout} 안에 끝내고, 넘으면 기록을 저장하지 않고 {@code STORAGE_UNAVAILABLE}로 끝낸다.
 * 하나라도 없으면 나머지 결과를 기다리지 않고 거절한다.
 */
@Component
public class UploadedObjectVerifier implements UploadVerifier {

    private static final Logger log = LoggerFactory.getLogger(UploadedObjectVerifier.class);

    private final ObjectKeyGenerator objectKeyGenerator;
    private final UploadedObjectChecker uploadedObjectChecker;
    private final OperationTimer operationTimer;
    private final int concurrency;
    private final Duration timeout;
    private final Semaphore inFlight;

    public UploadedObjectVerifier(
            ObjectKeyGenerator objectKeyGenerator,
            UploadedObjectChecker uploadedObjectChecker,
            OperationTimer operationTimer,
            UploadVerifyProperties properties
    ) {
        this.objectKeyGenerator = objectKeyGenerator;
        this.uploadedObjectChecker = uploadedObjectChecker;
        this.operationTimer = operationTimer;
        this.concurrency = properties.concurrency();
        this.timeout = properties.timeout();
        this.inFlight = new Semaphore(properties.maxInFlight(), true);
    }

    @Override
    public void verifyAllUploaded(Long memberId, List<String> objectKeys) {
        if (objectKeys.isEmpty()) {
            return;
        }
        for (String objectKey : objectKeys) {
            if (!objectKeyGenerator.isIssuedTo(memberId, objectKey)) {
                throw new BusinessException(UploadErrorCode.MEDIA_NOT_UPLOADED);
            }
        }

        operationTimer.record(MonitoredOperation.MEDIA_EXISTENCE_CHECK, () -> {
            try {
                checkAll(objectKeys);
            } catch (DeadlineExceeded exception) {
                throw timedOut(objectKeys.size());
            }
            return null;
        });
    }

    private void checkAll(List<String> objectKeys) {
        long deadline = System.nanoTime() + timeout.toNanos();
        if (concurrency == 1 || objectKeys.size() == 1) {
            for (String objectKey : objectKeys) {
                if (!exists(objectKey, deadline)) {
                    throw new BusinessException(UploadErrorCode.MEDIA_NOT_UPLOADED);
                }
            }
            return;
        }
        checkConcurrently(objectKeys, deadline);
    }

    // 사진마다 가상 스레드 하나를 두고, 요청 안 동시 수와 서버 전체 동시 수를 세마포어로 묶는다.
    // close()는 남은 작업이 끝날 때까지 기다리므로 쓰지 않고 shutdownNow()로 기다리는 작업을 깨워 끝낸다.
    // 이미 S3를 부르던 작업은 호출 한도(시도 1초, 전체 3초) 안에 끝나며 슬롯을 돌려준다.
    private void checkConcurrently(List<String> objectKeys, long deadline) {
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        CompletionService<Boolean> results = new ExecutorCompletionService<>(executor);
        Semaphore requestSlots = new Semaphore(concurrency);
        try {
            for (String objectKey : objectKeys) {
                results.submit(() -> {
                    acquire(requestSlots, deadline);
                    try {
                        return exists(objectKey, deadline);
                    } finally {
                        requestSlots.release();
                    }
                });
            }
            for (int done = 0; done < objectKeys.size(); done++) {
                Future<Boolean> result = results.poll(remainingNanos(deadline), TimeUnit.NANOSECONDS);
                if (result == null) {
                    throw new DeadlineExceeded();
                }
                if (!resultOf(result)) {
                    throw new BusinessException(UploadErrorCode.MEDIA_NOT_UPLOADED);
                }
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new DeadlineExceeded();
        } finally {
            executor.shutdownNow();
        }
    }

    private boolean exists(String objectKey, long deadline) {
        acquire(inFlight, deadline);
        try {
            return uploadedObjectChecker.exists(objectKey);
        } finally {
            inFlight.release();
        }
    }

    private static void acquire(Semaphore semaphore, long deadline) {
        long remaining = remainingNanos(deadline);
        try {
            if (remaining <= 0 || !semaphore.tryAcquire(remaining, TimeUnit.NANOSECONDS)) {
                throw new DeadlineExceeded();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new DeadlineExceeded();
        }
    }

    private static boolean resultOf(Future<Boolean> result) throws InterruptedException {
        try {
            return result.get();
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(cause);
        }
    }

    private static long remainingNanos(long deadline) {
        return Math.max(0, deadline - System.nanoTime());
    }

    // 한도를 넘긴 요청 하나에 경고 한 줄만 남기려고, 작업 안에서는 이 신호만 던지고 로그는 바깥에서 남긴다.
    private BusinessException timedOut(int count) {
        log.atWarn()
                .addKeyValue("event", "MEDIA_EXISTENCE_CHECK_TIMEOUT")
                .addKeyValue("objectCount", count)
                .addKeyValue("timeoutMs", timeout.toMillis())
                .log("사진 확인이 한도 안에 끝나지 않아 기록을 저장하지 않았다");
        return new BusinessException(UploadErrorCode.STORAGE_UNAVAILABLE);
    }

    private static final class DeadlineExceeded extends RuntimeException {

        DeadlineExceeded() {
            super(null, null, false, false);
        }
    }
}
