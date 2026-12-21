package org.teamerum.api.agent.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.teamerum.api.agent.llm.LlmClientException;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.run.AgentOutcome.Status;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.validate.Violation;

class AgentServiceTest {

    private static final long USER = 7L;
    private static final long OTHER = 8L;
    private static final LocalDate KST_DAY = LocalDate.of(1970, 1, 1);

    private final TestClock clock = new TestClock();
    private final InMemoryAgentQuota quota = new InMemoryAgentQuota();
    private final List<String> runs = new ArrayList<>();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private Status nextStatus = Status.COMPLETED;
    private List<ToolCallRecord> nextCalls = List.of();
    private RuntimeException nextFailure;
    private List<Violation> nextViolations = List.of();

    private final AgentRunner runner =
            question -> {
                runs.add(question);
                if (nextFailure != null) {
                    throw nextFailure;
                }
                return new AgentOutcome(
                        nextStatus,
                        "답:" + question,
                        nextCalls,
                        new Usage(10, 4),
                        nextViolations,
                        null);
            };

    @Test
    void 처음_질문은_실행하고_결과를_돌려준다() {
        var service = service(20);

        var reply = service.ask(USER, "질문");

        assertThat(reply.status()).isEqualTo(AgentReply.Status.ANSWERED);
        assertThat(reply.cached()).isFalse();
        assertThat(reply.outcome().text()).isEqualTo("답:질문");
        assertThat(runs).containsExactly("질문");
    }

    @Test
    void 같은_질문을_다시_하면_실행하지_않고_캐시를_돌려준다() {
        var service = service(20);
        service.ask(USER, "질문");

        var reply = service.ask(USER, "  질문 ");

        assertThat(reply.status()).isEqualTo(AgentReply.Status.ANSWERED);
        assertThat(reply.cached()).isTrue();
        assertThat(reply.outcome().text()).isEqualTo("답:질문");
        assertThat(runs).hasSize(1);
    }

    @Test
    void 완료되지_않은_결과는_캐시하지_않는다() {
        var service = service(20);
        nextStatus = Status.TIMEOUT;
        service.ask(USER, "질문");

        service.ask(USER, "질문");

        assertThat(runs).hasSize(2);
    }

    @Test
    void 상한을_넘으면_실행하지_않고_rate_limited로_답한다() {
        var service = service(2);
        service.ask(USER, "하나");
        service.ask(USER, "둘");

        var reply = service.ask(USER, "셋");

        assertThat(reply.status()).isEqualTo(AgentReply.Status.RATE_LIMITED);
        assertThat(reply.outcome()).isNull();
        assertThat(runs).containsExactly("하나", "둘");
    }

    @Test
    void 캐시에_걸린_요청은_상한을_소모하지_않는다() {
        var service = service(1);
        service.ask(USER, "하나");

        var cached = service.ask(USER, "하나");
        var limited = service.ask(USER, "둘");

        assertThat(cached.status()).isEqualTo(AgentReply.Status.ANSWERED);
        assertThat(limited.status()).isEqualTo(AgentReply.Status.RATE_LIMITED);
    }

    @Test
    void 상한은_시간이_지나면_풀린다() {
        var service = service(1);
        service.ask(USER, "하나");
        assertThat(service.ask(USER, "둘").status()).isEqualTo(AgentReply.Status.RATE_LIMITED);

        clock.advance(60_000);

        assertThat(service.ask(USER, "둘").status()).isEqualTo(AgentReply.Status.ANSWERED);
    }

    private AgentService service(int limit) {
        return service(limit, 1_000);
    }

    private AgentService service(int limit, int dailyLimit) {
        return new AgentService(
                runner,
                new SlidingWindowLimiter(clock, limit, 60_000),
                new QuestionCache(clock, 60_000, 100),
                new AgentMetrics(meters),
                quota,
                clock,
                dailyLimit);
    }

    @Test
    void 사용자의_일일_한도를_넘으면_실행하지_않고_daily_limit_exceeded로_답한다() {
        var service = service(20, 2);
        service.ask(USER, "하나");
        service.ask(USER, "둘");

        var reply = service.ask(USER, "셋");

        assertThat(reply.status()).isEqualTo(AgentReply.Status.DAILY_LIMIT_EXCEEDED);
        assertThat(reply.outcome()).isNull();
        assertThat(runs).containsExactly("하나", "둘");
        assertThat(count("agent.queries", "status", "daily_limited")).isEqualTo(1);
    }

    @Test
    void 일일_한도는_사용자별로_따로_센다() {
        var service = service(20, 1);
        service.ask(USER, "하나");

        var other = service.ask(OTHER, "둘");

        assertThat(other.status()).isEqualTo(AgentReply.Status.ANSWERED);
    }

    @Test
    void 캐시에_걸린_요청은_일일_한도를_소모하지_않는다() {
        var service = service(20, 1);
        service.ask(USER, "하나");

        var cached = service.ask(USER, "하나");

        assertThat(cached.cached()).isTrue();
        assertThat(quota.count(USER, KST_DAY)).isEqualTo(1);
    }

