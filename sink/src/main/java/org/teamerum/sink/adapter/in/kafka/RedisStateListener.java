package org.teamerum.sink.adapter.in.kafka;

import java.util.ArrayList;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Topics;
import org.teamerum.sink.SinkMetrics;
import org.teamerum.sink.SinkMetrics.SkipReason;
import org.teamerum.sink.port.StateChange;
import org.teamerum.sink.port.StateWriter;

@Component
public class RedisStateListener {

    private static final Logger log = LoggerFactory.getLogger(RedisStateListener.class);

    private final StateWriter writer;
    private final SinkMetrics metrics;

    public RedisStateListener(StateWriter writer, SinkMetrics metrics) {
        this.writer = writer;
        this.metrics = metrics;
    }

    @KafkaListener(topics = Topics.STATE, groupId = Topics.GROUP_SINK_REDIS)
    public void onMessage(List<ConsumerRecord<String, String>> records, Acknowledgment ack) {
        metrics.batch(records.size());
        List<StateChange> changes = new ArrayList<>(records.size());
        for (ConsumerRecord<String, String> record : records) {
            if (record.key() == null) {
                skip(record, SkipReason.NO_KEY);
            } else if (record.value() == null) {
                changes.add(StateChange.remove(record.key()));
            } else {
                addUpsert(record, changes);
            }
        }
        metrics.write(changes.size(), () -> writer.write(changes));
        ack.acknowledge();
    }

    private void addUpsert(ConsumerRecord<String, String> record, List<StateChange> changes) {
        AircraftState state;
        try {
            state = Json.fromJson(record.value(), AircraftState.class);
        } catch (RuntimeException e) {
            skip(record, SkipReason.PARSE_ERROR);
            return;
        }
        if (state == null || state.icao24() == null) {
            skip(record, SkipReason.PARSE_ERROR);
        } else if (!state.icao24().equals(record.key())) {
            skip(record, SkipReason.KEY_MISMATCH);
        } else {
            changes.add(StateChange.upsert(state));
        }
    }

    private void skip(ConsumerRecord<String, String> record, SkipReason reason) {
        metrics.skipped(reason);
        log.warn(
                "레코드 건너뜀: reason={} partition={} offset={} key={}",
                reason,
                record.partition(),
                record.offset(),
                record.key());
    }
}
