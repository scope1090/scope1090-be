package org.teamerum.api.live;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.teamerum.common.model.AircraftState;

public record AircraftView(
        @JsonUnwrapped AircraftState state, long ageSec, boolean stale, Quality quality) {

    private static final long STALE_AFTER_SEC = 60;

    public enum Quality {
        OK,
        SUSPECT
    }

    public static AircraftView of(AircraftState state, long streamNowMs) {
        long ageSec = Math.max(0, (streamNowMs - state.tsEventMs()) / 1000);
        Quality quality = Quality.OK;
        if (!state.flags().isEmpty()) {
            quality = Quality.SUSPECT;
        }
        return new AircraftView(state, ageSec, ageSec > STALE_AFTER_SEC, quality);
    }
}
