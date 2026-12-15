package org.teamerum.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.teamerum.api.TestStates;

class LiveIndexTest {

    private final MutableClock clock = new MutableClock();
    private final LiveIndex index = new LiveIndex(clock);

    @Test
    void 처음에는_비어_있고_기준_시각이_없다() {
        assertThat(index.ready()).isFalse();
        assertThat(index.count()).isZero();
        assertThat(index.streamNowMs()).isNull();
        assertThat(index.lastStateElapsedMs()).isNull();
    }

    @Test
    void 같은_항공기는_한_대로_세고_삭제하면_빠진다() {
        index.apply(TestStates.state("71be01", 1_000));
        index.apply(TestStates.state("71be01", 2_000));
        index.apply(TestStates.state("71be02", 2_000));
        assertThat(index.count()).isEqualTo(2);

        index.remove("71be01");
        index.remove("abcdef");
        assertThat(index.count()).isEqualTo(1);
    }

    @Test
    void 기준_시각은_본_ts_ingest_ms의_최댓값이고_뒤로_가지_않는다() {
        index.apply(TestStates.state("71be01", 5_000));
        index.apply(TestStates.state("71be02", 3_000));
        index.remove("71be01");

        assertThat(index.streamNowMs()).isEqualTo(5_000L);
    }

    @Test
    void 마지막_수신_후_경과는_벽시계로_잰다() {
        index.apply(TestStates.state("71be01", 1_000));
        clock.now += 700;
        assertThat(index.lastStateElapsedMs()).isEqualTo(700L);

        index.remove("71be01");
        assertThat(index.lastStateElapsedMs()).isZero();
    }

    private static final class MutableClock extends Clock {
        long now = 1_000_000;

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(now);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}
