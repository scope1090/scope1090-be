package org.teamerum.api.agent.llm;

public record Usage(int inputTokens, int outputTokens) {

    public int total() {
        return inputTokens + outputTokens;
    }
}
