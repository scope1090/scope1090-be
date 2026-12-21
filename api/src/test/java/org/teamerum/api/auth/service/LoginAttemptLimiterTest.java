package org.teamerum.api.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoginAttemptLimiterTest {

    private static final String IP = "203.0.113.5";
    private static final String EMAIL = "a@example.com";

    private final MutableClock clock = new MutableClock();

    private LoginAttemptLimiter limiter(int limit, int maxKeys) {
        return new LoginAttemptLimiter(clock, limit, 60_000, maxKeys);
    }

    @Test
    void 한도까지만_허용하고_넘으면_거절한다() {
        var limiter = limiter(5, 100);

        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAttempt(IP, EMAIL)).isTrue();
        }

        assertThat(limiter.tryAttempt(IP, EMAIL)).isFalse();
    }

    @Test
    void 시간이_지나면_다시_허용한다() {
        var limiter = limiter(2, 100);
        limiter.tryAttempt(IP, EMAIL);
        limiter.tryAttempt(IP, EMAIL);
        assertThat(limiter.tryAttempt(IP, EMAIL)).isFalse();

        clock.advance(60_000);

        assertThat(limiter.tryAttempt(IP, EMAIL)).isTrue();
    }

    @Test
    void 이메일은_대소문자와_앞뒤_공백을_무시하고_같은_키로_센다() {
        var limiter = limiter(1, 100);
        assertThat(limiter.tryAttempt(IP, "a@example.com")).isTrue();

        assertThat(limiter.tryAttempt(IP, "  A@Example.COM ")).isFalse();
    }

    @Test
    void IP나_이메일이_다르면_따로_센다() {
        var limiter = limiter(1, 100);
        limiter.tryAttempt(IP, EMAIL);

        assertThat(limiter.tryAttempt("203.0.113.6", EMAIL)).isTrue();
        assertThat(limiter.tryAttempt(IP, "b@example.com")).isTrue();
    }

    @Test
    void 거절된_시도는_제한_시간을_늘리지_않는다() {
        var limiter = limiter(1, 100);
        limiter.tryAttempt(IP, EMAIL);
        clock.advance(30_000);
        assertThat(limiter.tryAttempt(IP, EMAIL)).isFalse();

        clock.advance(30_000);

        assertThat(limiter.tryAttempt(IP, EMAIL)).isTrue();
    }

    @Test
    void 키가_가득_차면_만료된_키를_정리하고_새_키를_받는다() {
        var limiter = limiter(1, 2);
        limiter.tryAttempt(IP, "a@example.com");
        limiter.tryAttempt(IP, "b@example.com");
        clock.advance(60_000);

        assertThat(limiter.tryAttempt(IP, "c@example.com")).isTrue();
    }

    @Test
    void 키가_가득_차고_모두_사용_중이면_새_키는_거절한다() {
        var limiter = limiter(1, 2);
        limiter.tryAttempt(IP, "a@example.com");
        limiter.tryAttempt(IP, "b@example.com");

        assertThat(limiter.tryAttempt(IP, "c@example.com")).isFalse();
        assertThat(limiter.tryAttempt(IP, "a@example.com")).isFalse();
    }

    @Test
    void IP가_없으면_unknown으로_묶어서_센다() {
        var limiter = limiter(1, 100);
        limiter.tryAttempt(null, EMAIL);

        assertThat(limiter.tryAttempt(null, EMAIL)).isFalse();
    }

    private static final class MutableClock extends Clock {

        private long now = 1_000_000;

        void advance(long ms) {
            now += ms;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(now);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
