package org.teamerum.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Phase;
import org.teamerum.common.model.StateFlag;

class AircraftViewTest {

    @ParameterizedTest
    @CsvSource({
        "10000, 0, false",
        "13999, 3, false",
        "70000, 60, false",
        "70999, 60, false",
        "71000, 61, true",
        "9000, 0, false",
        "1, 0, false"
    })
    void age_sec은_소수를_버리고_음수는_0이며_60초를_넘으면_stale이다(long streamNowMs, long ageSec, boolean stale) {
        var view = AircraftView.of(state(List.of()), streamNowMs);

        assertThat(view.ageSec()).isEqualTo(ageSec);
        assertThat(view.stale()).isEqualTo(stale);
    }

    @Test
    void flags가_없으면_OK다() {
        assertThat(AircraftView.of(state(List.of()), 10_000).quality())
                .isEqualTo(AircraftView.Quality.OK);
    }

    @Test
    void flags가_있으면_SUSPECT다() {
        assertThat(AircraftView.of(state(List.of(StateFlag.ALT_SUSPECT)), 10_000).quality())
                .isEqualTo(AircraftView.Quality.SUSPECT);
    }

    private static AircraftState state(List<StateFlag> flags) {
        return new AircraftState(
                1,
                "71be12",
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
                10_000,
                10_100,
                "adsb_fi",
                null,
                500,
                Phase.CRUISE,
                flags,
                null);
    }
}
