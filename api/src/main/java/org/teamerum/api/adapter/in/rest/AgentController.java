package org.teamerum.api.adapter.in.rest;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentReply;
import org.teamerum.api.agent.run.AgentService;
import org.teamerum.api.agent.tool.ToolCallRecord;

@RestController
@ConditionalOnProperty(name = "agent.enabled", havingValue = "true")
class AgentController {

    static final int MAX_QUESTION_CHARS = 500;

    private final AgentService service;

    AgentController(AgentService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/agent/query")
    QueryResponse query(@RequestBody(required = false) QueryRequest request) {
        String question = question(request);
        AgentReply reply = service.ask(question);
        if (reply.status() == AgentReply.Status.RATE_LIMITED) {
            throw ApiException.rateLimited();
        }
        AgentOutcome outcome = reply.outcome();
        return new QueryResponse(
                outcome.status().name().toLowerCase(),
                outcome.text(),
                reply.cached(),
                outcome.toolCalls().stream().map(AgentController::toolCall).toList(),
                new Usage(outcome.usage().inputTokens(), outcome.usage().outputTokens()));
    }

    private static String question(QueryRequest request) {
        if (request == null || request.question() == null || request.question().isBlank()) {
            throw ApiException.invalidParameter("question", "question must not be blank");
        }
        String question = request.question().trim();
        if (question.length() > MAX_QUESTION_CHARS) {
            throw ApiException.invalidParameter(
                    "question", "question must be at most " + MAX_QUESTION_CHARS + " characters");
        }
        return question;
    }

    private static ToolCall toolCall(ToolCallRecord record) {
        return new ToolCall(record.callId(), record.tool(), record.result().status().value());
    }

    record QueryRequest(String question) {}

    record QueryResponse(
            String status, String answer, boolean cached, List<ToolCall> toolCalls, Usage usage) {}

    record ToolCall(String callId, String tool, String status) {}

    record Usage(int inputTokens, int outputTokens) {}
}
