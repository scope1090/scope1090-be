package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RapidDescentRuleTest {

    private static RapidDescentRule rule() {
        return new RapidDescentRule(-6000, -3000, 2000);
    }

    @Test
    void 하강률이_기준_이하이고_고도가_기준보다_높으면_시작하고_이벤트가_나온다() {
        RapidDescentRule.Result result = rule().evaluate(false, -6000, 3000);

        assertThat(result.active()).isTrue();
        assertThat(result.emit()).isTrue();
    }

    @Test
    void 하강률이_기준보다_약하면_시작하지_않는다() {
        RapidDescentRule.Result result = rule().evaluate(false, -5999, 3000);

        assertThat(result.active()).isFalse();
        assertThat(result.emit()).isFalse();
    }

    @Test
    void 고도가_기준_이하이면_시작하지_않는다() {
        assertThat(rule().evaluate(false, -7000, 2000).emit()).isFalse();
        assertThat(rule().evaluate(false, -7000, 2001).emit()).isTrue();
    }

    @Test
    void 고도를_모르면_시작하지_않는다() {
        RapidDescentRule.Result result = rule().evaluate(false, -7000, null);

        assertThat(result.active()).isFalse();
        assertThat(result.emit()).isFalse();
    }

    @Test
    void 하강률을_모르면_상태를_그대로_둔다() {
        assertThat(rule().evaluate(false, null, 3000))
                .isEqualTo(new RapidDescentRule.Result(false, false));
        assertThat(rule().evaluate(true, null, 3000))
                .isEqualTo(new RapidDescentRule.Result(true, false));
    }

    @Test
    void 이미_진행_중이면_계속_빠르게_내려가도_이벤트가_다시_나오지_않는다() {
        RapidDescentRule.Result result = rule().evaluate(true, -6400, 5000);

        assertThat(result.active()).isTrue();
        assertThat(result.emit()).isFalse();
    }

    @Test
    void 하강률이_회복_기준보다_약해지면_진행이_끝난다() {
        RapidDescentRule.Result result = rule().evaluate(true, -2999, 5000);

        assertThat(result.active()).isFalse();
        assertThat(result.emit()).isFalse();
    }

    @Test
    void 회복_기준과_같으면_아직_진행_중이다() {
        RapidDescentRule.Result result = rule().evaluate(true, -3000, 5000);

        assertThat(result.active()).isTrue();
        assertThat(result.emit()).isFalse();
    }

    @Test
    void 기준과_회복_기준_사이에서는_진행_여부가_바뀌지_않는다() {
        assertThat(rule().evaluate(false, -4500, 5000))
                .isEqualTo(new RapidDescentRule.Result(false, false));
        assertThat(rule().evaluate(true, -4500, 5000))
                .isEqualTo(new RapidDescentRule.Result(true, false));
    }

    @Test
    void 진행_중에는_고도가_낮아져도_이벤트_없이_유지한다() {
        RapidDescentRule.Result result = rule().evaluate(true, -7000, 1500);

        assertThat(result.active()).isTrue();
        assertThat(result.emit()).isFalse();
    }

    @Test
    void 회복한_뒤_다시_빠르게_내려가면_이벤트가_다시_나온다() {
        RapidDescentRule rule = rule();
        RapidDescentRule.Result first = rule.evaluate(false, -6500, 8000);
        RapidDescentRule.Result recovered = rule.evaluate(first.active(), -1000, 6000);
        RapidDescentRule.Result second = rule.evaluate(recovered.active(), -6500, 5000);

        assertThat(first.emit()).isTrue();
        assertThat(recovered.active()).isFalse();
        assertThat(second.emit()).isTrue();
    }

    @Test
    void 설정이_올바르지_않으면_생성할_수_없다() {
        assertThatThrownBy(() -> new RapidDescentRule(0, -3000, 2000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RapidDescentRule(-6000, -6000, 2000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RapidDescentRule(-6000, -7000, 2000))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
