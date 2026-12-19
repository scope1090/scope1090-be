package org.teamerum.processor;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.teamerum.common.model.DlqReason;
import org.teamerum.common.model.EventType;

@Component
public class TrackProcessorMetrics {

    private final MeterRegistry registry;
    private final Counter recordsIn;
    private final Counter tombstones;
    private final Counter duplicates;
    private final Counter lateClean;
    private final Counter lateTooLate;
    private final Counter ingestClamped;
    private final Map<EventType, Counter> events = new EnumMap<>(EventType.class);
    private final Map<String, Long> storeSizes = new ConcurrentHashMap<>();

    public TrackProcessorMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.recordsIn =
                Counter.builder("processor.records.in")
                        .description("aircraft.raw에서 읽은 레코드 수(검증 전)")
                        .register(registry);
        this.ingestClamped =
                Counter.builder("processor.ingest.clamped")
                        .description("ts_ingest_ms가 파티션 시각보다 너무 앞서 stream time 대신 파티션 시각을 쓴 레코드 수")
                        .register(registry);
        // 한 번도 안 일어난 사유도 0으로 보이게 미리 등록
        for (DlqReason reason : DlqReason.values()) {
            droppedCounter(reason);
        }
        this.tombstones =
                Counter.builder("processor.tombstones")
                        .description("aircraft.state로 보낸 tombstone 수")
                        .register(registry);
        this.duplicates =
                Counter.builder("processor.duplicates")
                        .description("같은 ts_event_ms라 버린 중복 점 수")
                        .register(registry);
        this.lateClean = lateCounter("clean", "순서가 뒤바뀌어 late=true로만 발행한 점 수");
        this.lateTooLate = lateCounter("too_late", "순서가 뒤바뀐 폭이 한도를 넘어 dlq로 보낸 점 수");
        for (EventType type : EventType.values()) {
            events.put(
                    type,
                    Counter.builder("processor.events")
                            .description("aircraft.events로 발행한 이벤트 수")
                            .tag("type", type.name())
                            .register(registry));
        }
        Gauge.builder(
                        "processor.store.size",
                        storeSizes,
                        sizes -> sizes.values().stream().mapToLong(Long::longValue).sum())
                .description("track-ctx에 남은 키 수(태스크별 값의 합)")
                .register(registry);
    }

    public void recordIn() {
        recordsIn.increment();
    }

    public void recordDropped(DlqReason reason) {
        droppedCounter(reason).increment();
    }

    private Counter droppedCounter(DlqReason reason) {
        return Counter.builder("processor.dropped")
                .description("dlq로 보낸 레코드 수")
                .tag("reason", reason.name())
                .register(registry);
    }

    public void recordIngestClamped() {
        ingestClamped.increment();
    }

    public void recordTombstone() {
        tombstones.increment();
    }

    public void recordDuplicate() {
        duplicates.increment();
    }

    public void recordLate() {
        lateClean.increment();
    }

    public void recordTooLate() {
        lateTooLate.increment();
    }

    private Counter lateCounter(String outcome, String description) {
        return Counter.builder("processor.late")
                .description(description)
                .tag("outcome", outcome)
                .register(registry);
    }

    public void recordEvent(EventType type) {
        events.get(type).increment();
    }

    public void updateStoreSize(String taskId, long size) {
        storeSizes.put(taskId, size);
    }

    public void removeStoreSize(String taskId) {
        storeSizes.remove(taskId);
    }
}
