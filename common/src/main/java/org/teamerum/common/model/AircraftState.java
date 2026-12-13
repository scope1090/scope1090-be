package org.teamerum.common.model;

import java.util.List;

/** 항공기별 최신 상태 (SPEC 6.2). */
public record AircraftState(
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
        String sigType,
        long firstSeenMs,
        Phase phase,
        List<StateFlag> flags,
        Boolean late) {

    public AircraftState {
        phase = (phase == null) ? Phase.UNKNOWN : phase;
        flags = (flags == null) ? List.of() : List.copyOf(flags);
    }

    public static AircraftState of(
            AircraftReport report, long firstSeenMs, Phase phase, List<StateFlag> flags) {
        return new AircraftState(
                report.schemaVersion(),
                report.icao24(),
                report.callsign(),
                report.registration(),
                report.lat(),
                report.lon(),
                report.altBaroFt(),
                report.altGeomFt(),
                report.gsKt(),
                report.trackDeg(),
                report.vrateFpm(),
                report.onGround(),
                report.squawk(),
                report.tsEventMs(),
                report.tsIngestMs(),
                report.source(),
                report.sigType(),
                firstSeenMs,
                phase,
                flags,
                null);
    }

    public AircraftState withLate(boolean value) {
        return new AircraftState(
                schemaVersion,
                icao24,
                callsign,
                registration,
                lat,
                lon,
                altBaroFt,
                altGeomFt,
                gsKt,
                trackDeg,
                vrateFpm,
                onGround,
                squawk,
                tsEventMs,
                tsIngestMs,
                source,
                sigType,
                firstSeenMs,
                phase,
                flags,
                value);
    }
}
