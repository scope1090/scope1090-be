package org.teamerum.api.agent.run;

import java.util.List;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.agent.validate.Violation;

public record AgentOutcome(
        Status status,
        String text,
        List<ToolCallRecord> toolCalls,
        Usage usage,
        List<Violation> violations,
        AgentAnswer answer) {

    public enum Status {
        COMPLETED,
        OUTPUT_TRUNCATED,
        ITERATION_LIMIT,
        TOKEN_BUDGET,
        TIMEOUT,
        REPEATED_CALL,
        UNVERIFIED
    }

    public AgentOutcome(Status status, String text, List<ToolCallRecord> toolCalls, Usage usage) {
        this(status, text, toolCalls, usage, List.of(), null);
    }
}
