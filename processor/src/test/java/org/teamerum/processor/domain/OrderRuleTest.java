package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.teamerum.processor.domain.OrderRule.Order;

class OrderRuleTest {

    private static final long LAST = 1_700_000_000_000L;
    private static final long MAX_LATE_MS = 600_000L;

    private final OrderRule rule = new OrderRule(MAX_LATE_MS);

    @Test
    void 직전보다_나중_시각이면_순서대로_온_점이다() {
        assertThat(rule.classify(LAST, LAST + 1)).isEqualTo(Order.IN_ORDER);
        assertThat(rule.classify(LAST, LAST + 5_000)).isEqualTo(Order.IN_ORDER);
    }

    @Test
    void 직전과_같은_시각이면_중복이다() {
        assertThat(rule.classify(LAST, LAST)).isEqualTo(Order.DUPLICATE);
    }

    @Test
    void 직전보다_이른_시각이고_차이가_한도_이내면_늦은_점이다() {
        assertThat(rule.classify(LAST, LAST - 1)).isEqualTo(Order.LATE);
        assertThat(rule.classify(LAST, LAST - 60_000)).isEqualTo(Order.LATE);
    }

    @Test
    void 차이가_한도와_같으면_늦은_점이고_1ms_넘으면_너무_늦은_점이다() {
        assertThat(rule.classify(LAST, LAST - MAX_LATE_MS)).isEqualTo(Order.LATE);
        assertThat(rule.classify(LAST, LAST - MAX_LATE_MS - 1)).isEqualTo(Order.TOO_LATE);
    }

    @Test
    void 한도보다_훨씬_이전_시각도_너무_늦은_점이다() {
        assertThat(rule.classify(LAST, 0L)).isEqualTo(Order.TOO_LATE);
    }

    @Test
    void 한도는_0_이하이면_거부한다() {
        assertThatThrownBy(() -> new OrderRule(0L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OrderRule(-1L)).isInstanceOf(IllegalArgumentException.class);
    }
}
