package org.teamerum.api.agent.run;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.teamerum.api.port.AgentQuota;

public class InMemoryAgentQuota implements AgentQuota {

    private final Map<String, Integer> counts = new HashMap<>();

    @Override
    public synchronized boolean tryConsume(long userId, LocalDate day, int limit) {
        int used = count(userId, day);
        if (used >= limit) {
            return false;
        }
        counts.put(key(userId, day), used + 1);
        return true;
    }

    @Override
    public synchronized void release(long userId, LocalDate day) {
        int used = count(userId, day);
        if (used > 0) {
            counts.put(key(userId, day), used - 1);
        }
    }

    public synchronized int count(long userId, LocalDate day) {
        return counts.getOrDefault(key(userId, day), 0);
    }

    private static String key(long userId, LocalDate day) {
        return userId + ":" + day;
    }
}
