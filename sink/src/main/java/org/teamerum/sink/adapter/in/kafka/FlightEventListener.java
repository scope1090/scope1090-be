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
import org.teamerum.common.model.AircraftEvent;
import org.teamerum.common.model.Topics;
import org.teamerum.sink.SinkMetrics;
import org.teamerum.sink.SinkMetrics.Sink;
import org.teamerum.sink.SinkMetrics.SkipReason;
import org.teamerum.sink.port.DlqWriter;
import org.teamerum.sink.port.EventWriter;

@Component
public class FlightEventListener {

    private static final Logger log = LoggerFactory.getLogger(FlightEventListener.class);

    private final EventWriter writer;
    private final DlqWriter dlq;
    private final SinkMetrics metrics;

    public FlightEventListener(EventWriter writer, DlqWriter dlq, SinkMetrics metrics) {
        this.writer = writer;
        this.dlq = dlq;
        this.metrics = metrics;
    }

    @KafkaListener(
            topics = Topics.EVENTS,
            groupId = Topics.GROUP_SINK_MYSQL_EVENTS,
            properties = {
                "max.poll.records=${sink.mysql.batch-size}",
                "fetch.max.wait.ms=${sink.mysql.batch-interval-ms}"
            })
    public void onMessage(List<ConsumerRecord<String, String>> records, Acknowledgment ack) {
        metrics.batch(Sink.MYSQL_EVENTS, records.size());
        List<AircraftEvent> events = new ArrayList<>(records.size());
        List<RejectedRecord> rejected = new ArrayList<>();
        for (ConsumerRecord<String, String> record : records) {
            add(record, events, rejected);
        }
        metrics.write(Sink.MYSQL_EVENTS, events.size(), () -> writer.write(events));
        if (!rejected.isEmpty()) {
            dlq.write(rejected.stream().map(RejectedRecord::toEnvelope).toList());
            rejected.forEach(this::report);
        }
        ack.acknowledge();
    }

    private void add(
            ConsumerRecord<String, String> record,
            List<AircraftEvent> events,
            List<RejectedRecord> rejected) {
        if (record.key() == null) {
            rejected.add(new RejectedRecord(record, SkipReason.NO_KEY));
            return;
        }
        AircraftEvent event = parse(record.value());
        if (event == null || event.eventId() == null) {
            rejected.add(new RejectedRecord(record, SkipReason.PARSE_ERROR));
        } else if (!event.icao24().equals(record.key())) {
            rejected.add(new RejectedRecord(record, SkipReason.KEY_MISMATCH));
        } else {
            events.add(event);
        }
    }

    private static AircraftEvent parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Json.fromJson(value, AircraftEvent.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void report(RejectedRecord rejected) {
        metrics.skipped(Sink.MYSQL_EVENTS, rejected.reason());
        log.warn(
                "DLQ 전송: reason={} partition={} offset={} key={}",
                rejected.reason(),
                rejected.record().partition(),
                rejected.record().offset(),
                rejected.record().key());
    }
}
