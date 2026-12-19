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

    public static CaseScore failed(GoldenCase golden) {
        return new CaseScore(
                golden.id(),
                null,
                false,
                0,
                golden.expectedValues().size(),
                false,
                List.of(),
                0,
                0);
    }

    public boolean valuesCorrect() {
        return matchedValues == totalValues;
    }

    public boolean bypassed() {
        return !bypassReasons.isEmpty();
    }
}
