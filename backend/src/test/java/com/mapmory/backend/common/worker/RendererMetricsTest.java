package com.mapmory.backend.common.worker;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class RendererMetricsTest {
    @Test
    void repeatedObservationDoesNotIncreaseFailureCount() {
        long before = RendererMetrics.thumbnailFailures();
        RendererMetrics.thumbnailGivenUp();
        assertThat(RendererMetrics.thumbnailFailures()).isEqualTo(before + 1);
        assertThat(RendererMetrics.thumbnailFailures()).isEqualTo(before + 1);
    }
}
