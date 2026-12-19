package org.teamerum.api.agent;

import java.util.concurrent.atomic.AtomicInteger;

public class CallIds {

    private final AtomicInteger counter = new AtomicInteger();

    public String next() {
        return "call_" + counter.incrementAndGet();
    }
}
