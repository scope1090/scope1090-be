package org.teamerum.api.adapter.out.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.teamerum.api.port.AircraftStoreUnavailableException;
import org.teamerum.api.port.CorruptAircraftStateException;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class RedisAircraftAreaReaderIT {

    private static final Bbox KOREA = new Bbox(33, 124, 39, 132);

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
        try (var connection = factory.getConnection()) {
            connection.serverCommands().flushDb();
        }
        reader = new RedisAircraftReader(redis);
    }

    @AfterEach
    void tearDown() {
        factory.destroy();
    }

    @Test
    void 영역_안의_항공기를_복원하고_먼_항공기는_읽지_않는다() {
        put("71be01", 37.5, 126.5);
        put("71be02", 35.1, 129.0);
        put("71be03", 1.35, 103.9);

        assertThat(reader.findIn(KOREA))
                .extracting(AircraftState::icao24)
                .containsExactlyInAnyOrder("71be01", "71be02");
    }

    @Test
    void bbox의_네_모서리_근처도_후보에_들어간다() {
        put("71be01", 33.001, 124.001);
        put("71be02", 33.001, 131.999);
        put("71be03", 38.999, 124.001);
        put("71be04", 38.999, 131.999);

        assertThat(reader.findIn(KOREA)).hasSize(4);
    }

    @Test
    void 날짜변경선_양쪽을_합친다() {
        put("71be01", 15, 175);
        put("71be02", 15, -165);
        put("71be03", 15, 0);

        assertThat(reader.findIn(new Bbox(10, 170, 20, -160)))
                .extracting(AircraftState::icao24)
                .containsExactlyInAnyOrder("71be01", "71be02");
    }

    @Test
    void 전_세계_bbox에서도_빠지지_않는다() {
        put("71be01", 0, 0);
        put("71be02", 80, 179);
        put("71be03", -80, -179);
        put("71be04", 60, -120);
        put("71be05", -45, 90);
        put("71be06", 10, -90);

        assertThat(reader.findIn(new Bbox(-90, -180, 90, 180))).hasSize(6);
    }

    @Test
    void 인덱스가_비어_있으면_빈_목록이다() {
        assertThat(reader.findIn(KOREA)).isEmpty();
    }

    @Test
    void 조회_사이에_해시가_지워진_항공기는_제외하고_실패로_세지_않는다() {
        redis.opsForGeo().add("geo:aircraft", new Point(126.5, 37.5), "71be01");

        assertThat(reader.findIn(KOREA)).isEmpty();
    }

    @Test
    void 일부만_복원할_수_없으면_나머지를_반환한다() {
        put("71be01", 37.5, 126.5);
        put("71be02", 36.5, 127.5);
        redis.opsForHash().delete("ac:71be02", "lat");

        assertThat(reader.findIn(KOREA))
                .extracting(AircraftState::icao24)
                .containsExactly("71be01");
    }

    @Test
    void 전부_복원할_수_없으면_복원_실패다() {
        put("71be01", 37.5, 126.5);
        put("71be02", 36.5, 127.5);
        redis.opsForHash().put("ac:71be01", "ts_event_ms", "soon");
        redis.opsForHash().delete("ac:71be02", "lat");

        assertThatThrownBy(() -> reader.findIn(KOREA))
                .isInstanceOf(CorruptAircraftStateException.class);
    }

    @Test
    void 지워진_항공기와_깨진_항공기만_있으면_복원_실패다() {
        redis.opsForGeo().add("geo:aircraft", new Point(126.5, 37.5), "71be01");
        put("71be02", 36.5, 127.5);
        redis.opsForHash().delete("ac:71be02", "lat");

        assertThatThrownBy(() -> reader.findIn(KOREA))
                .isInstanceOf(CorruptAircraftStateException.class);
    }

    @Test
    void 해시가_아닌_키가_섞여도_나머지를_반환한다() {
        put("71be01", 37.5, 126.5);
        put("71be02", 36.5, 127.5);
        redis.delete("ac:71be02");
        redis.opsForValue().set("ac:71be02", "oops");

        assertThat(reader.findIn(KOREA))
                .extracting(AircraftState::icao24)
                .containsExactly("71be01");
    }

    @Test
    void 전부_해시가_아닌_키면_복원_실패다() {
        put("71be01", 37.5, 126.5);
        redis.delete("ac:71be01");
        redis.opsForValue().set("ac:71be01", "oops");

        assertThatThrownBy(() -> reader.findIn(KOREA))
                .isInstanceOf(CorruptAircraftStateException.class);
    }

    @Test
    void Redis에_연결할_수_없으면_조회_불가다() {
        var unreachable = factory("127.0.0.1", 1);
        try {
            var broken = new RedisAircraftReader(new StringRedisTemplate(unreachable));
            assertThatThrownBy(() -> broken.findIn(KOREA))
                    .isInstanceOf(AircraftStoreUnavailableException.class);
        } finally {
            unreachable.destroy();
        }
    }

    private void put(String icao24, double lat, double lon) {
        redis.opsForGeo().add("geo:aircraft", new Point(lon, lat), icao24);
        redis.opsForHash()
                .putAll(
                        "ac:" + icao24,
                        Map.of(
                                "schema_version", "1",
                                "icao24", icao24,
                                "lat", String.valueOf(lat),
                                "lon", String.valueOf(lon),
                                "ts_event_ms", "1000",
                                "ts_ingest_ms", "1100",
                                "source", "adsb_fi",
                                "first_seen_ms", "500",
                                "phase", "CRUISE",
                                "flags", ""));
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
}
