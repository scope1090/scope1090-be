package org.teamerum.collector;

import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.teamerum.collector.config.CollectorProperties;
import org.teamerum.collector.kafka.ReportPublisher;
import org.teamerum.collector.source.AdsbPoller;
import org.teamerum.collector.source.PollResult;

@Component
@ConditionalOnProperty(name = "collector.polling.enabled", havingValue = "true")
public class PollScheduler {

    private static final Logger log = LoggerFactory.getLogger(PollScheduler.class);

    private final AdsbPoller poller;
    private final ReportPublisher publisher;
    private final CollectorMetrics metrics;
    private final Clock clock;
    private final long intervalMs;
    private final long callGapMs;
    private final ScheduledExecutorService executor =
            Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "adsb-poll"));

    public PollScheduler(
            AdsbPoller poller,
            ReportPublisher publisher,
            CollectorMetrics metrics,
            Clock clock,
            CollectorProperties props) {
        this.poller = poller;
        this.publisher = publisher;
        this.metrics = metrics;
        this.clock = clock;
        this.intervalMs = props.adsb().pollIntervalMs();
        this.callGapMs = props.adsb().callGapMs();
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        executor.execute(this::loop);
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    private void loop() {
        long delayMs = intervalMs;
        try {
            delayMs = runCycle();
        } catch (RuntimeException e) {
            log.error("poll cycle failed", e);
        }
        try {
            executor.schedule(this::loop, delayMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
        }
    }

    /** 한 주기를 실행하고, 다음 주기까지 쉴 시간(ms) */
    long runCycle() {
        long startMs = clock.millis();
        PollResult result = poller.pollOnce();
        int emitted = result.reports().isEmpty() ? 0 : publisher.publish(result.reports());
        long elapsedMs = clock.millis() - startMs;
        metrics.record(result, emitted, elapsedMs);
        return nextDelayMs(result, elapsedMs, intervalMs, callGapMs);
    }

    /** 주기에서 걸린 시간을 뻄(호출 간격 아래로는 내려가지 않음), 429면 그 대기 시간 이상 t쉼 */
    static long nextDelayMs(PollResult result, long elapsedMs, long intervalMs, long callGapMs) {
        long delayMs = Math.max(intervalMs - elapsedMs, callGapMs);
        return Math.max(delayMs, result.rateLimitWaitMs());
    }
}
