package org.teamerum.sink;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Locale;
import org.springframework.stereotype.Component;

@Component
public class SinkMetrics {

    private static final String SINK = "redis";

    public enum SkipReason {
        PARSE_ERROR,
        NO_KEY,
        KEY_MISMATCH
    }

    private final MeterRegistry registry;
    private final DistributionSummary batchSize;
    private final Timer writeLatency;
    private final Counter writeErrors;
    private final Counter records;

    public SinkMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.batchSize =
                DistributionSummary.builder("sink.batch.size").tag("sink", SINK).register(registry);
        this.writeLatency =
                Timer.builder("sink.write.latency").tag("sink", SINK).register(registry);
        this.writeErrors = registry.counter("sink.write.errors", "sink", SINK);
        this.records = registry.counter("sink.records", "sink", SINK);
        // 한 번도 안 일어난 사유도 0
        for (SkipReason reason : SkipReason.values()) {
            skippedCounter(reason);
        }
    }

    public void batch(int size) {
        batchSize.record(size);
    }

    public void write(int count, Runnable action) {
        try {
            writeLatency.record(action);
        } catch (RuntimeException e) {
            writeErrors.increment();
            throw e;
        }
        records.increment(count);
    }

    public void skipped(SkipReason reason) {
        skippedCounter(reason).increment();
    }

    private Counter skippedCounter(SkipReason reason) {
        return registry.counter(
                "sink.records.skipped",
                "sink",
                SINK,
                "reason",
                reason.name().toLowerCase(Locale.ROOT));
    }
}
