package org.teamerum.api.adapter.out.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.teamerum.api.port.AircraftStoreUnavailableException;
import org.teamerum.api.port.CorruptAircraftStateException;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Phase;
import org.teamerum.common.model.StateFlag;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class RedisAircraftReaderIT {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7").withExposedPorts(6379);

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private RedisAircraftReader reader;

    @BeforeEach
    void setUp() {
        factory = factory(REDIS.getHost(), REDIS.getMappedPort(6379));
        redis = new StringRedisTemplate(factory);
        redis.delete("ac:71be12");
        reader = new RedisAircraftReader(redis);
    }

    @AfterEach
    void tearDown() {
        factory.destroy();
    }

    @Test
    void 모든_필드를_타입으로_복원한다() {
        var fields = minimal();
        fields.putAll(
                Map.ofEntries(
                        Map.entry("callsign", "KAL123"),
                        Map.entry("registration", "HL1234"),
                        Map.entry("alt_baro_ft", "12000"),
                        Map.entry("alt_geom_ft", "12300"),
                        Map.entry("gs_kt", "280.5"),
                        Map.entry("track_deg", "91.2"),
                        Map.entry("vrate_fpm", "-800"),
                        Map.entry("on_ground", "false"),
                        Map.entry("squawk", "0123"),
                        Map.entry("sig_type", "adsb_icao"),
                        Map.entry("late", "false"),
                        Map.entry("flags", "ALT_SUSPECT,POS_RESET")));
        put(fields);

        assertThat(reader.find("71be12"))
                .contains(
                        new AircraftState(
                                1,
                                "71be12",
                                "KAL123",
                                "HL1234",
                                37.46,
                                126.44,
                                12000,
                                12300,
                                280.5,
                                91.2,
                                -800,
                                false,
                                "0123",
                                1000,
                                1100,
                                "adsb_fi",
                                "adsb_icao",
                                500,
                                Phase.DESCENT,
                                List.of(StateFlag.ALT_SUSPECT, StateFlag.POS_RESET),
                                false));
    }

    @Test
    void 선택_필드가_없으면_null이고_빈_flags는_빈_목록이다() {
        put(minimal());

        assertThat(reader.find("71be12"))
                .contains(
                        new AircraftState(
                                1,
                                "71be12",
                                null,
                                null,
                                37.46,
                                126.44,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                1000,
                                1100,
                                "adsb_fi",
                                null,
                                500,
                                Phase.DESCENT,
                                List.of(),
                                null));
    }

    @Test
    void 키가_없으면_빈_값이다() {
        assertThat(reader.find("71be12")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "schema_version",
                "icao24",
                "lat",
                "lon",
                "ts_event_ms",
                "ts_ingest_ms",
                "first_seen_ms"
            })
    void 필수_필드가_없으면_기본값으로_채우지_않고_복원_실패다(String field) {
        var fields = minimal();
        fields.remove(field);
        put(fields);

        assertThatThrownBy(() -> reader.find("71be12"))
                .isInstanceOf(CorruptAircraftStateException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "lat, abc",
        "lat, ''",
        "ts_event_ms, soon",
        "flags, NO_SUCH_FLAG",
        "phase, NO_SUCH_PHASE",
        "icao24, 71be99"
    })
    void 값이_잘못되면_복원_실패다(String field, String value) {
        var fields = minimal();
        fields.put(field, value);
        put(fields);

        assertThatThrownBy(() -> reader.find("71be12"))
                .isInstanceOf(CorruptAircraftStateException.class);
    }

    @Test
    void Redis에_연결할_수_없으면_조회_불가다() {
        var unreachable = factory("127.0.0.1", 1);
        try {
            var broken = new RedisAircraftReader(new StringRedisTemplate(unreachable));
            assertThatThrownBy(() -> broken.find("71be12"))
                    .isInstanceOf(AircraftStoreUnavailableException.class);
        } finally {
            unreachable.destroy();
        }
    }

    private static LettuceConnectionFactory factory(String host, int port) {
        var factory =
                new LettuceConnectionFactory(
                        new RedisStandaloneConfiguration(host, port),
                        LettuceClientConfiguration.builder()
                                .commandTimeout(Duration.ofSeconds(2))
                                .build());
        factory.afterPropertiesSet();
        factory.start();
        return factory;
    }

    private void put(Map<String, String> fields) {
        redis.opsForHash().putAll("ac:71be12", fields);
    }

    private static Map<String, String> minimal() {
        return new HashMap<>(
                Map.of(
                        "schema_version", "1",
                        "icao24", "71be12",
                        "lat", "37.46",
                        "lon", "126.44",
                        "ts_event_ms", "1000",
                        "ts_ingest_ms", "1100",
                        "source", "adsb_fi",
                        "first_seen_ms", "500",
                        "phase", "DESCENT",
                        "flags", ""));
    }
}
