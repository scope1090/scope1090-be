package org.teamerum.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.teamerum.api.TestStates;

class LiveIndexTest {

    private final LiveIndex index = new LiveIndex();

    @Test
    void 처음에는_비어_있고_기준_시각이_없다() {
        assertThat(index.count()).isZero();
        assertThat(index.streamNowMs()).isNull();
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
}
