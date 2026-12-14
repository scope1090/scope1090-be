package org.teamerum.processor.topology;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.teamerum.processor.domain.TrackContext;
import org.teamerum.processor.domain.TrackContext.TeleportCandidate;

class TrackContextCodecTest {

    private static TrackContext full() {
        return TrackContext.builder()
                .lastTsEventMs(1_700_000_000_000L)
                .lastLat(37.5)
                .lastLon(127.0)
                .lastOnGround(false)
                .lastSeenStreamMs(1_700_000_001_000L)
                .firstSeenMs(1_699_999_000_000L)
                .teleportStreak(2)
                .teleportCandidate(new TeleportCandidate(10.0, 20.0, 1_700_000_002_000L))
                .inAirportIcao("RKSI")
                .squawk("7700")
                .rapidDescentActive(true)
                .signalLostEmitted(true)
                .tombstoneEmitted(true)
                .lastCallsign("KAL123")
                .lastCallsignTsMs(1_699_999_900_000L)
                .lastRegistration("HL1234")
                .build();
    }

    private static byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void 모든_필드가_저장_후_복원해도_같다() {
        TrackContext original = full();

        TrackContext restored =
                TrackContextCodec.deserialize(TrackContextCodec.serialize(original));

        assertThat(restored).isEqualTo(original);
    }

    @Test
    void 기본값과_null_필드도_저장_후_복원해도_같다() {
        TrackContext original = TrackContext.builder().firstSeenMs(1L).build();

        TrackContext restored =
                TrackContextCodec.deserialize(TrackContextCodec.serialize(original));

        assertThat(restored).isEqualTo(original);
        assertThat(restored.teleportCandidate()).isNull();
        assertThat(restored.lastCallsign()).isNull();
    }

    @Test
    void 저장_형식의_키는_snake_case이고_null은_생략한다() {
        String json =
                new String(
                        TrackContextCodec.serialize(
                                TrackContext.builder()
                                        .lastTsEventMs(5L)
                                        .tombstoneEmitted(true)
                                        .build()),
                        StandardCharsets.UTF_8);

        assertThat(json).contains("\"last_ts_event_ms\":5");
        assertThat(json).contains("\"tombstone_emitted\":true");
        assertThat(json).doesNotContain("last_callsign");
    }

    @Test
    void 모르는_필드가_있어도_읽는다() {
        TrackContext restored =
                TrackContextCodec.deserialize(
                        bytes("{\"last_ts_event_ms\":5,\"field_from_the_future\":\"x\"}"));

        assertThat(restored.lastTsEventMs()).isEqualTo(5L);
    }

    @Test
    void 필드가_일부_없으면_기본값으로_읽는다() {
        // tombstone_emitted가 생기기 전에 저장된 값을 가정
        TrackContext restored =
                TrackContextCodec.deserialize(
                        bytes(
                                "{\"last_ts_event_ms\":5,\"first_seen_ms\":3,"
                                        + "\"signal_lost_emitted\":true,\"last_callsign\":\"KAL1\"}"));

        assertThat(restored.lastTsEventMs()).isEqualTo(5L);
        assertThat(restored.firstSeenMs()).isEqualTo(3L);
        assertThat(restored.signalLostEmitted()).isTrue();
        assertThat(restored.lastCallsign()).isEqualTo("KAL1");
        assertThat(restored.tombstoneEmitted()).isFalse();
        assertThat(restored.lastCallsignTsMs()).isNull();
        assertThat(restored.teleportStreak()).isZero();
        assertThat(restored.teleportCandidate()).isNull();
    }

    @Test
    void 빈_객체는_기본값_상태로_읽는다() {
        assertThat(TrackContextCodec.deserialize(bytes("{}")))
                .isEqualTo(TrackContext.builder().build());
    }

    @Test
    void null은_양방향으로_null이다() {
        assertThat(TrackContextCodec.serialize(null)).isNull();
        assertThat(TrackContextCodec.deserialize(null)).isNull();
    }

    @Test
    void 읽을_수_없는_바이트면_예외를_던진다() {
        assertThatThrownBy(() -> TrackContextCodec.deserialize(bytes("not json")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> TrackContextCodec.deserialize(new byte[0]))
                .isInstanceOf(IllegalStateException.class);
    }
}
