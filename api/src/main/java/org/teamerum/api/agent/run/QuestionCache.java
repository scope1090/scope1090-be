package org.teamerum.api.agent.run;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public class QuestionCache {

    private final Clock clock;
    private final long ttlMs;
    private final int maxEntries;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public QuestionCache(Clock clock, long ttlMs, int maxEntries) {
        this.clock = clock;
        this.ttlMs = ttlMs;
        this.maxEntries = maxEntries;
    }

    public synchronized Optional<AgentOutcome> get(String question) {
        removeExpired();
        Entry entry = entries.get(key(question));
        return entry == null ? Optional.empty() : Optional.of(entry.outcome());
    }

    public synchronized void put(String question, AgentOutcome outcome) {
        String key = key(question);
        entries.remove(key);
        removeExpired();
        while (entries.size() >= maxEntries) {
            entries.remove(entries.keySet().iterator().next());
        }
        entries.put(key, new Entry(outcome, clock.millis()));
    }

    private void removeExpired() {
        long now = clock.millis();
        entries.values().removeIf(entry -> now - entry.storedAtMs() >= ttlMs);
    }

    private static String key(String question) {
        return question.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private record Entry(AgentOutcome outcome, long storedAtMs) {}
}
