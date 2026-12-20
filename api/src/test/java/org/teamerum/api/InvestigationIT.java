package org.teamerum.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.teamerum.api.agent.llm.ContentBlock;
import org.teamerum.api.agent.llm.LlmClient;
import org.teamerum.api.agent.llm.LlmRequest;
import org.teamerum.api.agent.llm.LlmResponse;
import org.teamerum.api.agent.llm.StopReason;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftEvent;
import org.teamerum.common.model.EventType;
import org.teamerum.common.model.Topics;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class InvestigationIT {

    private static final String FINAL_ANSWER =
            """
            {"answer":"조사 결과 특이 사항을 확인하지 못했습니다.","claims":[],\
            "facts_as_of_stream_ms":null,"confidence_note":"통합 테스트용 가짜 응답"}\
            """;

    @Container static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        try (var admin = Admin.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()))) {
            admin.createTopics(
                            List.of(
                                    new NewTopic(Topics.EVENTS, 1, (short) 1),
                                    new NewTopic(Topics.STATE, 1, (short) 1)))
                    .all()
                    .get();
        }
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add(
                "api.mysql.url",
                () ->
                        "jdbc:mysql://"
                                + MYSQL.getHost()
                                + ":"
                                + MYSQL.getMappedPort(3306)
                                + "/scope1090_data?connectionTimeZone=UTC");
        registry.add("api.mysql.username", () -> "root");
        registry.add("api.mysql.password", MYSQL::getPassword);
        registry.add("agent.enabled", () -> "true");
        registry.add("agent.api-key", () -> "test-key");
        registry.add("agent.model", () -> "fake-model");
        registry.add("agent.investigator.save-retry-delay-ms", () -> "100");
    }

    @MockitoBean LlmClient llm;
    @MockitoBean LiveIndex index;
    @Autowired JdbcTemplate jdbc;

    private final AtomicInteger llmCalls = new AtomicInteger();

    @BeforeEach
    void fakes() {
        when(index.ready()).thenReturn(true);
        when(index.streamNowMs()).thenReturn(System.currentTimeMillis());
        when(llm.complete(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> respond(invocation.getArgument(0)));
    }

    @Test
    void 이벤트를_조사해_저장하고_쿨다운과_오래된_이벤트는_건너뛴다() {
        long now = System.currentTimeMillis();
        var first = event("71be01", now - 1_000);
        var cooled = event("71be01", now - 500);
        var stale = event("71be02", now - 3_600_000);
        var other = event("71be03", now - 200);
        for (var event : List.of(first, cooled, stale, other)) {
            insertEvent(event);
        }

        send(first, now);
        send(cooled, now);
        send(stale, now - 3_600_000);
        send(other, now);

        await(() -> count(other.eventId()) == 1);

        assertThat(count(first.eventId())).isEqualTo(1);
        assertThat(count(cooled.eventId())).isZero();
        assertThat(count(stale.eventId())).isZero();
        assertThat(status(first.eventId())).isEqualTo("OK");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT summary FROM event_analyses WHERE event_id = ?",
                                String.class,
                                first.eventId()))
                .contains("특이 사항을 확인하지 못했습니다");
        assertThat(llmCalls.get()).isEqualTo(4);
    }

    @Test
    void 저장된_이벤트가_없으면_재시도_후_포기하고_다음_이벤트를_처리한다() {
        long now = System.currentTimeMillis();
        var missing = event("71be11", now - 1_000);
        var next = event("71be12", now - 500);
        insertEvent(next);

        send(missing, now);
        send(next, now);

        await(() -> count(next.eventId()) == 1);

        assertThat(count(missing.eventId())).isZero();
    }

    private LlmResponse respond(LlmRequest request) {
        llmCalls.incrementAndGet();
        boolean hasToolResult =
                request.messages().stream()
                        .flatMap(message -> message.content().stream())
                        .anyMatch(ContentBlock.ToolResultBlock.class::isInstance);
        long now = System.currentTimeMillis();
        if (!hasToolResult) {
            return new LlmResponse(
                    List.of(
                            new ContentBlock.ToolUse(
                                    "toolu_1",
                                    "get_events",
                                    Map.of("from_ms", now - 600_000, "to_ms", now + 600_000))),
                    StopReason.TOOL_USE,
                    new Usage(100, 20));
        }
        return new LlmResponse(
                List.of(new ContentBlock.Text(FINAL_ANSWER)),
                StopReason.END_TURN,
                new Usage(150, 40));
    }

    private static AircraftEvent event(String icao24, long tsEventMs) {
        return AircraftEvent.of(
                EventType.EMERGENCY_SQUAWK,
                icao24,
                "KAL123",
                tsEventMs,
                37.5,
                126.5,
                null,
                Map.of("squawk", "7700"));
    }

    private void insertEvent(AircraftEvent event) {
        jdbc.update(
                "INSERT INTO flight_events (event_id, type, icao24, callsign, ts_event_ms, lat, lon)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?)",
                event.eventId(),
                event.type().name(),
                event.icao24(),
                event.callsign(),
                event.tsEventMs(),
                event.lat(),
                event.lon());
    }

    private int count(String eventId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM event_analyses WHERE event_id = ?", Integer.class, eventId);
    }

    private String status(String eventId) {
        return jdbc.queryForObject(
                "SELECT status FROM event_analyses WHERE event_id = ?", String.class, eventId);
    }

    private static void send(AircraftEvent event, long emitWallMs) {
        try (var producer =
                new KafkaProducer<>(
                        Map.<String, Object>of("bootstrap.servers", KAFKA.getBootstrapServers()),
                        new StringSerializer(),
                        new StringSerializer())) {
            var record = new ProducerRecord<>(Topics.EVENTS, event.icao24(), Json.toJson(event));
            record.headers()
                    .add(new RecordHeader("emit_wall_ms", Long.toString(emitWallMs).getBytes()));
            producer.send(record);
            producer.flush();
        }
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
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
