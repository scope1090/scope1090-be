package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.teamerum.processor.domain.CtxLifecycle.Action;

class CtxLifecycleTest {

    private static final long TOMBSTONE_MS = 600_000L;
    private static final long RETENTION_MS = 1_800_000L;
    private static final long SEEN_MS = 1_000_000L;

    private final CtxLifecycle lifecycle = new CtxLifecycle(TOMBSTONE_MS, RETENTION_MS);

    private static TrackContext ctx(boolean tombstoneEmitted) {
        return TrackContext.builder()
                .lastSeenStreamMs(SEEN_MS)
                .tombstoneEmitted(tombstoneEmitted)
                .build();
    }

    @Test
    void tombstone_기준_시간_직전까지는_유지한다() {
        assertThat(lifecycle.decide(ctx(false), SEEN_MS + TOMBSTONE_MS - 1)).isEqualTo(Action.KEEP);
    }

    @Test
    void tombstone_기준_시간이_되면_tombstone을_낸다() {
        assertThat(lifecycle.decide(ctx(false), SEEN_MS + TOMBSTONE_MS))
                .isEqualTo(Action.TOMBSTONE);
    }

    @Test
    void 이미_tombstone을_냈으면_삭제_기준_전까지_다시_내지_않는다() {
        assertThat(lifecycle.decide(ctx(true), SEEN_MS + TOMBSTONE_MS)).isEqualTo(Action.KEEP);
        assertThat(lifecycle.decide(ctx(true), SEEN_MS + RETENTION_MS - 1)).isEqualTo(Action.KEEP);
    }

    @Test
    void 삭제_기준_시간이_되면_tombstone을_냈던_키는_삭제만_한다() {
        assertThat(lifecycle.decide(ctx(true), SEEN_MS + RETENTION_MS)).isEqualTo(Action.DELETE);
    }

    @Test
    void 삭제_기준을_넘겼는데_tombstone을_안_냈으면_발행_후_삭제한다() {
        assertThat(lifecycle.decide(ctx(false), SEEN_MS + RETENTION_MS))
                .isEqualTo(Action.TOMBSTONE_AND_DELETE);
        assertThat(lifecycle.decide(ctx(false), SEEN_MS + RETENTION_MS * 10))
                .isEqualTo(Action.TOMBSTONE_AND_DELETE);
    }

    @Test
    void 스트림_시간이_마지막_수신보다_앞서_있으면_유지한다() {
        assertThat(lifecycle.decide(ctx(false), SEEN_MS - 1)).isEqualTo(Action.KEEP);
    }

    @ParameterizedTest
    @CsvSource({
        "0, 1800000",
        "-1, 1800000",
        "600000, 600000",
        "600000, 599999",
    })
    void 기준_시간이_잘못되면_만들_수_없다(long tombstoneMs, long retentionMs) {
        assertThatThrownBy(() -> new CtxLifecycle(tombstoneMs, retentionMs))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
