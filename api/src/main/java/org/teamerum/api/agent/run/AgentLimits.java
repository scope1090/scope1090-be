package org.teamerum.api.agent.run;

public record AgentLimits(int maxIterations, int tokenBudget, long timeoutMs, int maxOutputTokens) {

    public static AgentLimits defaults() {
        return new AgentLimits(8, 20_000, 30_000, 1_024);
    }
}
