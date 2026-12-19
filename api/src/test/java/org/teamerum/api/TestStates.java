package org.teamerum.api;

import java.util.List;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Phase;

public final class TestStates {

    private TestStates() {}

    public static AircraftState state(String icao24, long tsIngestMs) {
        return at(icao24, tsIngestMs, 37.5, 126.5, null);
    }

    public static AircraftState at(
            String icao24, long tsIngestMs, double lat, double lon, Integer altBaroFt) {
        return new AircraftState(
                1,
                icao24,
                null,
                null,
                lat,
                lon,
                altBaroFt,
                null,
                null,
                null,
                null,
                null,
                null,
                tsIngestMs - 100,
                tsIngestMs,
                "adsb_fi",
                null,
                500,
                Phase.CRUISE,
                List.of(),
                null);
    }

    public static AircraftState named(String icao24, String callsign) {
        AircraftState base = state(icao24, 1_000);
        return new AircraftState(
                base.schemaVersion(),
                icao24,
                callsign,
                base.registration(),
                base.lat(),
                base.lon(),
                base.altBaroFt(),
                base.altGeomFt(),
                base.gsKt(),
                base.trackDeg(),
                base.vrateFpm(),
                base.onGround(),
                base.squawk(),
                base.tsEventMs(),
                base.tsIngestMs(),
                base.source(),
                base.sigType(),
                base.firstSeenMs(),
                base.phase(),
                base.flags(),
                base.late());
    }
}
