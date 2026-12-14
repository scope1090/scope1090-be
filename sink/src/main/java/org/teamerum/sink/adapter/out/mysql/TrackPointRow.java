package org.teamerum.sink.adapter.out.mysql;

import java.util.stream.Collectors;
import org.teamerum.common.model.AircraftState;

public record TrackPointRow(AircraftState state, String flags, boolean late) {

    static TrackPointRow from(AircraftState state) {
        String flags =
                state.flags().isEmpty()
                        ? null
                        : state.flags().stream().map(Enum::name).collect(Collectors.joining(","));
        return new TrackPointRow(state, flags, Boolean.TRUE.equals(state.late()));
    }
}
