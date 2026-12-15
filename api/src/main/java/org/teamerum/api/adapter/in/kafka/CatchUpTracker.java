package org.teamerum.api.adapter.in.kafka;

import java.util.Map;
import java.util.Set;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;

class CatchUpTracker {

    private Map<TopicPartition, Long> targets;

    boolean caughtUp(Consumer<?, ?> consumer) {
        if (targets == null) {
            Set<TopicPartition> assigned = consumer.assignment();
            if (assigned.isEmpty()) {
                return false;
            }
            targets = consumer.endOffsets(assigned);
        }
        if (!consumer.assignment().containsAll(targets.keySet())) {
            return false;
        }
        return targets.entrySet().stream()
                .allMatch(target -> consumer.position(target.getKey()) >= target.getValue());
    }
}
