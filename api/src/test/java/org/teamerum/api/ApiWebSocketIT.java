package org.teamerum.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.teamerum.common.Json;
import org.teamerum.common.model.Topics;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;

@Testcontainers
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "api.ws.flush-interval-ms=100")
@DirtiesContext
class ApiWebSocketIT {

    private static final String SUBSCRIBE =
            "{\"type\":\"subscribe\",\"bbox\":{\"min_lat\":33,\"min_lon\":124,\"max_lat\":39,\"max_lon\":132}}";

    @Container static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        try (var admin = Admin.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(Topics.STATE, 12, (short) 1))).all().get();
        }
        send("71be01", Json.toJson(TestStates.state("71be01", 5_000)));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @LocalServerPort int port;

    @Test
    void 구독하면_snapshot을_받고_이후_상태_변경은_delta로_받는다() throws Exception {
        var messages = new LinkedBlockingQueue<JsonNode>();
        WebSocket socket = connect(messages, "http://localhost:5173");

        JsonNode snapshot = null;
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (snapshot == null || !"snapshot".equals(snapshot.get("type").asString())) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            socket.sendText(SUBSCRIBE, true).join();
            snapshot = messages.poll(1, TimeUnit.SECONDS);
        }
        assertThat(snapshot.get("aircraft")).hasSize(1);
        assertThat(snapshot.get("aircraft").get(0).get("icao24").asString()).isEqualTo("71be01");
        long snapshotSeq = snapshot.get("seq").asLong();

        send("71be02", Json.toJson(TestStates.state("71be02", 6_000)));
        send("71be01", null);

        JsonNode upsert = null;
        JsonNode remove = null;
        while (upsert == null || remove == null) {
            JsonNode delta = messages.poll(30, TimeUnit.SECONDS);
            assertThat(delta).isNotNull();
            assertThat(delta.get("type").asString()).isEqualTo("delta");
            assertThat(delta.get("seq").asLong()).isGreaterThan(snapshotSeq);
            if (delta.get("upsert").size() > 0) {
                upsert = delta;
            }
            if (delta.get("remove").size() > 0) {
                remove = delta;
            }
        }
        assertThat(upsert.get("upsert").get(0).get("icao24").asString()).isEqualTo("71be02");
        assertThat(remove.get("remove").get(0).asString()).isEqualTo("71be01");

        socket.sendText("{\"type\":\"ping\"}", true).join();
        assertThat(messages.poll(5, TimeUnit.SECONDS).get("type").asString()).isEqualTo("pong");
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "").join();
    }

    @Test
    void 허용되지_않은_출처의_연결은_거부한다() {
        assertThatThrownBy(() -> connect(new LinkedBlockingQueue<>(), "http://evil.example"))
                .hasRootCauseMessage("Unexpected HTTP response status code 403");
    }

    private WebSocket connect(BlockingQueue<JsonNode> messages, String origin) {
        return HttpClient.newHttpClient()
                .newWebSocketBuilder()
                .header("Origin", origin)
                .buildAsync(
                        URI.create("ws://127.0.0.1:" + port + "/ws/aircraft"),
                        new WebSocket.Listener() {
                            private final StringBuilder text = new StringBuilder();

                            @Override
                            public CompletionStage<?> onText(
                                    WebSocket webSocket, CharSequence data, boolean last) {
                                text.append(data);
                                if (last) {
                                    messages.add(Json.mapper().readTree(text.toString()));
                                    text.setLength(0);
                                }
                                webSocket.request(1);
                                return null;
                            }
                        })
                .join();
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
}
