package org.teamerum.processor.domain;

import java.util.Optional;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.DlqReason;
import org.teamerum.common.model.Icao24;

public final class ReportValidator {

    private static final double NULL_ISLAND_LIMIT = 0.001;

    private final long futureSkewMs;

    public ReportValidator(long futureSkewMs) {
        if (futureSkewMs < 0) {
            throw new IllegalArgumentException("futureSkewMs must be >= 0: " + futureSkewMs);
        }
        this.futureSkewMs = futureSkewMs;
    }

    /** 통과하면 빈 값, 실패하면 먼저 걸린 사유 return */
    public Optional<DlqReason> validate(AircraftReport report) {
        if (!isValidIcao24(report.icao24())) {
            return Optional.of(DlqReason.INVALID_ICAO24);
        }
        if (!isInRange(report.lat(), report.lon())) {
            return Optional.of(DlqReason.LAT_LON_RANGE);
        }
        if (isNullIsland(report.lat(), report.lon())) {
            return Optional.of(DlqReason.NULL_ISLAND);
        }
        if (report.tsEventMs() > report.tsIngestMs() + futureSkewMs) {
            return Optional.of(DlqReason.FUTURE_TIMESTAMP);
        }
        return Optional.empty();
    }

    private static boolean isValidIcao24(String value) {
        try {
            new Icao24(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // NaN은 비교가 모두 false
    private static boolean isInRange(double lat, double lon) {
        return lat >= -90.0 && lat <= 90.0 && lon >= -180.0 && lon <= 180.0;
    }

    private static boolean isNullIsland(double lat, double lon) {
        return Math.abs(lat) < NULL_ISLAND_LIMIT && Math.abs(lon) < NULL_ISLAND_LIMIT;
    }
}
