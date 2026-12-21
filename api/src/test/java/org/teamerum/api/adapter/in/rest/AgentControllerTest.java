package org.teamerum.api.adapter.in.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.teamerum.api.agent.llm.LlmClientException;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.run.AgentMetrics;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentOutcome.Status;
import org.teamerum.api.agent.run.AgentRunner;
import org.teamerum.api.agent.run.AgentService;
import org.teamerum.api.agent.run.InMemoryAgentQuota;
import org.teamerum.api.agent.run.QuestionCache;
import org.teamerum.api.agent.run.SlidingWindowLimiter;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.auth.service.VerifiedToken;

class AgentControllerTest {

    private static final VerifiedToken USER = new VerifiedToken(7L, "USER");

    private final List<String> asked = new ArrayList<>();
    private Status nextStatus = Status.COMPLETED;
    private String nextText = "답변";
    private List<ToolCallRecord> nextCalls = List.of();
    private AgentAnswer nextAnswer;

    private final AgentRunner runner =
            question -> {
                asked.add(question);
                return new AgentOutcome(
                        nextStatus, nextText, nextCalls, new Usage(100, 20), List.of(), nextAnswer);
            };

    private AgentController controller(int limitPerMinute) {
        return controller(limitPerMinute, 1_000);
    }

    private AgentController controller(int limitPerMinute, int dailyLimit) {
        Clock clock = Clock.systemUTC();
        return new AgentController(
                new AgentService(
                        runner,
                        new SlidingWindowLimiter(clock, limitPerMinute, 60_000),
                        new QuestionCache(clock, 60_000, 100),
                        new AgentMetrics(new SimpleMeterRegistry()),
                        new InMemoryAgentQuota(),
                        clock,
                        dailyLimit));
    }

    private static AgentController.QueryRequest request(String question) {
        return new AgentController.QueryRequest(question);
    }

    @Test
    void 정상_질문은_답변과_토큰_사용량을_돌려준다() {
        var response = controller(20).query(USER, request("지금 RKSI 근처 항공기는?"));

        assertThat(response.status()).isEqualTo("completed");
        assertThat(response.answer()).isEqualTo("답변");
        assertThat(response.cached()).isFalse();
        assertThat(response.usage().inputTokens()).isEqualTo(100);
        assertThat(response.usage().outputTokens()).isEqualTo(20);
    }

    @Test
    void 도구_호출은_호출_ID_도구_이름_상태만_요약한다() {
        nextCalls =
                List.of(
                        new ToolCallRecord(
                                "call_1",
                                "get_events",
                                Map.of("airport", "RKSI"),
                                ToolResult.noData("call_1", "조건에 맞는 이벤트가 없습니다")));

        var response = controller(20).query(USER, request("질문"));

        assertThat(response.toolCalls()).hasSize(1);
        assertThat(response.toolCalls().get(0).callId()).isEqualTo("call_1");
        assertThat(response.toolCalls().get(0).tool()).isEqualTo("get_events");
        assertThat(response.toolCalls().get(0).status()).isEqualTo("no_data");
    }

    @Test
    void 검증된_답변은_확인된_사실과_추정을_나누어_돌려준다() {
        nextAnswer =
                new AgentAnswer(
                        "고도는 12000ft입니다.",
                        List.of(new AgentAnswer.Claim("alt_baro_ft", 12000, "call_1")),
                        1_765_595_003_000L,
                        "데이터는 3초 전 기준",
                        List.of("call_1"));

        var response = controller(20).query(USER, request("질문"));

        assertThat(response.claims()).hasSize(1);
        assertThat(response.claims().get(0).field()).isEqualTo("alt_baro_ft");
        assertThat(response.claims().get(0).value()).isEqualTo(12000);
        assertThat(response.claims().get(0).sourceCallId()).isEqualTo("call_1");
        assertThat(response.factsAsOfStreamMs()).isEqualTo(1_765_595_003_000L);
        assertThat(response.confidenceNote()).isEqualTo("데이터는 3초 전 기준");
    }

