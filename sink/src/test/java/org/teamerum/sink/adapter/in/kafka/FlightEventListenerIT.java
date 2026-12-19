package org.teamerum.sink.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;

import java.time.Duration;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftEvent;
import org.teamerum.common.model.EventType;
import org.teamerum.common.model.Topics;
import org.teamerum.sink.port.EventWriter;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
@SpringBootTest
@DirtiesContext
class FlightEventListenerIT {

    private static final long TS = 1_797_206_401_000L;

    @Container static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add(
                "sink.mysql.url",
                () ->
                        "jdbc:mysql://"
                                + MYSQL.getHost()
                                + ":"
                                + MYSQL.getMappedPort(3306)
                                + "/scope1090_data?rewriteBatchedStatements=true"
                                + "&connectionTimeZone=UTC");
        registry.add("sink.mysql.username", () -> "root");
        registry.add("sink.mysql.password", MYSQL::getPassword);
    }

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean EventWriter writer;

    @Test
    void 같은_입력을_두_번_넣어도_행_수가_같다() {
        send("71be01", TS);
        send("71be01", TS);
        send("71be01", TS + 1_000);
        send("71be01", TS);
        send("71be01", TS + 2_000);

        await(() -> rows("71be01") == 3);
    }

    @Test
    void 저장이_실패하면_성공할_때까지_재시도한다() {
        doThrow(new IllegalStateException("mysql down"))
                .doThrow(new IllegalStateException("mysql down"))
                .doCallRealMethod()
                .when(writer)
                .write(anyList());

        send("71be02", TS);

        await(() -> rows("71be02") == 1);
    }

    private void send(String icao24, long tsEventMs) {
        AircraftEvent event =
                AircraftEvent.of(
                        EventType.TAKEOFF,
                        icao24,
                        "KAL123",
                        tsEventMs,
                        37.5,
                        126.5,
                        "RKSI",
                        Map.of("airport_match_km", 3.2));
        kafka.send(Topics.EVENTS, icao24, Json.toJson(event)).join();
    }

    private int rows(String icao24) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM flight_events WHERE icao24 = ?", Integer.class, icao24);
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
