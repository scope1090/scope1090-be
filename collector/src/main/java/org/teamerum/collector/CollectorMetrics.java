package org.teamerum.collector;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.teamerum.collector.source.DropReason;
import org.teamerum.collector.source.PollResult;
import org.teamerum.common.model.AircraftReport;

@Component
public class CollectorMetrics {

    private static final String SOURCE = AircraftReport.SOURCE_ADSB_FI;

    private final MeterRegistry registry;
    private final Timer pollTimer;

    public CollectorMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.pollTimer =
                Timer.builder("collector.poll.duration")
                        .description("한 주기(수집+발행 요청)에 걸린 시간")
                        .register(registry);
        // 한 번도 안 일어난 사유도 0
        for (DropReason reason : DropReason.values()) {
            droppedCounter(reason);
        }
    }

    /** 한 주기의 결과를 기록. emitted- 발행을 요청 건수. */
    public void record(PollResult result, int emitted, long durationMs) {
        pollTimer.record(Duration.ofMillis(durationMs));
        registry.counter("collector.reports.emitted", "source", SOURCE).increment(emitted);
        for (Map.Entry<DropReason, Integer> e : result.dropped().entrySet()) {
            droppedCounter(e.getKey()).increment(e.getValue());
        }
        if (result.failed() > 0) {
            registry.counter("collector.poll.errors", "source", SOURCE).increment(result.failed());
        }
        if (result.rateLimited()) {
            registry.counter("collector.rate.limited", "source", SOURCE).increment();
        }
    }

    private io.micrometer.core.instrument.Counter droppedCounter(DropReason reason) {
        return registry.counter(
                "collector.dropped", "reason", reason.name().toLowerCase(Locale.ROOT));
    }
}