    @Test
    void 검증된_답변이_없으면_claims는_비어_있고_나머지는_생략된다() {
        nextStatus = Status.UNVERIFIED;

        var response = controller(20).query(USER, request("질문"));

        assertThat(response.claims()).isEmpty();
        assertThat(response.factsAsOfStreamMs()).isNull();
        assertThat(response.confidenceNote()).isNull();
    }

    @Test
    void 확인_불가_응답도_상태와_본문을_그대로_내려준다() {
        nextStatus = Status.UNVERIFIED;
        nextText = "확인 불가: 도구 결과로 검증되지 않아 답변을 제공할 수 없습니다.";

        var response = controller(20).query(USER, request("질문"));

        assertThat(response.status()).isEqualTo("unverified");
        assertThat(response.answer()).startsWith("확인 불가");
    }

    @Test
    void 같은_질문을_다시_하면_cached가_true다() {
        var controller = controller(20);
        controller.query(USER, request("질문"));

        var response = controller.query(USER, request("질문"));

        assertThat(response.cached()).isTrue();
        assertThat(asked).containsExactly("질문");
    }

    @Test
    void 질문_앞뒤_공백은_제거해서_전달한다() {
        controller(20).query(USER, request("  질문  "));

        assertThat(asked).containsExactly("질문");
    }

    @Test
    void 완료되지_못한_실행은_상태를_소문자로_알려준다() {
        nextStatus = Status.TIMEOUT;
        nextText = "";

        var response = controller(20).query(USER, request("질문"));

        assertThat(response.status()).isEqualTo("timeout");
        assertThat(response.answer()).isEmpty();
    }

    @Test
    void 질문이_null이거나_공백이면_400_INVALID_PARAMETER다() {
        var controller = controller(20);

        for (var invalid :
                new AgentController.QueryRequest[] {null, request(null), request("   ")}) {
            assertThatThrownBy(() -> controller.query(USER, invalid))
                    .isInstanceOfSatisfying(
                            ApiException.class,
                            e -> {
                                assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                                assertThat(e.code()).isEqualTo("INVALID_PARAMETER");
                                assertThat(e.details()).containsEntry("param", "question");
                            });
        }
        assertThat(asked).isEmpty();
    }

    @Test
    void 질문이_500자를_넘으면_400이고_500자는_허용한다() {
        var controller = controller(20);

        assertThat(controller.query(USER, request("가".repeat(500))).status())
                .isEqualTo("completed");
        assertThatThrownBy(() -> controller.query(USER, request("나".repeat(501))))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void 호출_한도를_넘으면_429_RATE_LIMITED다() {
        var controller = controller(1);
        controller.query(USER, request("질문1"));

        assertThatThrownBy(() -> controller.query(USER, request("질문2")))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> {
                            assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                            assertThat(e.code()).isEqualTo("RATE_LIMITED");
                        });
    }

    @Test
    void 일일_한도를_넘으면_429_RATE_LIMITED이고_메시지로_구분한다() {
        var controller = controller(20, 1);
        controller.query(USER, request("질문1"));

        assertThatThrownBy(() -> controller.query(USER, request("질문2")))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> {
                            assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                            assertThat(e.code()).isEqualTo("RATE_LIMITED");
                            assertThat(e.getMessage()).contains("daily");
                        });
        assertThat(asked).containsExactly("질문1");
    }

    @Test
    void LLM_호출이_실패하면_502_UPSTREAM_UNAVAILABLE이고_원인은_응답에_싣지_않는다() {
        var handler = new ApiExceptionHandler();

        var response = handler.handle(new LlmClientException("LLM 호출 실패 (HTTP 500) secret", 500));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody().error().code()).isEqualTo("UPSTREAM_UNAVAILABLE");
        assertThat(response.getBody().error().message()).isEqualTo("llm unavailable");
    }
}
