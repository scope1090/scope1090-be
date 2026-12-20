package org.teamerum.api.agent.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.llm.ContentBlock;
import org.teamerum.api.agent.llm.LlmClient;
import org.teamerum.api.agent.llm.LlmMessage;
import org.teamerum.api.agent.llm.LlmRequest;
import org.teamerum.api.agent.llm.LlmResponse;
import org.teamerum.api.agent.llm.StopReason;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.run.AgentOutcome.Status;
import org.teamerum.api.agent.tool.AircraftTools;
import org.teamerum.api.agent.tool.AirportTools;
import org.teamerum.api.agent.tool.EventTools;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolRegistry;
import org.teamerum.api.agent.tool.ToolStatus;
import org.teamerum.api.agent.tool.TrackTools;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.agent.validate.AnswerChecker;
import org.teamerum.api.agent.validate.Violation;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.track.TrackPoint;

class QueryAgentTest {

    private static final String SYSTEM = "system prompt";

    private final MutableClock clock = new MutableClock();
    private final ScriptedLlm llm = new ScriptedLlm(clock);
    private final ToolRegistry registry =
            new ToolRegistry(
                    new AircraftTools(new LiveIndex(clock), null),
                    new EventTools(new LiveIndex(clock), null),
                    new AirportTools(new LiveIndex(clock), null, null, 15),
                    new TrackTools((icao24, fromMs, toMs) ->
                            List.of(
                                    new TrackPoint(0, 37.0, 126.0, 1_000, 200.0, 90.0),
                                    new TrackPoint(10_000, 38.0, 126.0, 3_000, 300.0, 90.0))));
    private final QueryAgent agent =
            new QueryAgent(
                    llm,
                    registry,
                    SYSTEM,
                    AgentLimits.defaults(),
                    clock,
                    (text, calls) -> new AnswerChecker.Result(null, List.of()));

    @Test
    void 도구_없이_바로_답하면_그_답을_돌려준다() {
        llm.add(answer("안녕하세요", 100, 20));

        var outcome = agent.run("질문");

        assertThat(outcome.status()).isEqualTo(Status.COMPLETED);
        assertThat(outcome.text()).isEqualTo("안녕하세요");
        assertThat(outcome.toolCalls()).isEmpty();
        assertThat(llm.requests).hasSize(1);
        var request = llm.requests.get(0);
        assertThat(request.system()).isEqualTo(SYSTEM);
        assertThat(request.tools()).hasSize(6);
        assertThat(request.messages()).containsExactly(LlmMessage.user("질문"));
        assertThat(request.maxTokens()).isEqualTo(AgentLimits.defaults().maxOutputTokens());
    }

    @Test
    void 도구_결과를_돌려주고_최종_답을_받는다() {
        llm.add(toolCall("tu_1", track(0, 10_000)));
        llm.add(answer("요약입니다", 100, 20));

        var outcome = agent.run("질문");

        assertThat(outcome.status()).isEqualTo(Status.COMPLETED);
        assertThat(outcome.text()).isEqualTo("요약입니다");
        assertThat(outcome.toolCalls()).hasSize(1);
        var call = outcome.toolCalls().get(0);
        assertThat(call.callId()).isEqualTo("call_1");
        assertThat(call.tool()).isEqualTo("get_track_summary");
        assertThat(call.input()).containsEntry("icao24", "71be01");
        assertThat(call.result().status()).isEqualTo(ToolStatus.OK);

        var second = llm.requests.get(1).messages();
        assertThat(second).hasSize(3);
        assertThat(second.get(1).role()).isEqualTo(LlmMessage.Role.ASSISTANT);
        var resultBlock = (ContentBlock.ToolResultBlock) second.get(2).content().get(0);
        assertThat(resultBlock.toolUseId()).isEqualTo("tu_1");
        assertThat(resultBlock.content())
                .startsWith("<tool_result call_id=\"call_1\">")
                .contains("\"call_id\":\"call_1\"")
                .contains("\"status\":\"ok\"")
                .contains("\"point_count\":2");
    }

