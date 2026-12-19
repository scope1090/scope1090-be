package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SignalLostRuleTest {

    private static final long SIGNAL_LOST_MS = 300_000L;
    private static final long SEEN = 1_000_000L;

    private final SignalLostRule rule = new SignalLostRule(SIGNAL_LOST_MS);

    private static TrackContext ctx(Boolean onGround, boolean signalLostEmitted) {
        return TrackContext.builder()
                .lastSeenStreamMs(SEEN)
                .lastOnGround(onGround)
                .signalLostEmitted(signalLostEmitted)
                .build();
    }

    @Test
    void 비행_중이고_기준_시간이_지나면_발행한다() {
        assertThat(rule.shouldEmit(ctx(false, false), SEEN + SIGNAL_LOST_MS + 1)).isTrue();
    }

    @Test
    void 경과가_기준과_같으면_발행한다() {
        assertThat(rule.shouldEmit(ctx(false, false), SEEN + SIGNAL_LOST_MS)).isTrue();
    }

    @Test
    void 경과가_기준보다_1ms_짧으면_발행하지_않는다() {
        assertThat(rule.shouldEmit(ctx(false, false), SEEN + SIGNAL_LOST_MS - 1)).isFalse();
    }

    @Test
    void 지상에_있던_항공기는_발행하지_않는다() {
        assertThat(rule.shouldEmit(ctx(true, false), SEEN + SIGNAL_LOST_MS * 3)).isFalse();
    }

    @Test
    void 지상_여부를_모르면_발행하지_않는다() {
        assertThat(rule.shouldEmit(ctx(null, false), SEEN + SIGNAL_LOST_MS * 3)).isFalse();
    }

    @Test
    void 이미_발행했으면_다시_발행하지_않는다() {
        assertThat(rule.shouldEmit(ctx(false, true), SEEN + SIGNAL_LOST_MS * 3)).isFalse();
    }

    @Test
    void 기준_시간을_0_이하로_만들_수_없다() {
        assertThatThrownBy(() -> new SignalLostRule(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SignalLostRule(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
