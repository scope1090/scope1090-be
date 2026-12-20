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
        List<EvalReport.Entry> entries = new ArrayList<>();
        for (GoldenCase golden : cases) {
            try {
                AgentOutcome outcome = runner.run(golden.question());
                entries.add(
                        new EvalReport.Entry(
                                golden,
                                GoldenScorer.score(golden, outcome),
                                outcome.toolCalls().stream().map(ToolCallRecord::tool).toList(),
                                null));
            } catch (LlmClientException e) {
                if (e.statusCode() == 401 || e.statusCode() == 403) {
                    throw e;
                }
                entries.add(failed(golden, e));
            } catch (RuntimeException e) {
                entries.add(failed(golden, e));
            }
        }
        return new EvalReport(List.copyOf(entries));
    }

    private static EvalReport.Entry failed(GoldenCase golden, RuntimeException e) {
        return new EvalReport.Entry(
                golden,
                CaseScore.failed(golden),
                List.of(),
                e.getClass().getSimpleName() + ": " + e.getMessage());
    }
}