    @Test
    void 한_응답의_도구_호출_여러_개는_순서대로_실행하고_한_메시지로_돌려준다() {
        llm.add(
                new LlmResponse(
                        List.of(
                                new ContentBlock.ToolUse(
                                        "tu_1", "get_track_summary", track(0, 10_000)),
                                new ContentBlock.ToolUse(
                                        "tu_2", "get_track_summary", track(0, 20_000))),
                        StopReason.TOOL_USE,
                        new Usage(100, 20)));
        llm.add(answer("끝", 100, 20));

        var outcome = agent.run("질문");

        assertThat(outcome.toolCalls())
                .extracting(ToolCallRecord::callId)
                .containsExactly("call_1", "call_2");
        var results = llm.requests.get(1).messages().get(2).content();
        assertThat(results).hasSize(2);
        assertThat(((ContentBlock.ToolResultBlock) results.get(0)).toolUseId()).isEqualTo("tu_1");
        assertThat(((ContentBlock.ToolResultBlock) results.get(1)).toolUseId()).isEqualTo("tu_2");
    }

    @Test
    void 도구_입력이_틀려도_결과를_돌려주고_계속_진행한다() {
        llm.add(
                new LlmResponse(
                        List.of(new ContentBlock.ToolUse("tu_1", "no_such_tool", Map.of())),
                        StopReason.TOOL_USE,
                        new Usage(100, 20)));
        llm.add(answer("다시 답합니다", 100, 20));

        var outcome = agent.run("질문");

        assertThat(outcome.status()).isEqualTo(Status.COMPLETED);
        assertThat(outcome.toolCalls().get(0).result().status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        var resultBlock =
                (ContentBlock.ToolResultBlock)
                        llm.requests.get(1).messages().get(2).content().get(0);
        assertThat(resultBlock.content()).contains("invalid_input").contains("unknown tool");
    }

    @Test
    void 반복이_8회를_넘으면_중단한다() {
        for (int i = 0; i < 20; i++) {
            llm.add(toolCall("tu_" + i, track(0, 1_000L + i)));
        }

        var outcome = agent.run("질문");

        assertThat(outcome.status()).isEqualTo(Status.ITERATION_LIMIT);
        assertThat(outcome.text()).isEqualTo(QueryAgent.ITERATION_LIMIT_TEXT);
        assertThat(llm.requests).hasSize(8);
        assertThat(outcome.toolCalls()).hasSize(8);
    }

    @Test
    void 같은_도구를_같은_입력으로_두_번째_부르면_실행하지_않고_중단한다() {
        Map<String, Object> reordered = new LinkedHashMap<>();
        reordered.put("to_ms", 10_000);
        reordered.put("from_ms", 0);
        reordered.put("icao24", "71be01");
        llm.add(toolCall("tu_1", track(0, 10_000)));
        llm.add(toolCall("tu_2", reordered));
        llm.add(answer("도달하지 않음", 100, 20));

        var outcome = agent.run("질문");

        assertThat(outcome.status()).isEqualTo(Status.REPEATED_CALL);
        assertThat(outcome.text()).isEqualTo(QueryAgent.REPEATED_CALL_TEXT);
        assertThat(outcome.toolCalls()).hasSize(1);
        assertThat(llm.requests).hasSize(2);
    }

    @Test
    void 도구_호출이_나온_뒤_토큰_예산을_넘으면_더_부르지_않는다() {
        llm.add(toolCall("tu_1", track(0, 10_000), 15_000, 6_000));
        llm.add(answer("도달하지 않음", 100, 20));

        var outcome = agent.run("질문");

        assertThat(outcome.status()).isEqualTo(Status.TOKEN_BUDGET);
        assertThat(outcome.text()).isEqualTo(QueryAgent.TOKEN_BUDGET_TEXT);
        assertThat(llm.requests).hasSize(1);
        assertThat(outcome.toolCalls()).isEmpty();
        assertThat(outcome.usage().total()).isEqualTo(21_000);
    }

    @Test
    void 최종_답이_예산을_넘어도_버리지_않는다() {
        llm.add(answer("긴 답변", 15_000, 6_000));

        var outcome = agent.run("질문");

        assertThat(outcome.status()).isEqualTo(Status.COMPLETED);
        assertThat(outcome.text()).isEqualTo("긴 답변");
    }

    @Test
    void 토큰_사용량은_호출마다_합산한다() {
        llm.add(toolCall("tu_1", track(0, 10_000), 1_000, 200));
        llm.add(answer("끝", 1_500, 300));

        var outcome = agent.run("질문");

        assertThat(outcome.usage()).isEqualTo(new Usage(2_500, 500));
    }

    @Test
    void 제한_시간이_지나면_다음_호출_전에_중단한다() {
        llm.advanceClockByMs = 31_000;
        llm.add(toolCall("tu_1", track(0, 10_000)));
        llm.add(answer("도달하지 않음", 100, 20));

        var outcome = agent.run("질문");

        assertThat(outcome.status()).isEqualTo(Status.TIMEOUT);
        assertThat(outcome.text()).isEqualTo(QueryAgent.TIMEOUT_TEXT);
        assertThat(llm.requests).hasSize(1);
    }

    @Test
    void 출력이_잘리면_잘린_텍스트와_함께_표시한다() {
        llm.add(
                new LlmResponse(
                        List.of(new ContentBlock.Text("중간까지")),
                        StopReason.MAX_TOKENS,
                        new Usage(100, 1_024)));

        var outcome = agent.run("질문");

        assertThat(outcome.status()).isEqualTo(Status.OUTPUT_TRUNCATED);
        assertThat(outcome.text()).isEqualTo("중간까지");
    }

    private static final Violation PROBLEM =
            new Violation(Violation.Code.VALUE_MISMATCH, "claims[0]: 값이 다릅니다");

    private QueryAgent agentWith(AnswerChecker checker) {
        return new QueryAgent(llm, registry, SYSTEM, AgentLimits.defaults(), clock, checker);
    }

    private static AnswerChecker.Result problem() {
        return new AnswerChecker.Result(null, List.of(PROBLEM));
    }

    @Test
    void 검증을_통과하면_파싱된_답변_문장을_돌려준다() {
        var parsed = new AgentAnswer("검증된 답", List.of(), null, "메모", List.of());
        llm.add(answer("{\"answer\":\"원문\"}", 100, 20));

        var outcome =
                agentWith((text, calls) -> new AnswerChecker.Result(parsed, List.of())).run("질문");

        assertThat(outcome.status()).isEqualTo(Status.COMPLETED);
        assertThat(outcome.text()).isEqualTo("검증된 답");
        assertThat(outcome.answer()).isSameAs(parsed);
        assertThat(outcome.violations()).isEmpty();
    }

    @Test
    void 검증에_실패하면_사유를_알려주고_한_번_다시_답하게_한다() {
        var results =
                new ArrayDeque<>(List.of(problem(), new AnswerChecker.Result(null, List.of())));
        llm.add(answer("첫 답", 100, 20));
        llm.add(answer("고친 답", 100, 20));

        var outcome = agentWith((text, calls) -> results.poll()).run("질문");

        assertThat(outcome.status()).isEqualTo(Status.COMPLETED);
        assertThat(outcome.text()).isEqualTo("고친 답");
        assertThat(outcome.violations()).containsExactly(PROBLEM);
        assertThat(llm.requests).hasSize(2);
        var retry = llm.requests.get(1).messages();
        assertThat(retry).hasSize(3);
        assertThat(retry.get(1).role()).isEqualTo(LlmMessage.Role.ASSISTANT);
        var feedback = (ContentBlock.Text) retry.get(2).content().get(0);
        assertThat(retry.get(2).role()).isEqualTo(LlmMessage.Role.USER);
        assertThat(feedback.text()).contains("검증을 통과하지 못했습니다").contains("claims[0]: 값이 다릅니다");
    }

    @Test
    void 다시_답해도_실패하면_확인_불가로_끝내고_다시_묻지_않는다() {
        llm.add(answer("첫 답", 100, 20));
        llm.add(answer("둘째 답", 100, 20));

        var outcome = agentWith((text, calls) -> problem()).run("질문");

        assertThat(outcome.status()).isEqualTo(Status.UNVERIFIED);
        assertThat(outcome.text()).startsWith("확인 불가");
        assertThat(outcome.violations()).containsExactly(PROBLEM, PROBLEM);
        assertThat(outcome.answer()).isNull();
        assertThat(llm.requests).hasSize(2);
    }

    @Test
    void 잘린_답변은_검증하지_않는다() {
        llm.add(
                new LlmResponse(
                        List.of(new ContentBlock.Text("중간까지")),
                        StopReason.MAX_TOKENS,
                        new Usage(100, 1_024)));
        var calledWith = new ArrayList<String>();

        var outcome =
                agentWith(
                                (text, calls) -> {
                                    calledWith.add(text);
                                    return problem();
                                })
                        .run("질문");

        assertThat(outcome.status()).isEqualTo(Status.OUTPUT_TRUNCATED);
        assertThat(calledWith).isEmpty();
    }

    @Test
    void 토큰을_이미_다_썼으면_다시_답하게_하지_않고_토큰_상한으로_끝낸다() {
        llm.add(answer("첫 답", 15_000, 6_000));

        var outcome = agentWith((text, calls) -> problem()).run("질문");

        assertThat(outcome.status()).isEqualTo(Status.TOKEN_BUDGET);
        assertThat(outcome.text()).isEqualTo(QueryAgent.TOKEN_BUDGET_TEXT);
        assertThat(outcome.violations()).containsExactly(PROBLEM);
        assertThat(llm.requests).hasSize(1);
    }

    @Test
    void 검증에_쓰이는_호출_기록은_도구_결과_원본을_담는다() {
        llm.add(toolCall("tu_1", track(0, 10_000)));
        llm.add(answer("답", 100, 20));
        var seen = new ArrayList<Integer>();

        agentWith(
                        (text, calls) -> {
                            seen.add(calls.size());
                            return new AnswerChecker.Result(null, List.of());
                        })
                .run("질문");

        assertThat(seen).containsExactly(1);
    }

    private static Map<String, Object> track(long fromMs, long toMs) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("icao24", "71be01");
        input.put("from_ms", fromMs);
        input.put("to_ms", toMs);
        return input;
    }

    private static LlmResponse answer(String text, int in, int out) {
        return new LlmResponse(
                List.of(new ContentBlock.Text(text)), StopReason.END_TURN, new Usage(in, out));
    }

    private static LlmResponse toolCall(String id, Map<String, Object> input) {
        return toolCall(id, input, 100, 20);
    }

    private static LlmResponse toolCall(String id, Map<String, Object> input, int in, int out) {
        return new LlmResponse(
                List.of(new ContentBlock.ToolUse(id, "get_track_summary", input)),
                StopReason.TOOL_USE,
                new Usage(in, out));
    }

    private static final class ScriptedLlm implements LlmClient {

        final List<LlmRequest> requests = new ArrayList<>();
        private final Deque<LlmResponse> responses = new ArrayDeque<>();
        private final MutableClock clock;
        long advanceClockByMs;

        ScriptedLlm(MutableClock clock) {
            this.clock = clock;
        }

        void add(LlmResponse response) {
            responses.add(response);
        }

        @Override
        public LlmResponse complete(LlmRequest request) {
            requests.add(request);
            clock.now += advanceClockByMs;
            return responses.removeFirst();
        }
    }

    private static final class MutableClock extends Clock {

        long now = 1_000_000;

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(now);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}
