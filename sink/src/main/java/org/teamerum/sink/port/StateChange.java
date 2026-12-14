package org.teamerum.sink.port;

import java.util.Objects;
import org.teamerum.common.model.AircraftState;

public record StateChange(String icao24, AircraftState state) {

    public StateChange {
        Objects.requireNonNull(icao24, "icao24");
    }

    public static StateChange upsert(AircraftState state) {
        return new StateChange(state.icao24(), state);
    }

    public static StateChange remove(String icao24) {
        return new StateChange(icao24, null);
    }

    public boolean isRemoval() {
        return state == null;
    }
}
