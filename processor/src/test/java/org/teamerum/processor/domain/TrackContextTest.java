package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.teamerum.processor.domain.TrackContext.TeleportCandidate;

class TrackContextTest {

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

    @Test
    void 기본값은_숫자_0_불리언_false_선택_필드_null이다() {
        TrackContext ctx = TrackContext.builder().build();

        assertThat(ctx.lastTsEventMs()).isZero();
        assertThat(ctx.lastSeenStreamMs()).isZero();
        assertThat(ctx.firstSeenMs()).isZero();
        assertThat(ctx.teleportStreak()).isZero();
        assertThat(ctx.rapidDescentActive()).isFalse();
        assertThat(ctx.signalLostEmitted()).isFalse();
        assertThat(ctx.tombstoneEmitted()).isFalse();
        assertThat(ctx.lastLat()).isNull();
        assertThat(ctx.lastLon()).isNull();
        assertThat(ctx.lastOnGround()).isNull();
        assertThat(ctx.teleportCandidate()).isNull();
        assertThat(ctx.inAirportIcao()).isNull();
        assertThat(ctx.squawk()).isNull();
        assertThat(ctx.lastCallsign()).isNull();
        assertThat(ctx.lastCallsignTsMs()).isNull();
        assertThat(ctx.lastRegistration()).isNull();
    }

    @Test
    void 모든_필드가_설정한_값으로_들어간다() {
        TrackContext ctx = full();

        assertThat(ctx.lastTsEventMs()).isEqualTo(1_700_000_000_000L);
        assertThat(ctx.lastLat()).isEqualTo(37.5);
        assertThat(ctx.lastLon()).isEqualTo(127.0);
        assertThat(ctx.lastOnGround()).isFalse();
        assertThat(ctx.lastSeenStreamMs()).isEqualTo(1_700_000_001_000L);
        assertThat(ctx.firstSeenMs()).isEqualTo(1_699_999_000_000L);
        assertThat(ctx.teleportStreak()).isEqualTo(2);
        assertThat(ctx.teleportCandidate())
                .isEqualTo(new TeleportCandidate(10.0, 20.0, 1_700_000_002_000L));
        assertThat(ctx.inAirportIcao()).isEqualTo("RKSI");
        assertThat(ctx.squawk()).isEqualTo("7700");
        assertThat(ctx.rapidDescentActive()).isTrue();
        assertThat(ctx.signalLostEmitted()).isTrue();
        assertThat(ctx.tombstoneEmitted()).isTrue();
        assertThat(ctx.lastCallsign()).isEqualTo("KAL123");
        assertThat(ctx.lastCallsignTsMs()).isEqualTo(1_699_999_900_000L);
        assertThat(ctx.lastRegistration()).isEqualTo("HL1234");
    }

    @Test
    void toBuilder는_모든_값을_복사하고_바꾼_필드만_달라진다() {
        TrackContext original = full();

        TrackContext copy = original.toBuilder().build();
        TrackContext changed =
                original.toBuilder().tombstoneEmitted(false).signalLostEmitted(false).build();

        assertThat(copy).isEqualTo(original);
        assertThat(changed.tombstoneEmitted()).isFalse();
        assertThat(changed.signalLostEmitted()).isFalse();
        assertThat(changed.lastCallsign()).isEqualTo("KAL123");
        assertThat(changed.teleportCandidate()).isEqualTo(original.teleportCandidate());
    }

    @Test
    void 바꾼_뒤에도_원본은_그대로다() {
        TrackContext original = full();

        original.toBuilder().tombstoneEmitted(false).lastCallsign(null).build();

        assertThat(original.tombstoneEmitted()).isTrue();
        assertThat(original.lastCallsign()).isEqualTo("KAL123");
    }

    @Test
    void 순간이동_연속_횟수가_음수면_거부한다() {
        assertThatThrownBy(() -> TrackContext.builder().teleportStreak(-1).build())
                .isInstanceOf(IllegalArgumentException.class);
    }
}
