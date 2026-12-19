package org.teamerum.collector.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftReport;

@ConfigurationProperties(prefix = "collector")
public record CollectorProperties(String source, Bbox bbox, Adsb adsb) {

    /** 발행할 수 있는 source 값. opensky는 어댑터가 없어 제외한다(D17). */
    private static final List<String> SOURCES =
            List.of(
                    AircraftReport.SOURCE_ADSB_FI,
                    AircraftReport.SOURCE_ADSB_LOL,
                    AircraftReport.SOURCE_REPLAY);

    public CollectorProperties {
        if (source == null || source.isBlank()) {
            source = AircraftReport.SOURCE_ADSB_FI;
        }
        if (!SOURCES.contains(source)) {
            throw new IllegalArgumentException(
                    "collector.source must be one of " + SOURCES + " but was " + source);
        }
        if (bbox == null) {
            throw new IllegalArgumentException("collector.bbox is required");
        }
        if (adsb == null) {
            throw new IllegalArgumentException("collector.adsb is required");
        }
    }

    public record Adsb(
            String baseUrl,
            long pollIntervalMs,
            long callGapMs,
            long rateLimitBackoffMs,
            long rateLimitMaxMs,
            long connectTimeoutMs,
            long readTimeoutMs,
            List<Circle> circles) {

        public Adsb {
            if (baseUrl == null || baseUrl.isBlank()) {
                throw new IllegalArgumentException("collector.adsb.base-url is required");
            }
            if (circles == null || circles.isEmpty()) {
                throw new IllegalArgumentException("collector.adsb.circles must not be empty");
            }
            if (pollIntervalMs <= 0) {
                throw new IllegalArgumentException("poll-interval-ms must be positive");
            }
            if (callGapMs < 1000) {
                throw new IllegalArgumentException(
                        "call-gap-ms must be >= 1000 (source limit 1 req/s)");
            }
            if (rateLimitBackoffMs <= 0 || rateLimitMaxMs < rateLimitBackoffMs) {
                throw new IllegalArgumentException(
                        "rate-limit-backoff-ms must be positive and <= rate-limit-max-ms");
            }
            if (connectTimeoutMs <= 0 || readTimeoutMs <= 0) {
                throw new IllegalArgumentException("timeouts must be positive");
            }
            circles = List.copyOf(circles);
        }
    }

    public record Circle(double lat, double lon, int nm) {

        public Circle {
            if (lat < -90 || lat > 90 || lon < -180 || lon > 180) {
                throw new IllegalArgumentException("invalid circle center: " + lat + "," + lon);
            }
            if (nm < 1 || nm > 250) {
                throw new IllegalArgumentException("nm must be 1..250 but was " + nm);
            }
        }
    }
}
