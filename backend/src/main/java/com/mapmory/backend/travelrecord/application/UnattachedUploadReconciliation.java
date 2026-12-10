package com.mapmory.backend.travelrecord.application;

import com.mapmory.backend.travelrecord.domain.OrphanedMediaRepository;
import com.mapmory.backend.travelrecord.domain.TravelRecordRepository;
import com.mapmory.backend.upload.service.port.ObjectKeyGenerator;
import com.mapmory.backend.upload.service.port.UploadedObjectLister;
import com.mapmory.backend.upload.service.port.UploadedObjectLister.StoredObject;
import com.mapmory.backend.upload.service.port.UploadedObjectLister.StoredObjectPage;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * 기록에 한 번도 붙지 않은 업로드를 찾아 정리 큐(orphaned_media)에 넣는다. 지우지는 않는다. (#186, ADR 0018)
 *
 * <p>서버는 업로드 URL을 발급할 때 키를 적지 않으므로, 올린 뒤 저장하지 않은 사진은 저장소를 나열해야만 찾는다.
 * 원본 경로를 한 쪽씩 읽어 유예 기간이 지났고, 서버가 발급한 형식이며, 기록에 붙어 있지 않고, 큐에 없는 키를 고른다.
 *
 * <p>삭제는 기존 정리 배치({@link OrphanedMediaCleanup})가 지우기 직전에 record_media를 다시 보고 한다. 삭제 경로를 하나로 두면
 * "되돌릴 수 없는 삭제는 재확인을 거친다"는 규칙이 한 곳에만 있다. 큐에 들어간 키는 기록에 붙이지 못하므로(INVALID_OBJECT_KEY),
 * 오래된 키로 저장하려던 앱은 새 키로 다시 올린다.
 *
 * <p>나열과 큐 적재 사이에 기록에 붙을 수 있어, 큐에 넣는 쿼리가 같은 문장에서 record_media를 다시 본다
 * ({@link OrphanedMediaRepository#enqueueIfUnattached}). 앞의 DB 대조는 후보를 세고 쿼리 수를 줄이려는 것이다.
 *
 * <p>키마다 따로 커밋하므로 중간에 실패해도 넣은 키는 남고, 나머지는 다음 날 처음부터 다시 나열해 이어 간다.
 */
@Component
@EnableConfigurationProperties(UnattachedUploadProperties.class)
public class UnattachedUploadReconciliation {

    private static final Logger log = LoggerFactory.getLogger(UnattachedUploadReconciliation.class);
    private static final int SAMPLE_SIZE = 10;

    private final UploadedObjectLister lister;
    private final ObjectKeyGenerator objectKeyGenerator;
    private final TravelRecordRepository travelRecordRepository;
    private final OrphanedMediaRepository orphanedMediaRepository;
    private final UnattachedUploadProperties properties;
    private final Clock clock;

    public UnattachedUploadReconciliation(UploadedObjectLister lister,
                                          ObjectKeyGenerator objectKeyGenerator,
                                          TravelRecordRepository travelRecordRepository,
                                          OrphanedMediaRepository orphanedMediaRepository,
                                          UnattachedUploadProperties properties,
                                          Clock clock) {
        this.lister = lister;
        this.objectKeyGenerator = objectKeyGenerator;
        this.travelRecordRepository = travelRecordRepository;
        this.orphanedMediaRepository = orphanedMediaRepository;
        this.properties = properties;
        this.clock = clock;
    }

    public Result run() {
        Instant cutoff = clock.instant().minus(properties.gracePeriod());
        Tally tally = new Tally(properties.dryRun());
        String token = null;
        do {
            StoredObjectPage page = lister.list(token);
            reconcile(page.objects(), cutoff, tally);
            token = page.nextContinuationToken();
        } while (token != null && !tally.capReached(properties.maxKeysPerRun()));
        return tally.toResult();
    }

    private void reconcile(List<StoredObject> objects, Instant cutoff, Tally tally) {
        tally.scanned += objects.size();
        List<String> expired = new ArrayList<>();
        for (StoredObject object : objects) {
            if (!objectKeyGenerator.isIssued(object.key())) {
                tally.unrecognized++;
            } else if (object.lastModified().isBefore(cutoff)) {
                expired.add(object.key());
            }
        }
        if (expired.isEmpty()) {
            return;
        }
        Set<String> excluded = new HashSet<>(travelRecordRepository.findObjectKeysIn(expired));
        excluded.addAll(orphanedMediaRepository.findObjectKeysIn(expired));
        for (String key : expired) {
            if (excluded.contains(key)) {
                continue;
            }
            if (tally.capReached(properties.maxKeysPerRun())) {
                return;
            }
            tally.candidate(key);
            if (!properties.dryRun()) {
                enqueue(key, tally);
            }
        }
    }

    // 같은 키를 저장하는 트랜잭션과 겹치면 잠금 대기 한도(1초)에 걸릴 수 있다. 그 키는 다음 날 다시 본다.
    private void enqueue(String key, Tally tally) {
        try {
            tally.enqueued += orphanedMediaRepository.enqueueIfUnattached(key);
        } catch (PessimisticLockingFailureException exception) {
            tally.lockSkipped++;
            log.atWarn()
                    .addKeyValue("event", "UNATTACHED_UPLOAD_ENQUEUE_LOCK_SKIPPED")
                    .setCause(exception)
                    .log("저장 중인 키라 정리 큐에 넣지 않고 다음 날 다시 본다");
        }
    }

    /**
     * @param scanned      나열한 객체 수
     * @param unrecognized 서버가 발급한 형식이 아니라 건드리지 않은 객체 수
     * @param candidates   유예 기간이 지났고 기록에 붙지 않았으며 큐에 없는 키 수. dry-run이 아니면 상한까지만 센다
     * @param enqueued     큐에 넣은 키 수. dry-run이면 0이다
     * @param lockSkipped  잠금 대기로 넣지 못한 키 수
     * @param sampleKeys   후보 중 앞의 몇 개. dry-run에서 어떤 키가 지워질지 보려는 것이다
     */
    public record Result(boolean dryRun, int scanned, int unrecognized, int candidates, int enqueued, int lockSkipped,
                         List<String> sampleKeys) {
    }

    private static final class Tally {

        private final boolean dryRun;
        private final List<String> sample = new ArrayList<>();
        private int scanned;
        private int unrecognized;
        private int candidates;
        private int enqueued;
        private int lockSkipped;

        private Tally(boolean dryRun) {
            this.dryRun = dryRun;
        }

        private void candidate(String key) {
            candidates++;
            if (sample.size() < SAMPLE_SIZE) {
                sample.add(key);
            }
        }

        // dry-run은 전체 후보 수를 보려는 것이라 상한 없이 끝까지 센다.
        private boolean capReached(int maxKeysPerRun) {
            return !dryRun && candidates >= maxKeysPerRun;
        }

        private Result toResult() {
            return new Result(dryRun, scanned, unrecognized, candidates, enqueued, lockSkipped, List.copyOf(sample));
        }
    }
}
