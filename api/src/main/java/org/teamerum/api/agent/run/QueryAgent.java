package org.teamerum.api.agent.run;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import org.teamerum.api.agent.llm.ContentBlock;
import org.teamerum.api.agent.llm.LlmClient;
import org.teamerum.api.agent.llm.LlmMessage;
import org.teamerum.api.agent.llm.LlmRequest;
import org.teamerum.api.agent.llm.LlmResponse;
import org.teamerum.api.agent.llm.StopReason;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.prompt.ToolResultFormatter;
import org.teamerum.api.agent.run.AgentOutcome.Status;
import org.teamerum.api.agent.tool.CallIds;
import org.teamerum.api.agent.tool.ToolRegistry;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.common.Json;

public class QueryAgent implements AgentRunner {

    private final LlmClient llm;
    private final ToolRegistry tools;
    private final String systemPrompt;
    private final AgentLimits limits;
    private final Clock clock;

    public QueryAgent(
            LlmClient llm,
            ToolRegistry tools,
            String systemPrompt,
            AgentLimits limits,
            Clock clock) {
        this.llm = llm;
        this.tools = tools;
        this.systemPrompt = systemPrompt;
        this.limits = limits;
        this.clock = clock;
    }

    @Override
    public AgentOutcome run(String question) {
        long startedAtMs = clock.millis();
        CallIds callIds = new CallIds();
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.user(question));
        List<ToolCallRecord> calls = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Usage usage = new Usage(0, 0);

        for (int iteration = 0; iteration < limits.maxIterations(); iteration++) {
            if (clock.millis() - startedAtMs >= limits.timeoutMs()) {
                return outcome(Status.TIMEOUT, "", calls, usage);
            }
            LlmResponse response =
                    llm.complete(
                            new LlmRequest(
                                    systemPrompt,
                                    List.copyOf(messages),
                                    tools.definitions(),
                                    limits.maxOutputTokens()));
            usage =
                    new Usage(
                            usage.inputTokens() + response.usage().inputTokens(),
                            usage.outputTokens() + response.usage().outputTokens());

            List<ContentBlock.ToolUse> toolUses = response.toolUses();
            if (toolUses.isEmpty()) {
                Status status =
                        response.stopReason() == StopReason.MAX_TOKENS
                                ? Status.OUTPUT_TRUNCATED
                                : Status.COMPLETED;
                return outcome(status, response.text(), calls, usage);
            }
            if (usage.total() >= limits.tokenBudget()) {
                return outcome(Status.TOKEN_BUDGET, "", calls, usage);
            }

            messages.add(LlmMessage.assistant(response.content()));
            List<ContentBlock.ToolResultBlock> results = new ArrayList<>();
            for (ContentBlock.ToolUse toolUse : toolUses) {
                if (!seen.add(callKey(toolUse))) {
                    return outcome(Status.REPEATED_CALL, "", calls, usage);
                }
                String callId = callIds.next();
                ToolResult<?> result = tools.execute(callId, toolUse.name(), toolUse.input());
                calls.add(new ToolCallRecord(callId, toolUse.name(), toolUse.input(), result));
                results.add(
                        new ContentBlock.ToolResultBlock(
                                toolUse.id(), ToolResultFormatter.format(result)));
            }
            messages.add(LlmMessage.toolResults(results));
        }
        return outcome(Status.ITERATION_LIMIT, "", calls, usage);
    }

    private static String callKey(ContentBlock.ToolUse toolUse) {
        return toolUse.name() + Json.toJson(new TreeMap<>(toolUse.input()));
    }

    private static AgentOutcome outcome(
            Status status, String text, List<ToolCallRecord> calls, Usage usage) {
        return new AgentOutcome(status, text, List.copyOf(calls), usage);
    }
}
