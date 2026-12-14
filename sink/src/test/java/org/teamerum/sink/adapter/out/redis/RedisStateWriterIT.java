package org.teamerum.sink.adapter.out.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Phase;
import org.teamerum.common.model.StateFlag;
import org.teamerum.sink.port.StateChange;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class RedisStateWriterIT {

    private static final String ICAO = "71be01";
    private static final String KEY = "ac:" + ICAO;

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7").withExposedPorts(6379);

    static LettuceConnectionFactory factory;
    static StringRedisTemplate redis;
    static RedisStateWriter writer;

    @BeforeAll
    static void connect() {
        factory =
                new LettuceConnectionFactory(
                        new RedisStandaloneConfiguration(
                                REDIS.getHost(), REDIS.getMappedPort(6379)));
        factory.afterPropertiesSet();
        factory.start();
        redis = new StringRedisTemplate(factory);
        writer = new RedisStateWriter(redis);
    }

    @AfterAll
    static void disconnect() {
        factory.destroy();
    }

    @BeforeEach
    void flush() {
        redis.execute(
                connection -> {
                    connection.serverCommands().flushAll();
                    connection.scriptingCommands().scriptFlush();
                    return null;
                },
                true);
    }

    @Test
    void storesHashGeoAndSeen() {
        write(state(1_000, 37.5, "KAL001", 30_000));

        assertThat(hash())
                .containsEntry("icao24", ICAO)
                .containsEntry("callsign", "KAL001")
                .containsEntry("alt_baro_ft", "30000")
                .containsEntry("ts_event_ms", "1000")
                .containsEntry("on_ground", "false")
                .containsEntry("phase", "CRUISE")
                .containsEntry("flags", "ALT_SUSPECT,POS_RESET")
                .doesNotContainKey("registration");
        Point position = redis.opsForGeo().position("geo:aircraft", ICAO).getFirst();
        assertThat(position.getX()).isCloseTo(126.5, org.assertj.core.data.Offset.offset(0.001));
        assertThat(position.getY()).isCloseTo(37.5, org.assertj.core.data.Offset.offset(0.001));
        assertThat(seenScore()).isEqualTo(1_000d);
    }

    @Test
    void sameInputTwiceKeepsSameResult() {
        write(state(1_000, 37.5, "KAL001", 30_000));
        var first = hash();

        write(state(1_000, 37.5, "KAL001", 30_000));

        assertThat(hash()).isEqualTo(first);
        assertThat(redis.opsForZSet().zCard("seen:aircraft")).isEqualTo(1);
        assertThat(redis.opsForZSet().zCard("geo:aircraft")).isEqualTo(1);
    }

    @Test
    void ignoresOlderOrEqualTimestamp() {
        write(state(2_000, 37.5, "KAL001", 30_000));

        write(state(1_000, 33.0, "OLD", 100));
        write(state(2_000, 33.0, "SAME", 100));

        assertThat(hash()).containsEntry("callsign", "KAL001");
        assertThat(seenScore()).isEqualTo(2_000d);
    }

    @Test
    void newerStateDropsMissingFields() {
        write(state(1_000, 37.5, "KAL001", 30_000));

        write(state(2_000, 37.6, null, null));

        assertThat(hash())
                .containsEntry("ts_event_ms", "2000")
                .doesNotContainKeys("callsign", "alt_baro_ft");
    }

    @Test
    void leavesOutOfGeoRangeOnlyFromGeoIndex() {
        write(state(1_000, 84.0, "KAL001", 30_000));

        write(state(2_000, 86.0, "KAL001", 30_000));

        assertThat(redis.opsForZSet().score("geo:aircraft", ICAO)).isNull();
        assertThat(hash()).containsEntry("lat", "86.0");
        assertThat(seenScore()).isEqualTo(2_000d);
    }

    @Test
    void tombstoneRemovesAllThreeKeys() {
        write(state(1_000, 37.5, "KAL001", 30_000));

        writer.write(List.of(StateChange.remove(ICAO)));

        assertThat(redis.hasKey(KEY)).isFalse();
        assertThat(redis.opsForZSet().score("geo:aircraft", ICAO)).isNull();
        assertThat(seenScore()).isNull();
    }

    @Test
    void keepsUpsertAndTombstoneOrderInBatch() {
        writer.write(
                List.of(
                        StateChange.upsert(state(1_000, 37.5, "KAL001", 30_000)),
                        StateChange.remove(ICAO),
                        StateChange.upsert(state(500, 37.6, "NEW", 30_000))));

        assertThat(hash()).containsEntry("callsign", "NEW");
        assertThat(seenScore()).isEqualTo(500d);
    }

    @Test
    void storesEmptyFlagsAsEmptyString() {
        write(stateWithFlags(1_000, List.of()));

        assertThat(hash()).containsEntry("flags", "");
    }

    private static void write(AircraftState state) {
        writer.write(List.of(StateChange.upsert(state)));
    }

    private static java.util.Map<Object, Object> hash() {
        return redis.opsForHash().entries(KEY);
    }

    private static Double seenScore() {
        return redis.opsForZSet().score("seen:aircraft", ICAO);
    }

    private static AircraftState stateWithFlags(long tsEventMs, List<StateFlag> flags) {
        AircraftState base = state(tsEventMs, 37.5, "KAL001", 30_000);
        return new AircraftState(
                base.schemaVersion(),
                base.icao24(),
                base.callsign(),
                base.registration(),
                base.lat(),
                base.lon(),
                base.altBaroFt(),
                base.altGeomFt(),
                base.gsKt(),
                base.trackDeg(),
                base.vrateFpm(),
                base.onGround(),
                base.squawk(),
                base.tsEventMs(),
                base.tsIngestMs(),
                base.source(),
                base.sigType(),
                base.firstSeenMs(),
                base.phase(),
                flags,
                base.late());
    }

    private static AircraftState state(long tsEventMs, double lat, String callsign, Integer altFt) {
        return new AircraftState(
                1,
                ICAO,
                callsign,
                null,
                lat,
                126.5,
                altFt,
                null,
                450.5,
                90.0,
                0,
                false,
                "1200",
                tsEventMs,
                tsEventMs + 100,
                "adsb_fi",
                null,
                500,
                Phase.CRUISE,
                List.of(StateFlag.ALT_SUSPECT, StateFlag.POS_RESET),
                null);
    }
}
