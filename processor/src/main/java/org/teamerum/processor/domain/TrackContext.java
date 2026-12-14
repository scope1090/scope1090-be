package org.teamerum.processor.domain;

public record TrackContext(
        long lastTsEventMs,
        Double lastLat,
        Double lastLon,
        Boolean lastOnGround,
        long lastSeenStreamMs,
        long firstSeenMs,
        int teleportStreak,
        TeleportCandidate teleportCandidate,
        String inAirportIcao,
        String squawk,
        boolean rapidDescentActive,
        boolean signalLostEmitted,
        boolean tombstoneEmitted,
        String lastCallsign,
        Long lastCallsignTsMs,
        String lastRegistration) {

    public TrackContext {
        if (teleportStreak < 0) {
            throw new IllegalArgumentException("teleportStreak must be >= 0: " + teleportStreak);
        }
    }

    /** 순간이동으로 의심되어 보류 중인 점 */
    public record TeleportCandidate(double lat, double lon, long tsEventMs) {}

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    public static final class Builder {
        private long lastTsEventMs;
        private Double lastLat;
        private Double lastLon;
        private Boolean lastOnGround;
        private long lastSeenStreamMs;
        private long firstSeenMs;
        private int teleportStreak;
        private TeleportCandidate teleportCandidate;
        private String inAirportIcao;
        private String squawk;
        private boolean rapidDescentActive;
        private boolean signalLostEmitted;
        private boolean tombstoneEmitted;
        private String lastCallsign;
        private Long lastCallsignTsMs;
        private String lastRegistration;

        private Builder() {}

        private Builder(TrackContext c) {
            this.lastTsEventMs = c.lastTsEventMs;
            this.lastLat = c.lastLat;
            this.lastLon = c.lastLon;
            this.lastOnGround = c.lastOnGround;
            this.lastSeenStreamMs = c.lastSeenStreamMs;
            this.firstSeenMs = c.firstSeenMs;
            this.teleportStreak = c.teleportStreak;
            this.teleportCandidate = c.teleportCandidate;
            this.inAirportIcao = c.inAirportIcao;
            this.squawk = c.squawk;
            this.rapidDescentActive = c.rapidDescentActive;
            this.signalLostEmitted = c.signalLostEmitted;
            this.tombstoneEmitted = c.tombstoneEmitted;
            this.lastCallsign = c.lastCallsign;
            this.lastCallsignTsMs = c.lastCallsignTsMs;
            this.lastRegistration = c.lastRegistration;
        }

        public Builder lastTsEventMs(long value) {
            this.lastTsEventMs = value;
            return this;
        }

        public Builder lastLat(Double value) {
            this.lastLat = value;
            return this;
        }

        public Builder lastLon(Double value) {
            this.lastLon = value;
            return this;
        }

        public Builder lastOnGround(Boolean value) {
            this.lastOnGround = value;
            return this;
        }

        public Builder lastSeenStreamMs(long value) {
            this.lastSeenStreamMs = value;
            return this;
        }

        public Builder firstSeenMs(long value) {
            this.firstSeenMs = value;
            return this;
        }

        public Builder teleportStreak(int value) {
            this.teleportStreak = value;
            return this;
        }

        public Builder teleportCandidate(TeleportCandidate value) {
            this.teleportCandidate = value;
            return this;
        }

        public Builder inAirportIcao(String value) {
            this.inAirportIcao = value;
            return this;
        }

        public Builder squawk(String value) {
            this.squawk = value;
            return this;
        }

        public Builder rapidDescentActive(boolean value) {
            this.rapidDescentActive = value;
            return this;
        }

        public Builder signalLostEmitted(boolean value) {
            this.signalLostEmitted = value;
            return this;
        }

        public Builder tombstoneEmitted(boolean value) {
            this.tombstoneEmitted = value;
            return this;
        }

        public Builder lastCallsign(String value) {
            this.lastCallsign = value;
            return this;
        }

        public Builder lastCallsignTsMs(Long value) {
            this.lastCallsignTsMs = value;
            return this;
        }

        public Builder lastRegistration(String value) {
            this.lastRegistration = value;
            return this;
        }

        public TrackContext build() {
            return new TrackContext(
                    lastTsEventMs,
                    lastLat,
                    lastLon,
                    lastOnGround,
                    lastSeenStreamMs,
                    firstSeenMs,
                    teleportStreak,
                    teleportCandidate,
                    inAirportIcao,
                    squawk,
                    rapidDescentActive,
                    signalLostEmitted,
                    tombstoneEmitted,
                    lastCallsign,
                    lastCallsignTsMs,
                    lastRegistration);
        }
    }
}
