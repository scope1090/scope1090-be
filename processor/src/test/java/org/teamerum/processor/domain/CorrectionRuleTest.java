package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.StateFlag;

class CorrectionRuleTest {

    private final CorrectionRule rule = new CorrectionRule(-1500, 60000, 1500.0);

    private static AircraftReport.Builder base() {
        return AircraftReport.builder()
                .icao24("abc123")
                .lat(37.5)
                .lon(127.0)
                .tsEventMs(1_700_000_000_000L)
                .tsIngestMs(1_700_000_001_000L)
                .source(AircraftReport.SOURCE_ADSB_FI);
    }

    @Test
    void 범위_안의_정상_값은_바뀌지_않고_플래그도_없다() {
        AircraftReport input = base().altBaroFt(35000).gsKt(450.0).onGround(false).build();

        CorrectionResult result = rule.apply(input);

        assertThat(result.report()).isEqualTo(input);
        assertThat(result.flags()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {-1500, 60000})
    void 고도_경계값_안쪽은_유지한다(int alt) {
        CorrectionResult result = rule.apply(base().altBaroFt(alt).onGround(false).build());

        assertThat(result.report().altBaroFt()).isEqualTo(alt);
        assertThat(result.flags()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {-1501, 60001})
    void 고도가_범위_밖이면_값을_제거하고_ALT_SUSPECT(int alt) {
        CorrectionResult result = rule.apply(base().altBaroFt(alt).onGround(false).build());

        assertThat(result.report().altBaroFt()).isNull();
        assertThat(result.flags()).containsExactly(StateFlag.ALT_SUSPECT);
    }

    @Test
    void 기하_고도는_기압_고도가_의심스러워도_건드리지_않는다() {
        CorrectionResult result =
                rule.apply(base().altBaroFt(70000).altGeomFt(35000).onGround(false).build());

        assertThat(result.report().altGeomFt()).isEqualTo(35000);
    }

    @Test
    void 속도가_상한과_같으면_유지한다() {
        CorrectionResult result = rule.apply(base().gsKt(1500.0).onGround(false).build());

        assertThat(result.report().gsKt()).isEqualTo(1500.0);
        assertThat(result.flags()).isEmpty();
    }

    @Test
    void 속도가_상한을_넘으면_값을_제거하고_SPEED_SUSPECT() {
        CorrectionResult result = rule.apply(base().gsKt(1500.1).onGround(false).build());

        assertThat(result.report().gsKt()).isNull();
        assertThat(result.flags()).containsExactly(StateFlag.SPEED_SUSPECT);
    }

    @Test
    void 고도와_속도가_모두_범위_밖이면_두_플래그가_enum_선언_순서로_붙는다() {
        CorrectionResult result =
                rule.apply(base().altBaroFt(99999).gsKt(3000.0).onGround(false).build());

        assertThat(result.flags()).containsExactly(StateFlag.ALT_SUSPECT, StateFlag.SPEED_SUSPECT);
    }

    @Test
    void 고도와_속도가_없어도_예외_없이_플래그도_없다() {
        CorrectionResult result = rule.apply(base().onGround(false).build());

        assertThat(result.flags()).isEmpty();
    }

    // 원본에 값이 없을 때만, 고도와 속도가 둘 다 있을 때만 true로 추정
    @ParameterizedTest
    @CsvSource(
            value = {
                "100, 39.9, true, true",
                "0, 0.0, true, true",
                "-50, 10.0, true, true",
                "101, 10.0, null, false",
                "100, 40.0, null, false",
                "35000, 450.0, null, false",
                "null, 10.0, null, false",
                "100, null, null, false",
            },
            nullValues = "null")
    void on_ground가_없으면_고도_100ft_이하이고_속도_40kt_미만일_때만_true로_추정한다(
            Integer alt, Double gs, Boolean expectedOnGround, boolean flagged) {
        CorrectionResult result = rule.apply(base().altBaroFt(alt).gsKt(gs).build());

        assertThat(result.report().onGround()).isEqualTo(expectedOnGround);
        if (flagged) {
            assertThat(result.flags()).containsExactly(StateFlag.ON_GROUND_INFERRED);
        } else {
            assertThat(result.flags()).doesNotContain(StateFlag.ON_GROUND_INFERRED);
        }
    }

    @Test
    void 원본에_on_ground가_있으면_추정하지_않는다() {
        CorrectionResult result =
                rule.apply(base().altBaroFt(50).gsKt(10.0).onGround(false).build());

        assertThat(result.report().onGround()).isFalse();
        assertThat(result.flags()).isEmpty();
    }

    @Test
    void 고도가_범위_밖이라_제거되면_on_ground도_추정하지_않는다() {
        CorrectionResult result = rule.apply(base().altBaroFt(70000).gsKt(10.0).build());

        assertThat(result.report().altBaroFt()).isNull();
        assertThat(result.report().onGround()).isNull();
        assertThat(result.flags()).containsExactly(StateFlag.ALT_SUSPECT);
    }

    @Test
    void 고도_하한이_상한보다_작지_않으면_생성에_실패한다() {
        assertThatThrownBy(() -> new CorrectionRule(60000, -1500, 1500.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CorrectionRule(1000, 1000, 1500.0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 결과의_플래그는_수정할_수_없고_입력_집합이_바뀌어도_영향받지_않는다() {
        java.util.Set<StateFlag> source = java.util.EnumSet.of(StateFlag.SPEED_SUSPECT);
        CorrectionResult result = new CorrectionResult(base().onGround(false).build(), source);

        source.add(StateFlag.ALT_SUSPECT);

        assertThat(result.flags()).containsExactly(StateFlag.SPEED_SUSPECT);
        assertThatThrownBy(() -> result.flags().add(StateFlag.POS_RESET))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
