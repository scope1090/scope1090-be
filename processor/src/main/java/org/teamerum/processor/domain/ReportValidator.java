package org.teamerum.processor.domain;

import java.util.Optional;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.DlqReason;
import org.teamerum.common.model.Icao24;

public final class ReportValidator {

    private static final double NULL_ISLAND_LIMIT = 0.001;
    private static final int DETAIL_VALUE_MAX = 64;

    private final long futureSkewMs;

    public ReportValidator(long futureSkewMs) {
        if (futureSkewMs < 0) {
            throw new IllegalArgumentException("futureSkewMs must be >= 0: " + futureSkewMs);
        }
        this.futureSkewMs = futureSkewMs;
    }

    /** 통과하면 빈 값, 실패하면 먼저 걸린 사유와 실패한 값 return */
    public Optional<Rejection> validate(AircraftReport report) {
        if (!isValidIcao24(report.icao24())) {
            return reject(DlqReason.INVALID_ICAO24, "icao24=" + abbreviate(report.icao24()));
        }
        if (!isInRange(report.lat(), report.lon())) {
            return reject(DlqReason.LAT_LON_RANGE, "lat=" + report.lat() + " lon=" + report.lon());
        }
        if (isNullIsland(report.lat(), report.lon())) {
            return reject(DlqReason.NULL_ISLAND, "lat=" + report.lat() + " lon=" + report.lon());
        }
        if (report.tsEventMs() > report.tsIngestMs() + futureSkewMs) {
            return reject(
                    DlqReason.FUTURE_TIMESTAMP,
                    "ts_event_ms=" + report.tsEventMs() + " ts_ingest_ms=" + report.tsIngestMs());
        }
        return Optional.empty();
    }

    private static Optional<Rejection> reject(DlqReason reason, String detail) {
        return Optional.of(new Rejection(reason, detail));
    }

    // 임의 문자열이 길게 와도 DLQ가 커지지 않도록 자름
    private static String abbreviate(String value) {
        if (value == null) {
            return "null";
        }
        if (value.length() <= DETAIL_VALUE_MAX) {
            return value;
        }
        return value.substring(0, DETAIL_VALUE_MAX) + "…";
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
