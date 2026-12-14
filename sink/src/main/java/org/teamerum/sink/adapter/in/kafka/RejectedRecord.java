package org.teamerum.sink.adapter.in.kafka;

import java.util.Locale;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.teamerum.common.model.DlqEnvelope;
import org.teamerum.common.model.DlqReason;
import org.teamerum.sink.SinkMetrics.SkipReason;

record RejectedRecord(ConsumerRecord<String, String> record, SkipReason reason) {

    DlqEnvelope toEnvelope() {
        DlqReason dlqReason =
                reason == SkipReason.PARSE_ERROR ? DlqReason.PARSE_ERROR : DlqReason.INVALID_ICAO24;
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
