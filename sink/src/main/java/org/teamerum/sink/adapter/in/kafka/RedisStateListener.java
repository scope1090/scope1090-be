package org.teamerum.sink.adapter.in.kafka;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.DlqEnvelope;
import org.teamerum.common.model.DlqReason;
import org.teamerum.common.model.Topics;
import org.teamerum.sink.SinkMetrics;
import org.teamerum.sink.SinkMetrics.SkipReason;
import org.teamerum.sink.port.DlqWriter;
import org.teamerum.sink.port.StateChange;
import org.teamerum.sink.port.StateWriter;

@Component
public class RedisStateListener {

    private static final Logger log = LoggerFactory.getLogger(RedisStateListener.class);

    private final StateWriter writer;
    private final DlqWriter dlq;
    private final SinkMetrics metrics;

    public RedisStateListener(StateWriter writer, DlqWriter dlq, SinkMetrics metrics) {
        this.writer = writer;
        this.dlq = dlq;
        this.metrics = metrics;
    }

    // Redis 장애 재시도 중 DLQ 중복 발행을 막기 위한 순서: 저장, DLQ 발행, ack
    @KafkaListener(topics = Topics.STATE, groupId = Topics.GROUP_SINK_REDIS)
    public void onMessage(List<ConsumerRecord<String, String>> records, Acknowledgment ack) {
        metrics.batch(records.size());
        List<StateChange> changes = new ArrayList<>(records.size());
        List<Rejected> rejected = new ArrayList<>();
        for (ConsumerRecord<String, String> record : records) {
            if (record.key() == null) {
                rejected.add(new Rejected(record, SkipReason.NO_KEY));
            } else if (record.value() == null) {
                changes.add(StateChange.remove(record.key()));
            } else {
                addUpsert(record, changes, rejected);
            }
        }
        metrics.write(changes.size(), () -> writer.write(changes));
        if (!rejected.isEmpty()) {
            dlq.write(rejected.stream().map(Rejected::toEnvelope).toList());
            rejected.forEach(this::report);
        }
        ack.acknowledge();
    }

    private void addUpsert(
            ConsumerRecord<String, String> record,
            List<StateChange> changes,
            List<Rejected> rejected) {
        AircraftState state;
        try {
            state = Json.fromJson(record.value(), AircraftState.class);
        } catch (RuntimeException e) {
            rejected.add(new Rejected(record, SkipReason.PARSE_ERROR));
            return;
        }
        if (state == null || state.icao24() == null) {
            rejected.add(new Rejected(record, SkipReason.PARSE_ERROR));
        } else if (!state.icao24().equals(record.key())) {
            rejected.add(new Rejected(record, SkipReason.KEY_MISMATCH));
        } else {
            changes.add(StateChange.upsert(state));
        }
    }

    private void report(Rejected rejected) {
        metrics.skipped(rejected.reason());
        log.warn(
                "DLQ 전송: reason={} partition={} offset={} key={}",
                rejected.reason(),
                rejected.record().partition(),
                rejected.record().offset(),
                rejected.record().key());
    }

    private record Rejected(ConsumerRecord<String, String> record, SkipReason reason) {

        DlqEnvelope toEnvelope() {
            DlqReason dlqReason =
                    reason == SkipReason.PARSE_ERROR
                            ? DlqReason.PARSE_ERROR
                            : DlqReason.INVALID_ICAO24;
            return DlqEnvelope.of(
                    dlqReason,
                    reason.name().toLowerCase(Locale.ROOT) + " key=" + record.key(),
                    record.topic(),
                    record.partition(),
                    record.offset(),
                    record.value(),
                    record.timestamp());
        }
    }
}
