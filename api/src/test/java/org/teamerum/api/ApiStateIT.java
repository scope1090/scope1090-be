package org.teamerum.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.teamerum.api.auth.service.JwtTokenService;
import org.teamerum.common.Json;
import org.teamerum.common.model.Topics;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class ApiStateIT {

    @Container static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        try (var admin = Admin.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()))) {
            admin.createTopics(java.util.List.of(new NewTopic(Topics.STATE, 12, (short) 1)))
                    .all()
                    .get();
        }
        // 앱 시작 전에 쌓인 상태를 복원하는지 확인
        send("71be01", json("71be01", 5_000));
        send("71be02", json("71be02", 6_000));
        send("71be02", null);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @LocalServerPort int port;

    @Autowired JwtTokenService tokens;

    @Test
    void 시작_전_상태를_복원한_뒤_준비되고_status에_보인다() {
        await(() -> get("/actuator/health/readiness").statusCode() == 200);

        var status = Json.mapper().readTree(get("/api/v1/status").body());
        assertThat(status.get("ready").asBoolean()).isTrue();
        assertThat(status.get("count").asInt()).isEqualTo(1);
        assertThat(status.get("stream_now_ms").asLong()).isEqualTo(6_000);
        assertThat(status.get("last_state_elapsed_ms").asLong()).isNotNegative();

        send("71be03", json("71be03", 7_000));
        await(() -> get("/api/v1/status").body().contains("\"count\":2"));

        assertThat(get("/actuator/prometheus").statusCode()).isEqualTo(200);
        await(() -> committed() == 4);
    }

    private static long committed() {
        try (var admin = Admin.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()))) {
            long total = 0;
            for (var group : admin.listGroups().all().get()) {
                if (group.groupId().startsWith("api-state-")) {
                    var offsets =
                            admin.listConsumerGroupOffsets(group.groupId())
                                    .partitionsToOffsetAndMetadata()
                                    .get();
                    total +=
                            offsets.values().stream()
                                    .mapToLong(o -> o == null ? 0 : o.offset())
                                    .sum();
                }
            }
            return total;
        } catch (InterruptedException | ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    private HttpResponse<String> get(String path) {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                            .header("Authorization", "Bearer " + tokens.issue(1, "ADMIN").value())
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void send(String key, String value) {
        try (var producer =
                new KafkaProducer<>(
                        Map.<String, Object>of("bootstrap.servers", KAFKA.getBootstrapServers()),
                        new StringSerializer(),
                        new StringSerializer())) {
            producer.send(new ProducerRecord<>(Topics.STATE, key, value));
        }
    }

    private static String json(String icao24, long tsIngestMs) {
        return Json.toJson(TestStates.state(icao24, tsIngestMs));
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
