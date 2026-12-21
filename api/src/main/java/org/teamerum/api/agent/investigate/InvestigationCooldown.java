package org.teamerum.api.agent.investigate;

import java.time.Clock;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

public class InvestigationCooldown {

    private final Clock clock;
    private final long cooldownMs;
    private final int maxEntries;
    private final Map<String, Long> lastStartedMs = new LinkedHashMap<>();

    public InvestigationCooldown(Clock clock, long cooldownMs, int maxEntries) {
        if (cooldownMs <= 0) {
            throw new IllegalArgumentException("cooldownMs must be positive");
        }
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        this.clock = clock;
        this.cooldownMs = cooldownMs;
        this.maxEntries = maxEntries;
    }

    public synchronized boolean tryStart(String icao24) {
        long now = clock.millis();
        Long last = lastStartedMs.get(icao24);
        if (last != null && now - last < cooldownMs) {
            return false;
        }
        lastStartedMs.remove(icao24);
        lastStartedMs.put(icao24, now);
        evict(now);
        return true;
    }

    public synchronized void cancel(String icao24) {
        lastStartedMs.remove(icao24);
    }

    private void evict(long now) {
        Iterator<Map.Entry<String, Long>> oldest = lastStartedMs.entrySet().iterator();
        while (oldest.hasNext()) {
            Map.Entry<String, Long> entry = oldest.next();
            if (now - entry.getValue() >= cooldownMs || lastStartedMs.size() > maxEntries) {
                oldest.remove();
            } else {
                break;
            }
        }
    }
}
