package org.teamerum.sink.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.DlqEnvelope;
import org.teamerum.common.model.DlqReason;
import org.teamerum.common.model.Phase;
import org.teamerum.sink.SinkMetrics;
import org.teamerum.sink.port.DlqWriter;
import org.teamerum.sink.port.StateChange;
import org.teamerum.sink.port.StateWriter;

class RedisStateListenerTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final List<List<StateChange>> writes = new ArrayList<>();
    private final List<DlqEnvelope> dead = new ArrayList<>();
    private int acks;

    @Test
    void 상태와_tombstone을_순서대로_한_번에_전달한다() {
        deliver(
                writes::add,
                record("71be01", json("71be01")),
                record("71be01", null),
                record("71be02", json("71be02")));

        assertThat(writes).hasSize(1);
        assertThat(writes.getFirst())
                .extracting(StateChange::icao24, StateChange::isRemoval)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("71be01", false),
                        org.assertj.core.groups.Tuple.tuple("71be01", true),
                        org.assertj.core.groups.Tuple.tuple("71be02", false));
        assertThat(acks).isEqualTo(1);
        assertThat(count("sink.records")).isEqualTo(3);
    }

    @Test
    void 처리할_수_없는_메시지는_DLQ로_보내고_나머지를_전달한다() {
        deliver(
                writes::add,
                record("71be01", "{"),
                record("71be01", "null"),
                record("71be01", "{}"),
                record("71be01", json("71be01").replace("\"icao24\":\"71be01\",", "")),
                record(null, null),
                record("71be02", json("71be01")),
                record("71be01", json("71be01")));

        assertThat(writes.getFirst()).hasSize(1);
        assertThat(skipped("parse_error")).isEqualTo(4);
        assertThat(skipped("no_key")).isEqualTo(1);
        assertThat(skipped("key_mismatch")).isEqualTo(1);
        assertThat(dead)
                .extracting(DlqEnvelope::reason)
                .containsExactly(
                        DlqReason.PARSE_ERROR,
                        DlqReason.PARSE_ERROR,
                        DlqReason.PARSE_ERROR,
                        DlqReason.PARSE_ERROR,
                        DlqReason.INVALID_ICAO24,
                        DlqReason.INVALID_ICAO24);
        assertThat(dead.getFirst().originalValue()).isEqualTo("{");
        assertThat(dead.getFirst().sourceTopic()).isEqualTo("aircraft.state");
        assertThat(acks).isEqualTo(1);
    }

    @Test
    void 쓰기에_실패하면_ack하지_않고_예외를_올린다() {
        RuntimeException failure = new IllegalStateException("redis down");
        StateWriter failing =
                changes -> {
                    throw failure;
                };

        assertThatThrownBy(() -> deliver(failing, record("71be01", null))).isSameAs(failure);
        assertThat(acks).isZero();
        assertThat(count("sink.write.errors")).isEqualTo(1);
        assertThat(count("sink.records")).isZero();
    }

    @Test
    void 저장에_실패하면_DLQ로_보내지_않는다() {
        StateWriter failing =
                changes -> {
                    throw new IllegalStateException("redis down");
                };

        assertThatThrownBy(() -> deliver(failing, record("71be01", "{")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(dead).isEmpty();
        assertThat(skipped("parse_error")).isZero();
    }

    @Test
    void DLQ_발행에_실패하면_ack하지_않는다() {
        DlqWriter failing =
                envelopes -> {
                    throw new IllegalStateException("kafka down");
                };

        assertThatThrownBy(() -> deliver(writes::add, failing, record("71be01", "{")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(acks).isZero();
    }

    @SafeVarargs
    private void deliver(StateWriter writer, ConsumerRecord<String, String>... records) {
        deliver(writer, dead::addAll, records);
    }

    @SafeVarargs
    private void deliver(
            StateWriter writer, DlqWriter dlq, ConsumerRecord<String, String>... records) {
        new RedisStateListener(writer, dlq, new SinkMetrics(registry))
                .onMessage(List.of(records), () -> acks++);
    }

    private double count(String name) {
        return registry.get(name).tag("sink", "redis").counter().count();
    }

    private double skipped(String reason) {
        return registry.get("sink.records.skipped")
                .tag("sink", "redis")
                .tag("reason", reason)
                .counter()
                .count();
    }

    private static ConsumerRecord<String, String> record(String key, String value) {
        return new ConsumerRecord<>("aircraft.state", 0, 0, key, value);
    }

    private static String json(String icao24) {
        return Json.toJson(
                new AircraftState(
                        1,
                        icao24,
                        null,
                        null,
                        37.5,
                        126.5,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        1_000,
                        1_100,
                        "adsb_fi",
                        null,
                        500,
                        Phase.CRUISE,
                        List.of(),
                        null));
    }
}
