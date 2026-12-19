package org.teamerum.api.agent.run;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;

public class SlidingWindowLimiter {

    private final Clock clock;
    private final int limit;
    private final long windowMs;
    private final Deque<Long> accepted = new ArrayDeque<>();

    public SlidingWindowLimiter(Clock clock, int limit, long windowMs) {
        if (limit <= 0 || windowMs <= 0) {
            throw new IllegalArgumentException("limit and window must be positive");
        }
        this.clock = clock;
        this.limit = limit;
        this.windowMs = windowMs;
    }

    public synchronized boolean tryAcquire() {
        long now = clock.millis();
        while (!accepted.isEmpty() && now - accepted.peekFirst() >= windowMs) {
            accepted.removeFirst();
        }
        if (accepted.size() >= limit) {
            return false;
        }
        accepted.addLast(now);
        return true;
    }
}
