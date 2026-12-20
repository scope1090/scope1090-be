package org.teamerum.api.agent.run;

import io.micrometer.core.instrument.MeterRegistry;

public class AgentMetrics {

    private final MeterRegistry meters;

    public AgentMetrics(MeterRegistry meters) {
        this.meters = meters;
    }

    public void query(String status) {
        meters.counter("agent.queries", "status", status).increment();
    }

    public void toolCall(String tool) {
        meters.counter("agent.tool.calls", "tool", tool).increment();
    }

    public void validationFailure(String reason) {
        meters.counter("agent.validation.failures", "reason", reason).increment();
    }

    public void investigation(String status) {
        meters.counter("agent.investigations", "status", status).increment();
    }

    public void investigationSkipped(String reason) {
        meters.counter("agent.investigations.skipped", "reason", reason).increment();
    }

    public void tokens(int input, int output) {
        meters.counter("agent.tokens", "direction", "input").increment(input);
        meters.counter("agent.tokens", "direction", "output").increment(output);
    }
}
