package org.teamerum.sink.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Phase;
import org.teamerum.common.model.Topics;
import org.teamerum.sink.port.TrackPointWriter;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
@SpringBootTest
@DirtiesContext
class TrackPointListenerIT {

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
    @Autowired KafkaListenerEndpointRegistry listeners;
    @MockitoSpyBean TrackPointWriter writer;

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

    @Test
    void 쌓인_메시지는_500건보다_크게_묶어_저장한다() {
        var container =
                listeners.getListenerContainers().stream()
                        .filter(c -> Topics.GROUP_SINK_MYSQL_CLEAN.equals(c.getGroupId()))
                        .findFirst()
                        .orElseThrow();
        container.stop();
        List<Integer> sizes = new CopyOnWriteArrayList<>();
        doAnswer(
                        invocation -> {
                            sizes.add(invocation.<List<?>>getArgument(0).size());
                            return invocation.callRealMethod();
                        })
                .when(writer)
                .write(anyList());
        IntStream.range(0, 1_500).forEach(i -> send("71be03", TS + i));

        container.start();

        await(() -> rows("71be03") == 1_500);
        assertThat(sizes).anyMatch(size -> size > 500);
    }

    private void send(String icao24, long tsEventMs) {
        AircraftState state =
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
                        tsEventMs,
                        tsEventMs + 100,
                        "adsb_fi",
                        null,
                        500,
                        Phase.CRUISE,
                        List.of(),
                        false);
        kafka.send(Topics.CLEAN, icao24, Json.toJson(state)).join();
    }

    private int rows(String icao24) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM track_points WHERE icao24 = ?", Integer.class, icao24);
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
