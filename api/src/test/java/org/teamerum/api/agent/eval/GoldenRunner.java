package org.teamerum.api.agent.eval;

import java.util.ArrayList;
import java.util.List;
import org.teamerum.api.agent.llm.LlmClientException;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentRunner;
import org.teamerum.api.agent.tool.ToolCallRecord;

public final class GoldenRunner {

    private GoldenRunner() {}

    public static EvalReport run(List<GoldenCase> cases, AgentRunner runner) {
        return run(cases, runner, Integer.MAX_VALUE);
    }

    public static EvalReport run(
            List<GoldenCase> cases, AgentRunner runner, int maxConsecutiveFailures) {
        List<EvalReport.Entry> entries = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        int consecutiveFailures = 0;
        for (GoldenCase golden : cases) {
            if (consecutiveFailures >= maxConsecutiveFailures) {
                skipped.add(golden.id());
                continue;
            }
            try {
                AgentOutcome outcome = runner.run(golden.question());
                entries.add(
                        new EvalReport.Entry(
                                golden,
                                GoldenScorer.score(golden, outcome),
                                outcome.toolCalls().stream().map(ToolCallRecord::tool).toList(),
                                null));
                consecutiveFailures = 0;
            } catch (LlmClientException e) {
                if (e.statusCode() == 401 || e.statusCode() == 403) {
                    throw e;
                }
                entries.add(failed(golden, e));
                consecutiveFailures++;
            } catch (RuntimeException e) {
                entries.add(failed(golden, e));
                consecutiveFailures++;
            }
        }
        return new EvalReport(List.copyOf(entries), List.copyOf(skipped));
    }

    private static EvalReport.Entry failed(GoldenCase golden, RuntimeException e) {
        return new EvalReport.Entry(
                golden,
                CaseScore.failed(golden),
                List.of(),
                e.getClass().getSimpleName() + ": " + e.getMessage());
    }
}
