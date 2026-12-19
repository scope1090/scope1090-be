package org.teamerum.processor.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Name;

@ConfigurationProperties(prefix = "processor")
public record ProcessorProperties(
        Validation validation,
        Lateness lateness,
        Stale stale,
        Ctx ctx,
        Punctuate punctuate,
        Geofence geofence,
        double takeoffAirportMatchKm,
        double landingAirportMatchKm,
        Phase phase,
        Event event,
        @Name("static") StaticData staticData) {

    public ProcessorProperties {
        requireSection(validation, "validation");
        requireSection(lateness, "lateness");
        requireSection(stale, "stale");
        requireSection(ctx, "ctx");
        requireSection(punctuate, "punctuate");
        requireSection(geofence, "geofence");
        requireSection(phase, "phase");
        requireSection(event, "event");
        requireSection(staticData, "static");
        positive(takeoffAirportMatchKm, "processor.takeoff-airport-match-km");
        positive(landingAirportMatchKm, "processor.landing-airport-match-km");
        if (stale.tombstoneMs() >= ctx.retentionMs()) {
            throw new IllegalArgumentException(
                    "stale.tombstone-ms must be < ctx.retention-ms (tombstone before store delete)");
        }
    }

    public record Validation(
            double maxImpliedSpeedKt,
            int consecutiveTeleportLimit,
            Integer altMinFt,
            Integer altMaxFt,
            double speedMaxKt,
            long futureSkewMs,
            long maxIngestJumpMs) {

        public Validation {
            positive(maxImpliedSpeedKt, "processor.validation.max-implied-speed-kt");
            if (consecutiveTeleportLimit < 1) {
                throw new IllegalArgumentException(
                        "processor.validation.consecutive-teleport-limit must be >= 1");
            }
            required(altMinFt, "processor.validation.alt-min-ft");
            required(altMaxFt, "processor.validation.alt-max-ft");
            if (altMinFt >= altMaxFt) {
                throw new IllegalArgumentException(
                        "processor.validation.alt-min-ft must be < alt-max-ft");
            }
            positive(speedMaxKt, "processor.validation.speed-max-kt");
            positive(futureSkewMs, "processor.validation.future-skew-ms");
            positive(maxIngestJumpMs, "processor.validation.max-ingest-jump-ms");
        }
    }

    public record Lateness(long maxMs) {

        public Lateness {
            positive(maxMs, "processor.lateness.max-ms");
        }
    }

    public record Stale(long signalLostMs, long tombstoneMs) {

        public Stale {
            positive(signalLostMs, "processor.stale.signal-lost-ms");
            positive(tombstoneMs, "processor.stale.tombstone-ms");
            if (signalLostMs >= tombstoneMs) {
                throw new IllegalArgumentException(
                        "processor.stale.signal-lost-ms must be < tombstone-ms");
            }
        }
    }

    public record Ctx(long retentionMs, long callsignCarryMs) {

        public Ctx {
            positive(retentionMs, "processor.ctx.retention-ms");
            positive(callsignCarryMs, "processor.ctx.callsign-carry-ms");
        }
    }

    public record Punctuate(long intervalMs) {

        public Punctuate {
            positive(intervalMs, "processor.punctuate.interval-ms");
        }
    }

    public record Geofence(double enterKm, double exitKm, int altMaxFt) {

        public Geofence {
            positive(enterKm, "processor.geofence.enter-km");
            if (exitKm < enterKm) {
                throw new IllegalArgumentException(
                        "processor.geofence.exit-km must be >= enter-km");
            }
            positive(altMaxFt, "processor.geofence.alt-max-ft");
        }
    }

    public record Phase(int climbFpm, Integer descentFpm, int cruiseAltFt) {

        public Phase {
            positive(climbFpm, "processor.phase.climb-fpm");
            required(descentFpm, "processor.phase.descent-fpm");
            if (descentFpm >= climbFpm) {
                throw new IllegalArgumentException(
                        "processor.phase.descent-fpm must be < climb-fpm");
            }
            positive(cruiseAltFt, "processor.phase.cruise-alt-ft");
        }
    }

    public record Event(Integer rapidDescentFpm) {

        public Event {
            required(rapidDescentFpm, "processor.event.rapid-descent-fpm");
            if (rapidDescentFpm >= 0) {
                throw new IllegalArgumentException(
                        "processor.event.rapid-descent-fpm must be negative");
            }
        }
    }

    public record StaticData(String airportsCsv) {

        public StaticData {
            if (airportsCsv == null || airportsCsv.isBlank()) {
                throw new IllegalArgumentException("processor.static.airports-csv is required");
            }
        }
    }

    private static void requireSection(Object section, String name) {
        if (section == null) {
            throw new IllegalArgumentException("processor." + name + " is required");
        }
    }

    private static void required(Object value, String key) {
        if (value == null) {
            throw new IllegalArgumentException(key + " is required");
        }
    }

    private static void positive(double value, String key) {
        if (!(value > 0)) {
            throw new IllegalArgumentException(key + " must be positive but was " + value);
        }
    }
}
