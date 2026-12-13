package org.teamerum.common.model;

/** collector가 정규화해 aircraft.raw로 발행하는 위치 보고 (SPEC 6.1) */
public record AircraftReport(
        int schemaVersion,
        String icao24,
        String callsign,
        String registration,
        double lat,
        double lon,
        Integer altBaroFt,
        Integer altGeomFt,
        Double gsKt,
        Double trackDeg,
        Integer vrateFpm,
        Boolean onGround,
        String squawk,
        long tsEventMs,
        long tsIngestMs,
        String source,
        String sigType) {

    public static final int SCHEMA_VERSION = 1;
    public static final String SOURCE_ADSB_FI = "adsb_fi";
    public static final String SOURCE_ADSB_LOL = "adsb_lol";
    public static final String SOURCE_REPLAY = "replay";

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String icao24;
        private String callsign;
        private String registration;
        private Double lat;
        private Double lon;
        private Integer altBaroFt;
        private Integer altGeomFt;
        private Double gsKt;
        private Double trackDeg;
        private Integer vrateFpm;
        private Boolean onGround;
        private String squawk;
        private Long tsEventMs;
        private Long tsIngestMs;
        private String source;
        private String sigType;

        private Builder() {}

        public Builder icao24(String value) {
            this.icao24 = value;
            return this;
        }

        public Builder callsign(String value) {
            this.callsign = value;
            return this;
        }

        public Builder registration(String value) {
            this.registration = value;
            return this;
        }

        public Builder lat(double value) {
            this.lat = value;
            return this;
        }

        public Builder lon(double value) {
            this.lon = value;
            return this;
        }

        public Builder altBaroFt(Integer value) {
            this.altBaroFt = value;
            return this;
        }

        public Builder altGeomFt(Integer value) {
            this.altGeomFt = value;
            return this;
        }

        public Builder gsKt(Double value) {
            this.gsKt = value;
            return this;
        }

        public Builder trackDeg(Double value) {
            this.trackDeg = value;
            return this;
        }

        public Builder vrateFpm(Integer value) {
            this.vrateFpm = value;
            return this;
        }

        public Builder onGround(Boolean value) {
            this.onGround = value;
            return this;
        }

        public Builder squawk(String value) {
            this.squawk = value;
            return this;
        }

        public Builder tsEventMs(long value) {
            this.tsEventMs = value;
            return this;
        }

        public Builder tsIngestMs(long value) {
            this.tsIngestMs = value;
            return this;
        }

        public Builder source(String value) {
            this.source = value;
            return this;
        }

        public Builder sigType(String value) {
            this.sigType = value;
            return this;
        }

        public AircraftReport build() {
            return new AircraftReport(
                    SCHEMA_VERSION,
                    required(icao24, "icao24"),
                    callsign,
                    registration,
                    required(lat, "lat"),
                    required(lon, "lon"),
                    altBaroFt,
                    altGeomFt,
                    gsKt,
                    trackDeg,
                    vrateFpm,
                    onGround,
                    squawk,
                    required(tsEventMs, "tsEventMs"),
                    required(tsIngestMs, "tsIngestMs"),
                    required(source, "source"),
                    sigType);
        }

        private static <T> T required(T value, String name) {
            if (value == null) {
                throw new IllegalStateException("required field missing: " + name);
            }
            return value;
        }
    }
}
