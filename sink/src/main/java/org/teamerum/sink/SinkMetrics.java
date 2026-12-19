package org.teamerum.sink;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class SinkMetrics {

    public enum Sink {
        REDIS,
        MYSQL,
        MYSQL_EVENTS
    }

    public enum SkipReason {
        PARSE_ERROR,
        NO_KEY,
        KEY_MISMATCH
    }

    private final MeterRegistry registry;
    private final Map<Sink, Meters> meters = new EnumMap<>(Sink.class);

    public SinkMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (Sink sink : Sink.values()) {
            String tag = tag(sink);
            meters.put(
                    sink,
                    new Meters(
                            DistributionSummary.builder("sink.batch.size")
                                    .tag("sink", tag)
                                    .register(registry),
                            Timer.builder("sink.write.latency").tag("sink", tag).register(registry),
                            registry.counter("sink.write.errors", "sink", tag),
                            registry.counter("sink.records", "sink", tag)));
            // 한 번도 안 일어난 사유도 0
            for (SkipReason reason : SkipReason.values()) {
                skippedCounter(sink, reason);
            }
        }
    }

    public void batch(Sink sink, int size) {
        meters.get(sink).batchSize().record(size);
    }

    public void write(Sink sink, int count, Runnable action) {
        Meters meter = meters.get(sink);
        try {
            meter.writeLatency().record(action);
        } catch (RuntimeException e) {
            meter.writeErrors().increment();
            throw e;
        }
        meter.records().increment(count);
    }

    public void skipped(Sink sink, SkipReason reason) {
        skippedCounter(sink, reason).increment();
    }

    private Counter skippedCounter(Sink sink, SkipReason reason) {
        return registry.counter("sink.records.skipped", "sink", tag(sink), "reason", tag(reason));
    }

    private static String tag(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private record Meters(
            DistributionSummary batchSize,
            Timer writeLatency,
            Counter writeErrors,
            Counter records) {}
}
