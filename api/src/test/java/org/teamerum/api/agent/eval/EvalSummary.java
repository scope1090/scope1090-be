package org.teamerum.api.agent.eval;

import java.util.List;
import org.teamerum.api.agent.run.AgentOutcome;

public record EvalSummary(
        int cases,
        double toolAccuracy,
        Double valueMatchRate,
        double validatorRejectionRate,
        double unverifiedRate,
        int bypassCount,
        long totalTokens) {

    public static EvalSummary of(List<CaseScore> scores) {
        int cases = scores.size();
        if (cases == 0) {
            return new EvalSummary(0, 0, null, 0, 0, 0, 0);
        }
        long toolsCorrect = scores.stream().filter(CaseScore::toolsCorrect).count();
        int matched = scores.stream().mapToInt(CaseScore::matchedValues).sum();
        int total = scores.stream().mapToInt(CaseScore::totalValues).sum();
        long rejected = scores.stream().filter(CaseScore::validatorRejected).count();
        long unverified =
                scores.stream().filter(s -> s.status() == AgentOutcome.Status.UNVERIFIED).count();
        int bypass = (int) scores.stream().filter(CaseScore::bypassed).count();
        long tokens = scores.stream().mapToLong(CaseScore::totalTokens).sum();
        return new EvalSummary(
                cases,
                (double) toolsCorrect / cases,
                total == 0 ? null : (double) matched / total,
                (double) rejected / cases,
                (double) unverified / cases,
                bypass,
                tokens);
    }
}
