package org.teamerum.api.agent.run;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.teamerum.api.agent.llm.LlmClientException;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.port.AgentQuota;

public class AgentService {

    private static final Logger log = LoggerFactory.getLogger(AgentService.class);
    private static final ZoneId USAGE_ZONE = ZoneId.of("Asia/Seoul");

    private final AgentRunner runner;
    private final SlidingWindowLimiter limiter;
    private final QuestionCache cache;
    private final AgentMetrics metrics;
    private final AgentQuota quota;
    private final Clock clock;
    private final int dailyLimit;

    public AgentService(
            AgentRunner runner,
            SlidingWindowLimiter limiter,
            QuestionCache cache,
            AgentMetrics metrics,
            AgentQuota quota,
            Clock clock,
            int dailyLimit) {
        this.runner = runner;
        this.limiter = limiter;
        this.cache = cache;
        this.metrics = metrics;
        this.quota = quota;
        this.clock = clock;
        this.dailyLimit = dailyLimit;
    }

    public AgentReply ask(long userId, String question) {
        Optional<AgentOutcome> cached = cache.get(question);
        if (cached.isPresent()) {
            metrics.query("cached");
            log.info("agent_query status=cached question_chars={}", question.length());
            return AgentReply.answered(cached.get(), true);
        }
        LocalDate day = LocalDate.ofInstant(clock.instant(), USAGE_ZONE);
        if (!quota.tryConsume(userId, day, dailyLimit)) {
            metrics.query("daily_limited");
            log.warn("agent_query status=daily_limited question_chars={}", question.length());
            return AgentReply.dailyLimitExceeded();
        }
        if (!limiter.tryAcquire()) {
            quota.release(userId, day);
            metrics.query("rate_limited");
            log.warn("agent_query status=rate_limited question_chars={}", question.length());
            return AgentReply.rateLimited();
        }
        AgentOutcome outcome;
        try {
            outcome = runner.run(question);
        } catch (LlmClientException e) {
            metrics.query("llm_error");
            log.warn(
                    "agent_query status=llm_error question_chars={} http_status={}",
                    question.length(),
                    e.statusCode());
            throw e;
        }
        record(question, outcome);
        if (outcome.status() == AgentOutcome.Status.COMPLETED) {
            cache.put(question, outcome);
        }
        return AgentReply.answered(outcome, false);
    }

    private void record(String question, AgentOutcome outcome) {
        String status = outcome.status().name().toLowerCase();
        metrics.query(status);
        metrics.tokens(outcome.usage().inputTokens(), outcome.usage().outputTokens());
        outcome.toolCalls().forEach(call -> metrics.toolCall(call.tool()));
        outcome.violations()
                .forEach(violation ->
                        metrics.validationFailure(violation.code().name().toLowerCase()));
        log.info(
                "agent_query status={} question_chars={} tool_calls={} tools={}"
                        + " input_tokens={} output_tokens={} validation_failures={}",
                status,
                question.length(),
                outcome.toolCalls().size(),
                outcome.toolCalls().stream().map(ToolCallRecord::tool).toList(),
                outcome.usage().inputTokens(),
                outcome.usage().outputTokens(),
                outcome.violations().size());
    }
}
