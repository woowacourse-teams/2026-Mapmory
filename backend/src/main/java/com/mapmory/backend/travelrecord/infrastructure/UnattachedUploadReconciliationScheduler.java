package com.mapmory.backend.travelrecord.infrastructure;

import com.mapmory.backend.common.scheduling.MaintenanceSchedulingConfig;
import com.mapmory.backend.travelrecord.application.UnattachedUploadProperties;
import com.mapmory.backend.travelrecord.application.UnattachedUploadReconciliation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 하루 한 번 기록에 한 번도 붙지 않은 업로드를 정리 큐에 넣는다(#186). API를 받지 않는 렌더러 서버에서는 돌지 않는다.
 *
 * <p>19:00 UTC(한국 새벽 4시)에 돌아 같은 날 19:30의 정리 배치가 바로 지운다. 정리 스레드가 하나라 늦게 끝나도 정리 배치는 그 뒤에 돈다.
 */
@Component
@ConditionalOnProperty(prefix = "notification.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
class UnattachedUploadReconciliationScheduler {

    private static final Logger log = LoggerFactory.getLogger(UnattachedUploadReconciliationScheduler.class);

    private final UnattachedUploadReconciliation reconciliation;
    private final UnattachedUploadProperties properties;

    UnattachedUploadReconciliationScheduler(UnattachedUploadReconciliation reconciliation,
                                            UnattachedUploadProperties properties) {
        this.reconciliation = reconciliation;
        this.properties = properties;
    }

    @Scheduled(cron = "0 0 19 * * *", zone = "UTC", scheduler = MaintenanceSchedulingConfig.SCHEDULER)
    void reconcile() {
        if (!properties.enabled()) {
            return;
        }
        try {
            UnattachedUploadReconciliation.Result result = reconciliation.run();
            log.atInfo()
                    .addKeyValue("event", "UNATTACHED_UPLOAD_RECONCILE_DONE")
                    .addKeyValue("dryRun", result.dryRun())
                    .addKeyValue("scanned", result.scanned())
                    .addKeyValue("unrecognized", result.unrecognized())
                    .addKeyValue("candidates", result.candidates())
                    .addKeyValue("enqueued", result.enqueued())
                    .addKeyValue("lockSkipped", result.lockSkipped())
                    .addKeyValue("sampleKeys", result.sampleKeys())
                    .log("기록에 붙지 않은 업로드를 대조했다");
        } catch (RuntimeException exception) {
            // 넣은 키는 그대로 두고, 다음 날 처음부터 다시 나열해 이어 간다.
            log.atWarn()
                    .addKeyValue("event", "UNATTACHED_UPLOAD_RECONCILE_FAILED")
                    .setCause(exception)
                    .log("기록에 붙지 않은 업로드를 대조하지 못했다");
        }
    }
}
