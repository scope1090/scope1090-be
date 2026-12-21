package org.teamerum.api.agent.investigate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class InvestigationCooldownTest {

    private static final long TEN_MIN = 600_000L;

    private final MutableClock clock = new MutableClock(1_800_000_000_000L);

    @Test
    void 처음_보는_항공기는_조사를_시작한다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 10);

        assertThat(cooldown.tryStart("71be01")).isTrue();
    }

    @Test
    void 쿨다운_안의_같은_항공기는_건너뛴다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 10);
        cooldown.tryStart("71be01");

        clock.advance(TEN_MIN - 1);

        assertThat(cooldown.tryStart("71be01")).isFalse();
    }

    @Test
    void 쿨다운이_끝나면_다시_조사를_시작한다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 10);
        cooldown.tryStart("71be01");

        clock.advance(TEN_MIN);

        assertThat(cooldown.tryStart("71be01")).isTrue();
    }

    @Test
    void 건너뛴_시도는_쿨다운_시작_시각을_미루지_않는다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 10);
        cooldown.tryStart("71be01");
        clock.advance(TEN_MIN - 1);
        cooldown.tryStart("71be01");

        clock.advance(1);

        assertThat(cooldown.tryStart("71be01")).isTrue();
    }

    @Test
    void 항공기마다_따로_센다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 10);
        cooldown.tryStart("71be01");

        assertThat(cooldown.tryStart("71be02")).isTrue();
        assertThat(cooldown.tryStart("71be01")).isFalse();
    }

    @Test
    void 기록은_최대_개수를_넘지_않고_가장_오래된_항공기부터_잊는다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 2);
        cooldown.tryStart("aaaaaa");
        clock.advance(1);
        cooldown.tryStart("bbbbbb");
        clock.advance(1);
        cooldown.tryStart("cccccc");

        assertThat(cooldown.tryStart("aaaaaa")).isTrue();
        assertThat(cooldown.tryStart("cccccc")).isFalse();
    }

    @Test
    void 만료된_기록은_새_항공기를_받을_때_지운다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 2);
        cooldown.tryStart("aaaaaa");
        cooldown.tryStart("bbbbbb");
        clock.advance(TEN_MIN);

        cooldown.tryStart("cccccc");

        assertThat(cooldown.tryStart("bbbbbb")).isTrue();
        assertThat(cooldown.tryStart("cccccc")).isFalse();
    }

    @Test
    void 취소하면_같은_항공기를_바로_다시_시작할_수_있다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 10);
        cooldown.tryStart("71be01");

        cooldown.cancel("71be01");

        assertThat(cooldown.tryStart("71be01")).isTrue();
    }

    @Test
    void 취소는_다른_항공기의_쿨다운에_영향을_주지_않는다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 10);
        cooldown.tryStart("71be01");
        cooldown.tryStart("71be02");

        cooldown.cancel("71be01");

        assertThat(cooldown.tryStart("71be02")).isFalse();
    }

    @Test
    void 기록이_없는_항공기를_취소해도_오류가_없다() {
        InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 10);

        cooldown.cancel("71be01");

        assertThat(cooldown.tryStart("71be01")).isTrue();
    }

    @Test
    void 쿨다운과_최대_개수는_양수여야_한다() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new InvestigationCooldown(clock, 0, 10));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new InvestigationCooldown(clock, TEN_MIN, 0));
    }

    private static final class MutableClock extends Clock {

        private long nowMs;

        MutableClock(long nowMs) {
            this.nowMs = nowMs;
        }

        void advance(long ms) {
            nowMs += ms;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(nowMs);
        }
    }
}
