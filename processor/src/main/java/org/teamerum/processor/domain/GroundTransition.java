package org.teamerum.processor.domain;

import java.util.Optional;
import org.teamerum.common.model.EventType;

public final class GroundTransition {

    private GroundTransition() {}

    public static Optional<EventType> detect(Boolean before, Boolean now) {
        if (before == null || now == null || before.equals(now)) {
            return Optional.empty();
        }
        return Optional.of(before ? EventType.TAKEOFF : EventType.LANDING);
    }
}
