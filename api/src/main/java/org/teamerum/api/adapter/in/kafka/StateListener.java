package org.teamerum.api.adapter.in.kafka;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.event.ListenerContainerIdleEvent;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Topics;

@Component
public class StateListener {

    private static final String ID = "api-state";
    private static final String EMIT_WALL_MS_HEADER = "emit_wall_ms";
    private static final Logger log = LoggerFactory.getLogger(StateListener.class);

    private final LiveIndex index;
    private final CatchUpTracker catchUp = new CatchUpTracker();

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
    public void onMessage(
            List<ConsumerRecord<String, String>> records,
            Acknowledgment ack,
            Consumer<?, ?> consumer) {
        records.forEach(this::apply);
        ack.acknowledge();
        updateReadiness(consumer);
    }

    // 빈 토픽처럼 record가 오지 않는 경우의 준비 판정
    @EventListener
    public void onIdle(ListenerContainerIdleEvent event) {
        if (event.getListenerId().startsWith(ID)) {
            updateReadiness(event.getConsumer());
        }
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
        index.apply(state, emitWallMs(record));
    }

    private static Long emitWallMs(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader(EMIT_WALL_MS_HEADER);
        if (header == null) {
            return null;
        }
        try {
            return Long.parseLong(new String(header.value(), StandardCharsets.UTF_8));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void skip(ConsumerRecord<String, String> record, String reason) {
        log.warn(
                "상태 record 건너뜀: reason={} partition={} offset={} key={}",
                reason,
                record.partition(),
                record.offset(),
                record.key());
    }

    private void updateReadiness(Consumer<?, ?> consumer) {
        if (!index.ready() && catchUp.caughtUp(consumer)) {
            index.markReady();
            log.info("상태 토픽 복원 완료: aircraft={}", index.count());
        }
    }
}
