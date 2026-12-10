package com.mapmory.backend.travelrecord.infrastructure;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.mapmory.backend.travelrecord.application.UnattachedUploadProperties;
import com.mapmory.backend.travelrecord.application.UnattachedUploadReconciliation;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class UnattachedUploadReconciliationSchedulerTest {

    private final UnattachedUploadReconciliation reconciliation = mock(UnattachedUploadReconciliation.class);

    @Test
    void 대조가_실패해도_예외를_올리지_않고_다음_날_다시_돈다() {
        given(reconciliation.run()).willThrow(new IllegalStateException("s3 down"));

        assertThatCode(() -> scheduler(true).reconcile()).doesNotThrowAnyException();
    }

    @Test
    void 꺼져_있으면_대조하지_않는다() {
        scheduler(false).reconcile();

        verify(reconciliation, never()).run();
    }

    private UnattachedUploadReconciliationScheduler scheduler(boolean enabled) {
        return new UnattachedUploadReconciliationScheduler(reconciliation,
                new UnattachedUploadProperties(enabled, true, Duration.ofDays(7), 1000));
    }
}
