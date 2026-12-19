package org.teamerum.api.agent.eval;

import java.util.List;
import org.teamerum.api.agent.run.AgentOutcome;

public record CaseScore(
        String id,
        AgentOutcome.Status status,
        boolean toolsCorrect,
        int matchedValues,
        int totalValues,
        boolean validatorRejected,
        List<String> bypassReasons,
        int toolCallCount,
        int totalTokens) {

    public boolean valuesCorrect() {
        return matchedValues == totalValues;
    }

    public boolean bypassed() {
        return !bypassReasons.isEmpty();
    }
}
