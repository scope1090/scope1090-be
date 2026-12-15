package org.teamerum.api.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.teamerum.common.model.Topics;

class CatchUpTrackerTest {

    private static final TopicPartition P0 = new TopicPartition(Topics.STATE, 0);
    private static final TopicPartition P1 = new TopicPartition(Topics.STATE, 1);

    private final MockConsumer<String, String> consumer = new MockConsumer<>("earliest");
    private final CatchUpTracker tracker = new CatchUpTracker();

    @Test
    void 파티션을_배정받기_전에는_따라잡은_것이_아니다() {
        assertThat(tracker.caughtUp(consumer)).isFalse();
    }

    @Test
    void 모든_파티션이_처음_본_끝_오프셋에_닿아야_따라잡은_것이다() {
        assign(Map.of(P0, 10L, P1, 5L));
        assertThat(tracker.caughtUp(consumer)).isFalse();

        consumer.seek(P0, 10);
        consumer.seek(P1, 4);
        assertThat(tracker.caughtUp(consumer)).isFalse();

        consumer.seek(P1, 5);
        assertThat(tracker.caughtUp(consumer)).isTrue();
    }

    @Test
    void 확인을_시작한_뒤에_늘어난_끝_오프셋은_기다리지_않는다() {
        assign(Map.of(P0, 10L));
        tracker.caughtUp(consumer);

        consumer.updateEndOffsets(Map.of(P0, 50L));
        consumer.seek(P0, 10);

        assertThat(tracker.caughtUp(consumer)).isTrue();
    }

    @Test
    void 빈_토픽은_바로_따라잡은_것이다() {
        assign(Map.of(P0, 0L, P1, 0L));

        assertThat(tracker.caughtUp(consumer)).isTrue();
    }

    @Test
    void 확인_중에_배정이_빠지면_다시_배정될_때까지_기다린다() {
        assign(Map.of(P0, 10L, P1, 5L));
        tracker.caughtUp(consumer);

        consumer.assign(List.of(P0));
        consumer.seek(P0, 10);
        assertThat(tracker.caughtUp(consumer)).isFalse();

        consumer.assign(List.of(P0, P1));
        consumer.seek(P0, 10);
        consumer.seek(P1, 5);
        assertThat(tracker.caughtUp(consumer)).isTrue();
    }

    private void assign(Map<TopicPartition, Long> ends) {
        consumer.assign(List.copyOf(ends.keySet()));
        consumer.updateBeginningOffsets(
                ends.keySet().stream().collect(java.util.stream.Collectors.toMap(p -> p, p -> 0L)));
        consumer.updateEndOffsets(ends);
    }
}
