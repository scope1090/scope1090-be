package org.teamerum.api;

import java.util.List;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Phase;

public final class TestStates {

    private TestStates() {}

    public static AircraftState state(String icao24, long tsIngestMs) {
        return new AircraftState(
                1,
                icao24,
                null,
                null,
                37.5,
                126.5,
                null,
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
}
