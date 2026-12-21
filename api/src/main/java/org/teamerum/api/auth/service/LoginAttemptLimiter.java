package org.teamerum.api.auth.service;

import java.time.Clock;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.teamerum.api.agent.run.SlidingWindowLimiter;

public class LoginAttemptLimiter {

    private final Clock clock;
    private final int limit;
    private final long windowMs;
    private final int maxKeys;
    private final Map<String, Entry> entries = new HashMap<>();

    public LoginAttemptLimiter(Clock clock, int limit, long windowMs, int maxKeys) {
        if (maxKeys <= 0) {
            throw new IllegalArgumentException("maxKeys must be positive");
        }
        this.clock = clock;
        this.limit = limit;
        this.windowMs = windowMs;
        this.maxKeys = maxKeys;
    }

    public synchronized boolean tryAttempt(String ip, String email) {
        long now = clock.millis();
        String key = (ip == null ? "unknown" : ip) + "|" + normalize(email);
        Entry entry = entries.get(key);
        if (entry == null) {
            if (entries.size() >= maxKeys) {
                entries.values().removeIf(e -> now - e.lastSeenMs >= windowMs);
                if (entries.size() >= maxKeys) {
                    return false;
                }
            }
            entry = new Entry(new SlidingWindowLimiter(clock, limit, windowMs));
            entries.put(key, entry);
        }
        entry.lastSeenMs = now;
        return entry.limiter.tryAcquire();
    }

    private static String normalize(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    private static final class Entry {

        final SlidingWindowLimiter limiter;
        long lastSeenMs;

        Entry(SlidingWindowLimiter limiter) {
            this.limiter = limiter;
        }
    }
}
