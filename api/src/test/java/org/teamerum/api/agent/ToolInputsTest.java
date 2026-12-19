package org.teamerum.api.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ToolInputsTest {

    private static final long DAY_MS = 24 * 60 * 60 * 1000L;

    @Test
    void icao24는_소문자_16진수_6자리를_그대로_돌려준다() {
        assertThat(ToolInputs.icao24("71be1a")).isEqualTo("71be1a");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "71BE1A", "71be1", "71be1ab", "71be1g", " 71be1a"})
    void icao24가_형식에_맞지_않으면_거부한다(String raw) {
        assertThatThrownBy(() -> ToolInputs.icao24(raw))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("icao24");
    }

    @Test
    void 공항_코드는_대문자_4자리를_그대로_돌려준다() {
        assertThat(ToolInputs.airport("RKSI")).isEqualTo("RKSI");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "rksi", "RKS", "RKSIX", "RK1I"})
    void 공항_코드가_형식에_맞지_않으면_거부한다(String raw) {
        assertThatThrownBy(() -> ToolInputs.airport(raw))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("airport");
    }

    @Test
    void 선택_공항_코드는_null이면_null을_돌려준다() {
        assertThat(ToolInputs.optionalAirport(null)).isNull();
        assertThat(ToolInputs.optionalAirport("RKSI")).isEqualTo("RKSI");
    }

    @Test
    void 선택_icao24는_null이면_null이고_값이_있으면_검증한다() {
        assertThat(ToolInputs.optionalIcao24(null)).isNull();
        assertThat(ToolInputs.optionalIcao24("71be1a")).isEqualTo("71be1a");
        assertThatThrownBy(() -> ToolInputs.optionalIcao24("XYZ"))
                .isInstanceOf(ToolInputException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"KA", "KAL123", "KAL12345"})
    void 검색어는_2자_이상_8자_이하면_통과한다(String raw) {
        assertThat(ToolInputs.query(raw)).isEqualTo(raw);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "K", "KAL123456"})
    void 검색어가_길이_범위를_벗어나면_거부한다(String raw) {
        assertThatThrownBy(() -> ToolInputs.query(raw))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("q");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 60, 1440})
    void window_min은_1에서_1440까지_통과한다(int value) {
        assertThat(ToolInputs.windowMin(value)).isEqualTo(value);
    }

    @Test
    void window_min이_범위를_벗어나거나_없으면_거부한다() {
        assertThatThrownBy(() -> ToolInputs.windowMin(0))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("window_min");
        assertThatThrownBy(() -> ToolInputs.windowMin(1441))
                .isInstanceOf(ToolInputException.class);
        assertThatThrownBy(() -> ToolInputs.windowMin(null))
                .isInstanceOf(ToolInputException.class);
    }

    @Test
    void 기간은_시작과_끝을_그대로_담는다() {
        var range = ToolInputs.timeRange(1_000L, 2_000L);

        assertThat(range.fromMs()).isEqualTo(1_000L);
        assertThat(range.toMs()).isEqualTo(2_000L);
    }

    @Test
    void 기간이_정확히_24시간이면_통과한다() {
        var range = ToolInputs.timeRange(0L, DAY_MS);

        assertThat(range.toMs() - range.fromMs()).isEqualTo(DAY_MS);
    }

    @Test
    void 기간이_24시간을_넘으면_거부한다() {
        assertThatThrownBy(() -> ToolInputs.timeRange(0L, DAY_MS + 1))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("24");
    }

    @Test
    void 시작이_끝보다_크면_거부한다() {
        assertThatThrownBy(() -> ToolInputs.timeRange(2_000L, 1_000L))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("from_ms");
    }

    @Test
    void 기간_값이_없거나_음수면_거부한다() {
        assertThatThrownBy(() -> ToolInputs.timeRange(null, 1_000L))
                .isInstanceOf(ToolInputException.class);
        assertThatThrownBy(() -> ToolInputs.timeRange(1_000L, null))
                .isInstanceOf(ToolInputException.class);
        assertThatThrownBy(() -> ToolInputs.timeRange(-1L, 1_000L))
                .isInstanceOf(ToolInputException.class);
    }

    @Test
    void bbox는_네_값을_Bbox로_바꾼다() {
        var bbox = ToolInputs.bbox(37.0, 38.0, 126.0, 127.0);

        assertThat(bbox.minLat()).isEqualTo(37.0);
        assertThat(bbox.maxLat()).isEqualTo(38.0);
        assertThat(bbox.minLon()).isEqualTo(126.0);
        assertThat(bbox.maxLon()).isEqualTo(127.0);
    }

    @Test
    void bbox_값이_없으면_거부한다() {
        assertThatThrownBy(() -> ToolInputs.bbox(null, 38.0, 126.0, 127.0))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("min_lat");
        assertThatThrownBy(() -> ToolInputs.bbox(37.0, 38.0, 126.0, null))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("max_lon");
    }

    @Test
    void bbox가_범위를_벗어나거나_위도가_뒤집히면_거부한다() {
        assertThatThrownBy(() -> ToolInputs.bbox(38.0, 37.0, 126.0, 127.0))
                .isInstanceOf(ToolInputException.class);
        assertThatThrownBy(() -> ToolInputs.bbox(37.0, 91.0, 126.0, 127.0))
                .isInstanceOf(ToolInputException.class);
        assertThatThrownBy(() -> ToolInputs.bbox(37.0, 38.0, -181.0, 127.0))
                .isInstanceOf(ToolInputException.class);
    }

    @Test
    void bbox에_숫자가_아닌_값이_있으면_거부한다() {
        assertThatThrownBy(() -> ToolInputs.bbox(Double.NaN, 38.0, 126.0, 127.0))
                .isInstanceOf(ToolInputException.class);
        assertThatThrownBy(() -> ToolInputs.bbox(37.0, 38.0, 126.0, Double.POSITIVE_INFINITY))
                .isInstanceOf(ToolInputException.class);
    }

    @Test
    void 이벤트_종류는_정의된_이름만_통과하고_없으면_null이다() {
        assertThat(ToolInputs.optionalEventType(null)).isNull();
        assertThat(ToolInputs.optionalEventType("RAPID_DESCENT")).isEqualTo("RAPID_DESCENT");
        assertThatThrownBy(() -> ToolInputs.optionalEventType("rapid_descent"))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("type");
        assertThatThrownBy(() -> ToolInputs.optionalEventType("UNKNOWN"))
                .isInstanceOf(ToolInputException.class);
    }
}
