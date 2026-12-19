package org.teamerum.collector;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.teamerum.collector.config.CollectorProperties;
import org.teamerum.collector.source.DropReason;
import org.teamerum.collector.source.PollResult;

@Component
public class CollectorMetrics {

    private final MeterRegistry registry;
    private final String source;
    private final Timer pollTimer;

    public CollectorMetrics(MeterRegistry registry, CollectorProperties props) {
        this.registry = registry;
        this.source = props.source();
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
        registry.counter("collector.reports.emitted", "source", source).increment(emitted);
        for (Map.Entry<DropReason, Integer> e : result.dropped().entrySet()) {
            droppedCounter(e.getKey()).increment(e.getValue());
        }
        if (result.failed() > 0) {
            registry.counter("collector.poll.errors", "source", source).increment(result.failed());
        }
        if (result.rateLimited()) {
            registry.counter("collector.rate.limited", "source", source).increment();
        }
    }

    private io.micrometer.core.instrument.Counter droppedCounter(DropReason reason) {
        return registry.counter(
                "collector.dropped", "reason", reason.name().toLowerCase(Locale.ROOT));
    }
}
