package org.teamerum.sink.port;

import java.util.Objects;
import org.teamerum.common.model.AircraftState;

/** 항공기 한 대의 최신 상태 변경. state가 null이면 tombstone(추적 종료)이다. */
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