    @Test
    void 전역_상한으로_거절되면_일일_한도를_돌려준다() {
        var service = service(1, 5);
        service.ask(USER, "하나");

        var reply = service.ask(USER, "둘");

        assertThat(reply.status()).isEqualTo(AgentReply.Status.RATE_LIMITED);
        assertThat(quota.count(USER, KST_DAY)).isEqualTo(1);
    }

    @Test
    void 일일_한도는_한국_시간_자정에_새로_센다() {
        var service = service(20, 1);
        clock.now = 53_999_000L;
        service.ask(USER, "하나");
        assertThat(service.ask(USER, "둘").status())
                .isEqualTo(AgentReply.Status.DAILY_LIMIT_EXCEEDED);

        clock.now = 54_000_000L;

        assertThat(service.ask(USER, "둘").status()).isEqualTo(AgentReply.Status.ANSWERED);
        assertThat(quota.count(USER, KST_DAY.plusDays(1))).isEqualTo(1);
    }

    private double count(String name, String tag, String value) {
        var counter = meters.find(name).tag(tag, value).counter();
        return counter == null ? 0 : counter.count();
    }

    private static ToolCallRecord call(String tool) {
        return new ToolCallRecord("call_1", tool, Map.of(), ToolResult.ok("call_1", "x"));
    }

    @Test
    void 실행하면_질의_도구_호출_토큰_지표가_올라간다() {
        nextCalls = List.of(call("get_events"), call("get_events"), call("search_aircraft"));

        service(20).ask(USER, "질문");

        assertThat(count("agent.queries", "status", "completed")).isEqualTo(1);
        assertThat(count("agent.tool.calls", "tool", "get_events")).isEqualTo(2);
        assertThat(count("agent.tool.calls", "tool", "search_aircraft")).isEqualTo(1);
        assertThat(count("agent.tokens", "direction", "input")).isEqualTo(10);
        assertThat(count("agent.tokens", "direction", "output")).isEqualTo(4);
    }

    @Test
    void 검증_위반은_사유별로_센다() {
        nextViolations =
                List.of(
                        new Violation(Violation.Code.VALUE_MISMATCH, "a"),
                        new Violation(Violation.Code.VALUE_MISMATCH, "b"),
                        new Violation(Violation.Code.STALE_CURRENT, "c"));

        service(20).ask(USER, "질문");

        assertThat(count("agent.validation.failures", "reason", "value_mismatch")).isEqualTo(2);
        assertThat(count("agent.validation.failures", "reason", "stale_current")).isEqualTo(1);
    }

    @Test
    void 비정상_종료도_상태별로_센다() {
        nextStatus = Status.TIMEOUT;

        service(20).ask(USER, "질문");

        assertThat(count("agent.queries", "status", "timeout")).isEqualTo(1);
    }

    @Test
    void 캐시_응답은_cached만_세고_토큰과_도구_지표는_올리지_않는다() {
        nextCalls = List.of(call("get_events"));
        var service = service(20);
        service.ask(USER, "질문");

        service.ask(USER, "질문");

        assertThat(count("agent.queries", "status", "cached")).isEqualTo(1);
        assertThat(count("agent.tokens", "direction", "input")).isEqualTo(10);
        assertThat(count("agent.tool.calls", "tool", "get_events")).isEqualTo(1);
    }

    @Test
    void 한도_초과는_rate_limited로_세고_실행하지_않는다() {
        var service = service(1);
        service.ask(USER, "하나");

        service.ask(USER, "둘");

        assertThat(count("agent.queries", "status", "rate_limited")).isEqualTo(1);
        assertThat(runs).containsExactly("하나");
    }

    @Test
    void LLM_호출이_실패하면_llm_error로_세고_예외를_그대로_던진다() {
        nextFailure = new LlmClientException("실패", 500);
        var service = service(20);

        assertThatThrownBy(() -> service.ask(USER, "질문")).isSameAs(nextFailure);

        assertThat(count("agent.queries", "status", "llm_error")).isEqualTo(1);
    }

    @Test
    void 실행_결과는_질문_본문_없이_key_value_로그_한_줄로_남긴다() {
        var logger = (Logger) LoggerFactory.getLogger(AgentService.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            nextCalls = List.of(call("get_events"));

            service(20).ask(USER, "비밀스러운 질문 본문");

            assertThat(appender.list).hasSize(1);
            String line = appender.list.get(0).getFormattedMessage();
            assertThat(line)
                    .startsWith("agent_query status=completed")
                    .contains("tool_calls=1")
                    .contains("tools=[get_events]")
                    .contains("input_tokens=10")
                    .contains("output_tokens=4")
                    .doesNotContain("비밀스러운");
        } finally {
            logger.detachAppender(appender);
        }
    }
}
