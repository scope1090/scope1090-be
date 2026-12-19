package org.teamerum.api.agent.tool;

import java.util.concurrent.atomic.AtomicInteger;

public class CallIds {

    private final AtomicInteger counter = new AtomicInteger();

    public String next() {
        return "call_" + counter.incrementAndGet();
    }
}
