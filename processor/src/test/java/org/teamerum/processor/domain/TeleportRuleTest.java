package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.teamerum.common.geo.GeoUtil;
import org.teamerum.processor.domain.TeleportRule.Check;
import org.teamerum.processor.domain.TeleportRule.Verdict;
import org.teamerum.processor.domain.TrackContext.TeleportCandidate;

class TeleportRuleTest {

    private static final long T0 = 1_700_000_000_000L;
    private static final double LAT = 37.5;
    private static final double LON = 127.0;

    private final TeleportRule rule = new TeleportRule(1800.0, 3);

    private static TrackContext.Builder previous() {
        return TrackContext.builder().lastTsEventMs(T0).lastLat(LAT).lastLon(LON);
    }

    @Test
    void 직전_위치가_없으면_검사하지_않고_streak를_유지한다() {
        TrackContext ctx = TrackContext.builder().lastTsEventMs(T0).teleportStreak(2).build();

        Check check = rule.check(ctx, 38.5, LON, T0 + 60_000);

        assertThat(check.verdict()).isEqualTo(Verdict.SKIPPED);
        assertThat(check.streak()).isEqualTo(2);
    }

    @Test
    void 시간차가_1초_미만이면_검사하지_않고_streak와_후보를_유지한다() {
        TeleportCandidate candidate = new TeleportCandidate(38.0, LON, T0 - 5000);
        TrackContext ctx = previous().teleportStreak(1).teleportCandidate(candidate).build();

        Check check = rule.check(ctx, 38.5, LON, T0 + 999);

        assertThat(check.verdict()).isEqualTo(Verdict.SKIPPED);
        assertThat(check.streak()).isEqualTo(1);
        assertThat(check.candidate()).isEqualTo(candidate);
    }

    @Test
    void 시간차가_정확히_1초이면_검사한다() {
        Check check = rule.check(previous().build(), LAT + 0.01, LON, T0 + 1000);

        assertThat(check.verdict()).isEqualTo(Verdict.REJECTED);
    }

    @Test
    void 한도_이하_속도는_OK이고_streak와_후보를_지운다() {
        Check check = rule.check(previous().build(), LAT + 0.1, LON, T0 + 60_000);

        assertThat(check.verdict()).isEqualTo(Verdict.OK);
        assertThat(check.streak()).isZero();
        assertThat(check.candidate()).isNull();
    }

    @Test
    void 정상_점이_오면_쌓인_streak가_0으로_돌아간다() {
        TrackContext ctx =
                previous()
                        .teleportStreak(2)
                        .teleportCandidate(new TeleportCandidate(38.5, LON, T0 - 1000))
                        .build();

        Check check = rule.check(ctx, LAT + 0.1, LON, T0 + 60_000);

        assertThat(check.verdict()).isEqualTo(Verdict.OK);
        assertThat(check.streak()).isZero();
        assertThat(check.candidate()).isNull();
    }

    @Test
    void 한도_초과_첫_점은_REJECTED이고_streak_1과_후보를_남긴다() {
        Check check = rule.check(previous().build(), 38.5, LON, T0 + 60_000);

        assertThat(check.verdict()).isEqualTo(Verdict.REJECTED);
        assertThat(check.streak()).isEqualTo(1);
        assertThat(check.candidate()).isEqualTo(new TeleportCandidate(38.5, LON, T0 + 60_000));
    }

    @Test
    void 연속으로_초과하면_streak가_1씩_늘고_limit_미만이면_REJECTED다() {
        TrackContext ctx = previous().teleportStreak(1).build();

        Check check = rule.check(ctx, 38.5, LON, T0 + 60_000);

        assertThat(check.verdict()).isEqualTo(Verdict.REJECTED);
        assertThat(check.streak()).isEqualTo(2);
    }

    @Test
    void streak가_limit에_도달하면_RESET이고_streak와_후보를_지운다() {
        TrackContext ctx =
                previous()
                        .teleportStreak(2)
                        .teleportCandidate(new TeleportCandidate(38.4, LON, T0 - 1000))
                        .build();

        Check check = rule.check(ctx, 38.5, LON, T0 + 60_000);

        assertThat(check.verdict()).isEqualTo(Verdict.RESET);
        assertThat(check.streak()).isZero();
        assertThat(check.candidate()).isNull();
    }

    @Test
    void limit이_1이면_첫_초과_점에서_바로_RESET이다() {
        TeleportRule strict = new TeleportRule(1800.0, 1);

        Check check = strict.check(previous().build(), 38.5, LON, T0 + 60_000);

        assertThat(check.verdict()).isEqualTo(Verdict.RESET);
    }

    @Test
    void 속도가_한도와_같으면_OK이고_조금만_넘으면_REJECTED다() {
        long dtMs = 60_000L;
        double km = GeoUtil.haversineKm(LAT, LON, LAT + 0.5, LON);
        double impliedKt = km / 1.852 / (dtMs / 3_600_000.0);
        TrackContext ctx = previous().build();

        Check atLimit =
                new TeleportRule(impliedKt * 1.0001, 3).check(ctx, LAT + 0.5, LON, T0 + dtMs);
        Check overLimit =
                new TeleportRule(impliedKt * 0.9999, 3).check(ctx, LAT + 0.5, LON, T0 + dtMs);

        assertThat(atLimit.verdict()).isEqualTo(Verdict.OK);
        assertThat(overLimit.verdict()).isEqualTo(Verdict.REJECTED);
    }

    @Test
    void 속도는_노트_단위로_계산한다() {
        long dtMs = 3_600_000L;
        double oneDegreeKm = GeoUtil.haversineKm(LAT, LON, LAT + 1.0, LON);
        double ktForOneDegreePerHour = oneDegreeKm / 1.852;

        Check below =
                new TeleportRule(ktForOneDegreePerHour + 1.0, 3)
                        .check(previous().build(), LAT + 1.0, LON, T0 + dtMs);
        Check above =
                new TeleportRule(ktForOneDegreePerHour - 1.0, 3)
                        .check(previous().build(), LAT + 1.0, LON, T0 + dtMs);

        assertThat(below.verdict()).isEqualTo(Verdict.OK);
        assertThat(above.verdict()).isEqualTo(Verdict.REJECTED);
    }

    @Test
    void 속도_한도와_limit이_잘못되면_거부한다() {
        assertThatThrownBy(() -> new TeleportRule(0.0, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeleportRule(-1.0, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeleportRule(Double.NaN, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TeleportRule(1800.0, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
