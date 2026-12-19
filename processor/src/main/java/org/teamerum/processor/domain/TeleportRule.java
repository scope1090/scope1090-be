package org.teamerum.processor.domain;

import org.teamerum.common.geo.GeoUtil;
import org.teamerum.processor.domain.TrackContext.TeleportCandidate;

public final class TeleportRule {

    public enum Verdict {
        OK,
        SKIPPED,
        REJECTED,
        RESET
    }

    public record Check(Verdict verdict, int streak, TeleportCandidate candidate) {}

    private static final long MIN_DT_MS = 1000L;
    private static final double KM_PER_NM = 1.852;
    private static final double MS_PER_HOUR = 3_600_000.0;

    private final double maxImpliedSpeedKt;
    private final int consecutiveLimit;

    public TeleportRule(double maxImpliedSpeedKt, int consecutiveLimit) {
        if (Double.isNaN(maxImpliedSpeedKt) || maxImpliedSpeedKt <= 0) {
            throw new IllegalArgumentException(
                    "maxImpliedSpeedKt must be > 0: " + maxImpliedSpeedKt);
        }
        if (consecutiveLimit < 1) {
            throw new IllegalArgumentException(
                    "consecutiveLimit must be >= 1: " + consecutiveLimit);
        }
        this.maxImpliedSpeedKt = maxImpliedSpeedKt;
        this.consecutiveLimit = consecutiveLimit;
    }

    public Check check(TrackContext previous, double lat, double lon, long tsEventMs) {
        if (previous.lastLat() == null || previous.lastLon() == null) {
            return skipped(previous);
        }
        long dtMs = tsEventMs - previous.lastTsEventMs();
        if (dtMs < MIN_DT_MS) {
            return skipped(previous);
        }
        double km = GeoUtil.haversineKm(previous.lastLat(), previous.lastLon(), lat, lon);
        double impliedKt = km / KM_PER_NM / (dtMs / MS_PER_HOUR);
        if (!(impliedKt > maxImpliedSpeedKt)) {
            return new Check(Verdict.OK, 0, null);
        }
        int streak = previous.teleportStreak() + 1;
        if (streak >= consecutiveLimit) {
            return new Check(Verdict.RESET, 0, null);
        }
        return new Check(Verdict.REJECTED, streak, new TeleportCandidate(lat, lon, tsEventMs));
    }

    private static Check skipped(TrackContext previous) {
        return new Check(Verdict.SKIPPED, previous.teleportStreak(), previous.teleportCandidate());
    }
}
