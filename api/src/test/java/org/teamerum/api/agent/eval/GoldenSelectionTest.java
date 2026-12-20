package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class GoldenSelectionTest {

    private static GoldenCase golden(String id) {
        return new GoldenCase(id, "area", "질문 " + id, List.of(), List.of(), 0);
    }

    private final List<GoldenCase> cases = List.of(golden("a"), golden("b"), golden("c"));

    @Test
    void 지정하지_않으면_전체를_돌려준다() {
        assertThat(GoldenSelection.select(cases, null)).isEqualTo(cases);
        assertThat(GoldenSelection.select(cases, "")).isEqualTo(cases);
        assertThat(GoldenSelection.select(cases, "  ")).isEqualTo(cases);
    }

    @Test
    void 지정한_id만_원래_순서로_돌려준다() {
        var selected = GoldenSelection.select(cases, "c, a");

        assertThat(selected).extracting(GoldenCase::id).containsExactly("a", "c");
    }

    @Test
    void 빈_항목과_중복은_무시한다() {
        var selected = GoldenSelection.select(cases, "b,,b, ");

        assertThat(selected).extracting(GoldenCase::id).containsExactly("b");
    }

    @Test
    void 없는_id가_있으면_오류로_알려준다() {
        assertThatThrownBy(() -> GoldenSelection.select(cases, "a,zzz,yyy"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("yyy")
                .hasMessageContaining("zzz");
    }
}
