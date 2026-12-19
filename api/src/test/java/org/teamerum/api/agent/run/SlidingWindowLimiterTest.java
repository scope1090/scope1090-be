package org.teamerum.api.agent.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SlidingWindowLimiterTest {

    private final TestClock clock = new TestClock();
    private final SlidingWindowLimiter limiter = new SlidingWindowLimiter(clock, 20, 60_000);

    @Test
    void 한도까지는_허용하고_넘으면_거부한다() {
        for (int i = 0; i < 20; i++) {
            assertThat(limiter.tryAcquire()).as("요청 %d", i + 1).isTrue();
        }

        assertThat(limiter.tryAcquire()).isFalse();
    }

    @Test
    void 거부된_요청은_한도를_소모하지_않는다() {
        var small = new SlidingWindowLimiter(clock, 1, 60_000);
        small.tryAcquire();
        small.tryAcquire();
        small.tryAcquire();

        clock.advance(60_000);

        assertThat(small.tryAcquire()).isTrue();
        assertThat(small.tryAcquire()).isFalse();
    }

    @Test
    void 창이_정확히_지나면_다시_허용한다() {
        for (int i = 0; i < 20; i++) {
            limiter.tryAcquire();
        }

        clock.advance(59_999);
        assertThat(limiter.tryAcquire()).isFalse();

        clock.advance(1);
        assertThat(limiter.tryAcquire()).isTrue();
    }

    @Test
    void 창이_미끄러지며_오래된_요청부터_풀린다() {
        for (int i = 0; i < 10; i++) {
            limiter.tryAcquire();
        }
        clock.advance(30_000);
        for (int i = 0; i < 10; i++) {
            limiter.tryAcquire();
        }
        assertThat(limiter.tryAcquire()).isFalse();

        clock.advance(30_000);

        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire()).as("풀린 %d번째", i + 1).isTrue();
        }
        assertThat(limiter.tryAcquire()).isFalse();
    }

    @Test
    void 한도나_창이_0_이하면_만들_수_없다() {
        assertThatThrownBy(() -> new SlidingWindowLimiter(clock, 0, 60_000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SlidingWindowLimiter(clock, 20, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
