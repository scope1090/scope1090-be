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
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolRegistry;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.agent.validate.AnswerChecker;
import org.teamerum.api.agent.validate.Violation;
import org.teamerum.common.Json;

public class QueryAgent implements AgentRunner {

    static final String UNVERIFIED_TEXT = "확인 불가: 도구 결과로 검증되지 않아 답변을 제공할 수 없습니다.";
    static final String TIMEOUT_TEXT = "응답 시간 제한을 넘어 답변하지 못했습니다.";
    static final String TOKEN_BUDGET_TEXT = "토큰 사용 한도를 넘어 답변하지 못했습니다.";
    static final String REPEATED_CALL_TEXT = "같은 조회를 반복하게 되어 중단했습니다. 질문을 바꿔 다시 시도해 주세요.";
    static final String ITERATION_LIMIT_TEXT = "도구 호출 횟수 한도를 넘어 답변하지 못했습니다.";

    private final LlmClient llm;
    private final ToolRegistry tools;
    private final String systemPrompt;
    private final AgentLimits limits;
    private final Clock clock;
    private final AnswerChecker checker;

    public QueryAgent(
            LlmClient llm,
            ToolRegistry tools,
            String systemPrompt,
            AgentLimits limits,
            Clock clock,
            AnswerChecker checker) {
        this.llm = llm;
        this.tools = tools;
        this.systemPrompt = systemPrompt;
        this.limits = limits;
        this.clock = clock;
        this.checker = checker;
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
        List<Violation> violations = new ArrayList<>();
        boolean regenerated = false;

        for (int iteration = 0; iteration < limits.maxIterations(); iteration++) {
            if (clock.millis() - startedAtMs >= limits.timeoutMs()) {
                return outcome(Status.TIMEOUT, TIMEOUT_TEXT, calls, usage, violations, null);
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
                if (response.stopReason() == StopReason.MAX_TOKENS) {
                    return outcome(
                            Status.OUTPUT_TRUNCATED,
                            response.text(),
                            calls,
                            usage,
                            violations,
                            null);
                }
                AnswerChecker.Result checked = checker.check(response.text(), calls);
                if (checked.accepted()) {
                    AgentAnswer answer = checked.answer();
                    String text = answer == null ? response.text() : answer.answer();
                    return outcome(Status.COMPLETED, text, calls, usage, violations, answer);
                }
                violations.addAll(checked.violations());
                if (regenerated) {
                    return outcome(
                            Status.UNVERIFIED, UNVERIFIED_TEXT, calls, usage, violations, null);
                }
                if (usage.total() >= limits.tokenBudget()) {
                    return outcome(
                            Status.TOKEN_BUDGET, TOKEN_BUDGET_TEXT, calls, usage, violations, null);
                }
                regenerated = true;
                messages.add(LlmMessage.assistant(response.content()));
                messages.add(LlmMessage.user(feedback(checked.violations())));
                continue;
            }
            if (usage.total() >= limits.tokenBudget()) {
                return outcome(
                        Status.TOKEN_BUDGET, TOKEN_BUDGET_TEXT, calls, usage, violations, null);
            }

            messages.add(LlmMessage.assistant(response.content()));
            List<ContentBlock.ToolResultBlock> results = new ArrayList<>();
            for (ContentBlock.ToolUse toolUse : toolUses) {
                if (!seen.add(callKey(toolUse))) {
                    return outcome(
                            Status.REPEATED_CALL,
                            REPEATED_CALL_TEXT,
                            calls,
                            usage,
                            violations,
                            null);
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
        return outcome(
                Status.ITERATION_LIMIT, ITERATION_LIMIT_TEXT, calls, usage, violations, null);
    }

    private static String callKey(ContentBlock.ToolUse toolUse) {
        return toolUse.name() + Json.toJson(new TreeMap<>(toolUse.input()));
    }

    private static String feedback(List<Violation> violations) {
        StringBuilder text =
                new StringBuilder(
                        "방금 답변이 검증을 통과하지 못했습니다. 아래 문제를 고쳐서 같은 JSON 형식으로 다시 답하세요. "
                                + "도구 결과에 없는 값은 쓰지 말고, 필요하면 도구를 다시 호출하세요.");
        violations.forEach(violation -> text.append("\n- ").append(violation.detail()));
        return text.toString();
    }

    private static AgentOutcome outcome(
            Status status,
            String text,
            List<ToolCallRecord> calls,
            Usage usage,
            List<Violation> violations,
            AgentAnswer answer) {
        return new AgentOutcome(
                status, text, List.copyOf(calls), usage, List.copyOf(violations), answer);
    }
}
