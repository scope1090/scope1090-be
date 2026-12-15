package org.teamerum.api.adapter.in.kafka;

import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Topics;

@Component
public class StateListener {

    private static final String ID = "api-state";
    private static final Logger log = LoggerFactory.getLogger(StateListener.class);

    private final LiveIndex index;

    public StateListener(LiveIndex index) {
        this.index = index;
    }

    // 인스턴스마다 다른 그룹으로 전체 파티션을 소비 (SPEC 7.3)
    @KafkaListener(
            id = ID,
            idIsGroup = false,
            topics = Topics.STATE,
            groupId =
                    "#{T(org.teamerum.common.model.Topics)"
                            + ".apiStateGroup(T(java.util.UUID).randomUUID().toString())}")
    public void onMessage(List<ConsumerRecord<String, String>> records, Acknowledgment ack) {
        records.forEach(this::apply);
        ack.acknowledge();
    }

    private void apply(ConsumerRecord<String, String> record) {
        if (record.key() == null) {
            skip(record, "NO_KEY");
            return;
        }
        if (record.value() == null) {
            index.remove(record.key());
            return;
        }
        AircraftState state;
        try {
            state = Json.fromJson(record.value(), AircraftState.class);
        } catch (RuntimeException e) {
            skip(record, "PARSE_ERROR");
            return;
        }
        if (state == null || !record.key().equals(state.icao24())) {
            skip(record, state == null ? "PARSE_ERROR" : "KEY_MISMATCH");
            return;
        }
        index.apply(state);
    }

    private void skip(ConsumerRecord<String, String> record, String reason) {
        log.warn(
                "상태 record 건너뜀: reason={} partition={} offset={} key={}",
                reason,
                record.partition(),
                record.offset(),
                record.key());
    }
}
