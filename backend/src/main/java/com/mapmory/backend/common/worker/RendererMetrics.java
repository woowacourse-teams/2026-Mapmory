package com.mapmory.backend.common.worker;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.Dimension;
import software.amazon.awssdk.services.cloudwatch.model.MetricDatum;

/** 읽기 전용 관측. 작업 생성, 선점, 상태 변경, 재시도를 실행하지 않는다. */
@Component
@ConditionalOnProperty(name = "renderer.metrics.enabled", havingValue = "true")
public class RendererMetrics implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(RendererMetrics.class);
    private static final Map<String, Progress> PROGRESS = new ConcurrentHashMap<>();
    private static final long[] THUMBNAIL_FAILURE_MINUTES = new long[10];
    private static final long[] THUMBNAIL_FAILURE_COUNTS = new long[10];
    private final JdbcTemplate jdbc;
    private final MeterRegistry registry;
    private final CloudWatchClient client;
    private final String environment;
    private final boolean videoEnabled;
    private final boolean thumbnailEnabled;

    public RendererMetrics(JdbcTemplate jdbc, MeterRegistry registry,
            @Value("${spring.profiles.active:unknown}") String environment,
            @Value("${aws.region:ap-northeast-2}") String region,
            @Value("${share-video.worker.enabled:false}") boolean videoEnabled,
            @Value("${media.thumbnail.worker.enabled:false}") boolean thumbnailEnabled) {
        this.jdbc = jdbc;
        this.registry = registry;
        this.environment = environment;
        this.videoEnabled = videoEnabled;
        this.thumbnailEnabled = thumbnailEnabled;
        this.client = CloudWatchClient.builder().region(Region.of(region))
                .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(10))).build();
    }

    public static void entered(String worker) {
        PROGRESS.put(worker, new Progress(System.nanoTime(), Thread.currentThread()));
    }

    public static void finished(String worker) {
        PROGRESS.put(worker, new Progress(System.nanoTime(), null));
    }

    public static synchronized void thumbnailGivenUp() {
        long minute = System.currentTimeMillis() / 60000;
        int index = (int) (minute % 10);
        if (THUMBNAIL_FAILURE_MINUTES[index] != minute) {
            THUMBNAIL_FAILURE_MINUTES[index] = minute;
            THUMBNAIL_FAILURE_COUNTS[index] = 0;
        }
        THUMBNAIL_FAILURE_COUNTS[index]++;
    }

    static synchronized long thumbnailFailures() {
        long minute = System.currentTimeMillis() / 60000;
        long total = 0;
        for (int i = 0; i < 10; i++) {
            if (THUMBNAIL_FAILURE_MINUTES[i] > minute - 10 && THUMBNAIL_FAILURE_MINUTES[i] <= minute) {
                total += THUMBNAIL_FAILURE_COUNTS[i];
            }
        }
        return total;
    }

    @Scheduled(fixedDelay = 60000, scheduler = "rendererMetricsScheduler")
    public void publish() {
        try {
            List<MetricDatum> metrics = new ArrayList<>();
            heartbeat(metrics, "video", videoEnabled);
            heartbeat(metrics, "thumbnail", thumbnailEnabled);
            // 최근 5분 확정 상태를 게이지로 보낸다. 반복 집계는 Sum으로 더하지 않는다.
            Map<String, Object> video = jdbc.queryForMap("""
                SELECT COALESCE(SUM(status='PENDING'),0) pending,
                  COALESCE(SUM(status='RENDERING'),0) rendering,
                  COALESCE(MAX(CASE WHEN status='PENDING' THEN TIMESTAMPDIFF(SECOND,created_at,UTC_TIMESTAMP()) END),0) oldest_pending,
                  COALESCE(MAX(CASE WHEN status='RENDERING' THEN TIMESTAMPDIFF(SECOND,started_at,UTC_TIMESTAMP()) END),0) oldest_running,
                  COALESCE(SUM(status='FAILED' AND finished_at >= UTC_TIMESTAMP() - INTERVAL 5 MINUTE),0) failed_5m,
                  COALESCE(SUM(status='COMPLETED' AND finished_at >= UTC_TIMESTAMP() - INTERVAL 5 MINUTE),0) completed_5m,
                  COALESCE(AVG(CASE WHEN status='COMPLETED' AND finished_at >= UTC_TIMESTAMP() - INTERVAL 5 MINUTE THEN render_duration_ms / 1000.0 END),0) duration_avg,
                  COALESCE(MAX(CASE WHEN status='COMPLETED' AND finished_at >= UTC_TIMESTAMP() - INTERVAL 5 MINUTE THEN render_duration_ms / 1000.0 END),0) duration_max
                FROM share_video_job
                """);
            video.forEach((key, value) -> add(metrics, "renderer_video_" + key, ((Number) value).doubleValue(), "video"));
            add(metrics, "renderer_thumbnail_failed_10m", thumbnailFailures(), "thumbnail");
            var backlog = registry.find("mapmory.thumbnail.backlog").gauge();
            if (backlog != null) add(metrics, "renderer_thumbnail_backlog", backlog.value(), "thumbnail");
            for (String result : List.of("created", "attached_existing", "failed", "given_up", "undecodable", "unsupported_key")) {
                var counter = registry.find("mapmory.thumbnail.worker").tag("result", result).counter();
                add(metrics, "renderer_thumbnail_" + result + "_total", counter == null ? 0 : counter.count(), "thumbnail");
            }
            client.putMetricData(r -> r.namespace("Mapmory/Backend").metricData(metrics));
        } catch (Exception e) {
            log.warn("렌더러 관측 지표 전송 실패. 작업 처리는 계속합니다.", e);
        }
    }

    private void heartbeat(List<MetricDatum> metrics, String worker, boolean enabled) {
        Progress p = PROGRESS.get(worker);
        // 작업이 없어도 매 poll마다 갱신한다. 작업 중에는 실제 작업 스레드 생존을 확인한다.
        boolean healthy = enabled && p != null && (p.thread() != null && p.thread().isAlive()
                || System.nanoTime() - p.at() < Duration.ofMinutes(2).toNanos());
        add(metrics, "renderer_worker_heartbeat", healthy ? 1 : 0, worker);
    }

    private void add(List<MetricDatum> metrics, String name, double value, String worker) {
        metrics.add(MetricDatum.builder().metricName(name).value(value)
                .dimensions(Dimension.builder().name("environment").value(environment).build(),
                        Dimension.builder().name("worker").value(worker).build()).build());
    }

    @Override
    public void close() { client.close(); }

    private record Progress(long at, Thread thread) { }

    @Configuration
    @ConditionalOnProperty(name = "renderer.metrics.enabled", havingValue = "true")
    static class Scheduling {
        @Bean
        ThreadPoolTaskScheduler rendererMetricsScheduler() {
            ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("renderer-metrics-");
            return scheduler;
        }
    }
}
