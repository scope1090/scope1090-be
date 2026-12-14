package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.Phase;

class PhaseClassifierTest {

    private final PhaseClassifier classifier = new PhaseClassifier(500, -500, 18000);

    @ParameterizedTest
    @CsvSource(
            value = {
                // onGround, vrateFpm, altBaroFt, 기대 phase
                "true, 0, 0, GROUND",
                "true, 2000, 5000, GROUND",
                "true, null, null, GROUND",
                "false, 501, 10000, CLIMB",
                "false, 500, 10000, LEVEL",
                "false, 500, 18000, CRUISE",
                "false, -500, 10000, LEVEL",
                "false, -501, 10000, DESCENT",
                "false, 0, 17999, LEVEL",
                "false, 0, 18000, CRUISE",
                "null, 0, 18000, CRUISE",
                "null, 501, null, CLIMB",
                "false, null, 18000, UNKNOWN",
                "false, 0, null, UNKNOWN",
                "null, null, null, UNKNOWN",
            },
            nullValues = "null")
    void on_ground_수직속도_고도로_phase를_정한다(
            Boolean onGround, Integer vrateFpm, Integer altBaroFt, Phase expected) {
        AircraftReport report =
                AircraftReport.builder()
                        .icao24("abc123")
                        .lat(37.5)
                        .lon(127.0)
                        .tsEventMs(1_700_000_000_000L)
                        .tsIngestMs(1_700_000_001_000L)
                        .source(AircraftReport.SOURCE_ADSB_FI)
                        .onGround(onGround)
                        .vrateFpm(vrateFpm)
                        .altBaroFt(altBaroFt)
                        .build();

        assertThat(classifier.classify(report)).isEqualTo(expected);
    }

    @Test
    void 하강_임계값이_상승_임계값보다_작지_않으면_생성에_실패한다() {
        assertThatThrownBy(() -> new PhaseClassifier(500, 500, 18000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PhaseClassifier(-500, 500, 18000))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 임계값이_유효하면_생성된다() {
        assertThat(new PhaseClassifier(500, -500, 18000)).isNotNull();
    }
}
