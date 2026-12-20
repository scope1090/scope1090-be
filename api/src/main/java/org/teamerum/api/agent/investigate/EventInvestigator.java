package org.teamerum.api.agent.investigate;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.teamerum.api.agent.llm.LlmClientException;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentRunner;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.event.AnalysisStatus;
import org.teamerum.api.event.EventAnalysis;
import org.teamerum.api.event.EventView;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

public class EventInvestigator {

    static final String REJECTED_TEXT = "수치 검증을 통과하지 못해 조사 결과를 폐기했습니다.";
    static final String LLM_ERROR_TEXT = "모델 호출에 실패해 조사하지 못했습니다.";
    static final String ERROR_TEXT_PREFIX = "조사를 완료하지 못했습니다. 사유: ";

    private static final Logger log = LoggerFactory.getLogger(EventInvestigator.class);

    private final AgentRunner runner;
    private final String model;
    private final Clock clock;

    public EventInvestigator(AgentRunner runner, String model, Clock clock) {
        this.runner = runner;
        this.model = model;
        this.clock = clock;
    }

    public EventAnalysis investigate(EventView event) {
        return run(event).analysis();
    }

    public InvestigationResult run(EventView event) {
        String request = InvestigationRequest.text(event);
        AgentOutcome outcome;
        try {
            outcome = runner.run(request);
        } catch (LlmClientException e) {
            log.warn(
                    "agent_investigate event_type={} status=llm_error http_status={}",
                    event.type(),
                    e.statusCode());
            EventAnalysis failed =
                    result(event, LLM_ERROR_TEXT, emptyClaims(), null, null, AnalysisStatus.ERROR);
            return new InvestigationResult(failed, false, null);
        }
        AnalysisStatus status = statusOf(outcome);
        log.info(
                "agent_investigate event_type={} status={} outcome={} tool_calls={} tokens_in={}"
                        + " tokens_out={}",
                event.type(),
                status,
                outcome.status(),
                outcome.toolCalls().size(),
                outcome.usage().inputTokens(),
                outcome.usage().outputTokens());
        EventAnalysis analysis =
                switch (status) {
                    case OK ->
                            result(
                                    event,
                                    summary(outcome.answer()),
                                    claims(outcome.answer()),
                                    outcome,
                                    status);
                    case REJECTED -> result(event, REJECTED_TEXT, emptyClaims(), outcome, status);
                    case ERROR ->
                            result(
                                    event,
                                    ERROR_TEXT_PREFIX + outcome.status().name(),
                                    emptyClaims(),
                                    outcome,
                                    status);
                };
        return new InvestigationResult(analysis, true, outcome);
    }

    private static AnalysisStatus statusOf(AgentOutcome outcome) {
        return switch (outcome.status()) {
            case COMPLETED ->
                    outcome.toolCalls().isEmpty() ? AnalysisStatus.REJECTED : AnalysisStatus.OK;
            case UNVERIFIED -> AnalysisStatus.REJECTED;
            case OUTPUT_TRUNCATED, ITERATION_LIMIT, TOKEN_BUDGET, TIMEOUT, REPEATED_CALL ->
                    AnalysisStatus.ERROR;
        };
    }

    private static String summary(AgentAnswer answer) {
        String note = answer.confidenceNote();
        if (note == null || note.isBlank()) {
            return answer.answer();
        }
        return answer.answer() + "\n\n참고: " + note;
    }

    private static JsonNode claims(AgentAnswer answer) {
        ArrayNode claims = Json.mapper().createArrayNode();
        for (AgentAnswer.Claim claim : answer.claims()) {
            ObjectNode node = claims.addObject();
            node.put("field", claim.field());
            node.set("value", Json.mapper().valueToTree(claim.value()));
            node.put("source_call_id", claim.sourceCallId());
        }
        return claims;
    }

    private static JsonNode emptyClaims() {
        return Json.mapper().createArrayNode();
    }

    private EventAnalysis result(
            EventView event,
            String summary,
            JsonNode claims,
            AgentOutcome outcome,
            AnalysisStatus status) {
        return result(
                event,
                summary,
                claims,
                outcome.usage().inputTokens(),
                outcome.usage().outputTokens(),
                status);
    }

    private EventAnalysis result(
            EventView event,
            String summary,
            JsonNode claims,
            Integer tokensIn,
            Integer tokensOut,
            AnalysisStatus status) {
        return new EventAnalysis(
                event.eventId(),
                summary,
                claims,
                model,
                tokensIn,
                tokensOut,
                status,
                clock.millis());
    }
}
