package org.teamerum.api.agent.run;

import java.util.List;
import org.teamerum.api.agent.llm.Usage;

public record AgentOutcome(
        Status status, String text, List<ToolCallRecord> toolCalls, Usage usage) {

    public enum Status {
        COMPLETED,
        OUTPUT_TRUNCATED,
        ITERATION_LIMIT,
        TOKEN_BUDGET,
        TIMEOUT,
        REPEATED_CALL
    }
}
