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
import org.teamerum.sink.SinkMetrics.Sink;
import org.teamerum.sink.SinkMetrics.SkipReason;
import org.teamerum.sink.port.DlqWriter;
import org.teamerum.sink.port.TrackPointWriter;

@Component
public class TrackPointListener {

    private static final Logger log = LoggerFactory.getLogger(TrackPointListener.class);

    private final TrackPointWriter writer;
    private final DlqWriter dlq;
    private final SinkMetrics metrics;

    public TrackPointListener(TrackPointWriter writer, DlqWriter dlq, SinkMetrics metrics) {
        this.writer = writer;
        this.dlq = dlq;
        this.metrics = metrics;
    }

    // fetch.min.bytes: batch-size만큼 모일 크기, 못 채우면 batch-interval-ms까지만 대기
    @KafkaListener(
            topics = Topics.CLEAN,
            groupId = Topics.GROUP_SINK_MYSQL_CLEAN,
            properties = {
                "max.poll.records=${sink.mysql.batch-size}",
                "fetch.max.wait.ms=${sink.mysql.batch-interval-ms}",
                "fetch.min.bytes=2097152"
            })
    public void onMessage(List<ConsumerRecord<String, String>> records, Acknowledgment ack) {
        metrics.batch(Sink.MYSQL, records.size());
        List<AircraftState> states = new ArrayList<>(records.size());
        List<RejectedRecord> rejected = new ArrayList<>();
        for (ConsumerRecord<String, String> record : records) {
            add(record, states, rejected);
        }
        metrics.write(Sink.MYSQL, states.size(), () -> writer.write(states));
        if (!rejected.isEmpty()) {
            dlq.write(rejected.stream().map(RejectedRecord::toEnvelope).toList());
            rejected.forEach(this::report);
        }
        ack.acknowledge();
    }

    private void add(
            ConsumerRecord<String, String> record,
            List<AircraftState> states,
            List<RejectedRecord> rejected) {
        if (record.key() == null) {
            rejected.add(new RejectedRecord(record, SkipReason.NO_KEY));
            return;
        }
        AircraftState state = parse(record.value());
        if (state == null || state.icao24() == null || state.source() == null) {
            rejected.add(new RejectedRecord(record, SkipReason.PARSE_ERROR));
        } else if (!state.icao24().equals(record.key())) {
            rejected.add(new RejectedRecord(record, SkipReason.KEY_MISMATCH));
        } else {
            states.add(state);
        }
    }

    private static AircraftState parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Json.fromJson(value, AircraftState.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void report(RejectedRecord rejected) {
        metrics.skipped(Sink.MYSQL, rejected.reason());
        log.warn(
                "DLQ 전송: reason={} partition={} offset={} key={}",
                rejected.reason(),
                rejected.record().partition(),
                rejected.record().offset(),
                rejected.record().key());
    }
}
