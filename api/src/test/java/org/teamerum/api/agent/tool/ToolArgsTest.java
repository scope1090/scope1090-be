package org.teamerum.api.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ToolArgsTest {

    @Test
    void 없거나_null이면_null을_돌려준다() {
        var args = new ToolArgs(null);
        var withNull = new ToolArgs(nullValue("a"));

        assertThat(args.string("a")).isNull();
        assertThat(args.number("a")).isNull();
        assertThat(args.longValue("a")).isNull();
        assertThat(args.intValue("a")).isNull();
        assertThat(withNull.string("a")).isNull();
    }

    @Test
    void 문자열을_읽는다() {
        assertThat(new ToolArgs(Map.of("q", "KAL")).string("q")).isEqualTo("KAL");
    }

    @Test
    void 문자열_자리에_숫자가_오면_거부한다() {
        assertThatThrownBy(() -> new ToolArgs(Map.of("q", 5)).string("q"))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("q must be a string");
    }

    @Test
    void 숫자는_정수든_실수든_double로_읽는다() {
        assertThat(new ToolArgs(Map.of("lat", 37)).number("lat")).isEqualTo(37.0);
        assertThat(new ToolArgs(Map.of("lat", 37.5)).number("lat")).isEqualTo(37.5);
    }

    @Test
    void 숫자_자리에_문자열이_오면_거부한다() {
        assertThatThrownBy(() -> new ToolArgs(Map.of("lat", "37")).number("lat"))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("lat must be a number");
    }

    @Test
    void 정수는_Integer_Long_소수부가_없는_Double을_읽는다() {
        assertThat(new ToolArgs(Map.of("t", 5)).longValue("t")).isEqualTo(5L);
        assertThat(new ToolArgs(Map.of("t", 5_000_000_000L)).longValue("t"))
                .isEqualTo(5_000_000_000L);
        assertThat(new ToolArgs(Map.of("t", 7.0)).longValue("t")).isEqualTo(7L);
        assertThat(new ToolArgs(Map.of("w", 60)).intValue("w")).isEqualTo(60);
    }

    @Test
    void 소수부가_있거나_문자열이면_정수로_읽지_않는다() {
        assertThatThrownBy(() -> new ToolArgs(Map.of("t", 1.5)).longValue("t"))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("t must be an integer");
        assertThatThrownBy(() -> new ToolArgs(Map.of("t", "5")).longValue("t"))
                .isInstanceOf(ToolInputException.class);
        assertThatThrownBy(() -> new ToolArgs(Map.of("w", 1.5)).intValue("w"))
                .isInstanceOf(ToolInputException.class);
    }

    @Test
    void int_범위를_넘는_값은_거부한다() {
        assertThatThrownBy(() -> new ToolArgs(Map.of("w", 5_000_000_000L)).intValue("w"))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("w must be an integer");
    }

    private static Map<String, Object> nullValue(String key) {
        Map<String, Object> map = new HashMap<>();
        map.put(key, null);
        return map;
    }
}
