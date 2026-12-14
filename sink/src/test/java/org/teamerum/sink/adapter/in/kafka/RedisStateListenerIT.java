package org.teamerum.sink.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.DlqEnvelope;
import org.teamerum.common.model.Phase;
import org.teamerum.common.model.Topics;
import org.teamerum.sink.port.StateWriter;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

@Testcontainers
@SpringBootTest(
        properties = {
            "sink.mysql.url=jdbc:mysql://localhost:3306/test",
            "sink.mysql.username=test",
            "sink.mysql.password=test"
        })
@DirtiesContext
class RedisStateListenerIT {

    @Container static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7").withExposedPorts(6379);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("sink.redis.host", REDIS::getHost);
        registry.add("sink.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired StringRedisTemplate redis;
    @MockitoSpyBean StateWriter writer;

    @Test
    void 상태를_저장하고_tombstone을_받으면_지운다() {
        send("71be01", json("71be01", 1_000, 37.5));
        await(() -> stored("71be01"));
        assertThat(redis.opsForZSet().score("geo:aircraft", "71be01")).isNotNull();
        assertThat(redis.opsForZSet().score("seen:aircraft", "71be01")).isNotNull();

        send("71be01", null);
        await(() -> !stored("71be01"));
        assertThat(redis.opsForZSet().score("geo:aircraft", "71be01")).isNull();
        assertThat(redis.opsForZSet().score("seen:aircraft", "71be01")).isNull();
    }

    @Test
    void 잘못된_메시지는_DLQ로_보내고_뒤의_정상_메시지를_처리한다() {
        send("71be02", "{");
        send("71be02", json("71be02", 1_000, 37.5));

        await(() -> stored("71be02"));
        try (var consumer =
                new KafkaConsumer<>(
                        Map.<String, Object>of(
                                "bootstrap.servers", KAFKA.getBootstrapServers(),
                                "group.id", "dlq-check",
                                "auto.offset.reset", "earliest"),
                        new StringDeserializer(),
                        new StringDeserializer())) {
            consumer.subscribe(List.of(Topics.DLQ));
            List<DlqEnvelope> dead = new ArrayList<>();
            await(() -> {
                consumer.poll(Duration.ofMillis(200))
                        .forEach(r -> dead.add(Json.fromJson(r.value(), DlqEnvelope.class)));
                return !dead.isEmpty();
            });
            assertThat(dead.getFirst().originalValue()).isEqualTo("{");
            assertThat(dead.getFirst().sourceTopic()).isEqualTo(Topics.STATE);
        }
    }

    @Test
    void 같은_메시지와_오래된_메시지는_결과를_바꾸지_않는다() {
        send("71be03", json("71be03", 2_000, 37.5));
        send("71be03", json("71be03", 2_000, 37.5));
        send("71be03", json("71be03", 1_000, 33.0));
        send("71be03", json("71be03", 3_000, 37.6));

        await(() -> "3000".equals(redis.opsForHash().get("ac:71be03", "ts_event_ms")));
        assertThat(redis.opsForHash().get("ac:71be03", "lat")).isEqualTo("37.6");
        assertThat(redis.opsForZSet().score("seen:aircraft", "71be03")).isEqualTo(3_000d);
    }

    @Test
    void 쓰기가_실패하면_성공할_때까지_재시도한다() {
        doThrow(new IllegalStateException("redis down"))
                .doThrow(new IllegalStateException("redis down"))
                .doCallRealMethod()
                .when(writer)
                .write(anyList());

        send("71be04", json("71be04", 1_000, 37.5));

        await(() -> stored("71be04"));
    }

    private void send(String key, String value) {
        kafka.send(Topics.STATE, key, value).join();
    }

    private boolean stored(String icao24) {
        return Boolean.TRUE.equals(redis.hasKey("ac:" + icao24));
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static String json(String icao24, long tsEventMs, double lat) {
        return Json.toJson(
                new AircraftState(
                        1,
                        icao24,
                        null,
                        null,
                        lat,
                        126.5,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        tsEventMs,
                        tsEventMs + 100,
                        "adsb_fi",
                        null,
                        500,
                        Phase.CRUISE,
                        List.of(),
                        null));
    }
}
