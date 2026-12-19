package org.teamerum.processor.domain;

public final class OrderRule {

    public enum Order {
        IN_ORDER,
        DUPLICATE,
        LATE,
        TOO_LATE
    }

    private final long maxLateMs;

    public OrderRule(long maxLateMs) {
        if (maxLateMs <= 0) {
            throw new IllegalArgumentException("maxLateMs must be > 0: " + maxLateMs);
        }
        this.maxLateMs = maxLateMs;
    }

    public Order classify(long lastTsEventMs, long tsEventMs) {
        if (tsEventMs > lastTsEventMs) {
            return Order.IN_ORDER;
        }
        if (tsEventMs == lastTsEventMs) {
            return Order.DUPLICATE;
        }
        return lastTsEventMs - tsEventMs > maxLateMs ? Order.TOO_LATE : Order.LATE;
    }
}
