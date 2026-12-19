package org.teamerum.api.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;
import org.teamerum.api.TestStates;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.common.Json;
import org.teamerum.common.model.Topics;

class StateListenerTest {

    private final LiveIndex index = new LiveIndex(Clock.systemUTC());
    private final StateListener listener = new StateListener(index);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final MockConsumer<String, String> consumer = new MockConsumer<>("earliest");

    @Test
    void 상태를_반영하고_tombstone은_지운_뒤_ack한다() {
        receive(record("71be01", json("71be01")), record("71be02", json("71be02")));
        assertThat(index.count()).isEqualTo(2);
        verify(ack).acknowledge();

        receive(record("71be01", null));
        assertThat(index.count()).isEqualTo(1);
    }

    @Test
    void 쓸_수_없는_record는_건너뛰고_나머지를_반영한다() {
        receive(
                record("71be01", "{"),
                record("71be02", "null"),
                record("71be03", json("71be04")),
                record(null, json("71be05")),
                record("71be06", json("71be06")));

        assertThat(index.count()).isEqualTo(1);
        verify(ack).acknowledge();
    }

    @Test
    void emit_wall_ms_헤더를_보관하고_없거나_깨진_값은_무시한다() {
        ConsumerRecord<String, String> withHeader = record("71be01", json("71be01"));
        withHeader.headers().add("emit_wall_ms", "1234".getBytes(StandardCharsets.UTF_8));
        ConsumerRecord<String, String> broken = record("71be02", json("71be02"));
        broken.headers().add("emit_wall_ms", "x".getBytes(StandardCharsets.UTF_8));

        receive(withHeader, broken, record("71be03", json("71be03")));

        assertThat(index.emitWallMs("71be01")).isEqualTo(1234L);
        assertThat(index.emitWallMs("71be02")).isNull();
        assertThat(index.emitWallMs("71be03")).isNull();
    }

    @SafeVarargs
    private void receive(ConsumerRecord<String, String>... records) {
        listener.onMessage(List.of(records), ack, consumer);
    }

    private static ConsumerRecord<String, String> record(String key, String value) {
        return new ConsumerRecord<>(Topics.STATE, 0, 0, key, value);
    }

    private static String json(String icao24) {
        return Json.toJson(TestStates.state(icao24, 1_000));
    }
}
