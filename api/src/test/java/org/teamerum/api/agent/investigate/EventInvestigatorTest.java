package org.teamerum.api.agent.investigate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.llm.LlmClientException;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentOutcome.Status;
import org.teamerum.api.agent.run.AgentRunner;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.agent.validate.Violation;
import org.teamerum.api.event.AnalysisStatus;
import org.teamerum.api.event.EventAnalysis;
import org.teamerum.api.event.EventView;

class EventInvestigatorTest {

    private static final long NOW = 1_800_000_100_000L;
    private static final Clock CLOCK = Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC);
    private static final EventView EVENT =
            new EventView(
                    "RAPID_DESCENT:71be01:1800000000000",
                    "RAPID_DESCENT",
                    "71be01",
                    "KAL123",
                    1_800_000_000_000L,
                    37.5,
                    126.5,
                    null,
                    null);
    private static final List<ToolCallRecord> CALLS =
            List.of(
                    new ToolCallRecord(
                            "call_1",
                            "get_aircraft_detail",
                            Map.of(),
                            ToolResult.noData("call_1", "x")));
    private static final AgentAnswer ANSWER =
            new AgentAnswer(
                    "고도가 빠르게 낮아졌습니다.",
                    List.of(new AgentAnswer.Claim("alt_baro_ft", 12000, "call_1")),
                    1_800_000_050_000L,
                    "추정: 기상 영향일 수 있습니다.",
                    List.of("call_1"));

    private final List<String> requests = new ArrayList<>();

    private EventInvestigator investigator(AgentOutcome outcome) {
        return investigator(question -> {
            requests.add(question);
            return outcome;
        });
    }

    private EventInvestigator investigator(AgentRunner runner) {
        return new EventInvestigator(runner, "claude-haiku-5-5", CLOCK);
    }

    private static AgentOutcome outcome(
            Status status, List<ToolCallRecord> calls, AgentAnswer answer) {
        return new AgentOutcome(
                status,
                answer == null ? "" : answer.answer(),
                calls,
                new Usage(900, 120),
                List.of(),
                answer);
    }

    @Test
    void 검증을_통과하면_OK이고_요약_claims_토큰_모델을_담는다() {
        EventAnalysis analysis =
                investigator(outcome(Status.COMPLETED, CALLS, ANSWER)).investigate(EVENT);

        assertThat(analysis.status()).isEqualTo(AnalysisStatus.OK);
        assertThat(analysis.eventId()).isEqualTo(EVENT.eventId());
        assertThat(analysis.summary()).isEqualTo("고도가 빠르게 낮아졌습니다.\n\n참고: 추정: 기상 영향일 수 있습니다.");
        assertThat(analysis.claims().size()).isEqualTo(1);
        assertThat(analysis.claims().get(0).get("field").asString()).isEqualTo("alt_baro_ft");
        assertThat(analysis.claims().get(0).get("value").asInt()).isEqualTo(12000);
        assertThat(analysis.claims().get(0).get("source_call_id").asString()).isEqualTo("call_1");
        assertThat(analysis.model()).isEqualTo("claude-haiku-5-5");
        assertThat(analysis.tokensIn()).isEqualTo(900);
        assertThat(analysis.tokensOut()).isEqualTo(120);
        assertThat(analysis.createdMs()).isEqualTo(NOW);
    }

    @Test
    void 확인_메모가_없으면_요약에_답변만_쓴다() {
        AgentAnswer noNote =
                new AgentAnswer(ANSWER.answer(), ANSWER.claims(), null, " ", ANSWER.toolCalls());

        EventAnalysis analysis =
                investigator(outcome(Status.COMPLETED, CALLS, noNote)).investigate(EVENT);

        assertThat(analysis.summary()).isEqualTo("고도가 빠르게 낮아졌습니다.");
    }

    @Test
    void 이벤트를_조사_요청_문장으로_바꿔_실행한다() {
        investigator(outcome(Status.COMPLETED, CALLS, ANSWER)).investigate(EVENT);

        assertThat(requests).containsExactly(InvestigationRequest.text(EVENT));
    }

    @Test
    void 검증기가_거부하면_REJECTED이고_모델_응답_대신_고정_문구를_쓴다() {
        AgentOutcome unverified =
                new AgentOutcome(
                        Status.UNVERIFIED,
                        "확인 불가",
                        CALLS,
                        new Usage(2000, 300),
                        List.of(new Violation(Violation.Code.NUMBER_NOT_IN_RESULT, "x")),
                        null);

        EventAnalysis analysis = investigator(unverified).investigate(EVENT);

        assertThat(analysis.status()).isEqualTo(AnalysisStatus.REJECTED);
        assertThat(analysis.summary()).isEqualTo(EventInvestigator.REJECTED_TEXT);
        assertThat(analysis.claims().size()).isZero();
        assertThat(analysis.tokensIn()).isEqualTo(2000);
    }

    @Test
    void 도구를_한_번도_부르지_않은_완료는_REJECTED이다() {
        AgentAnswer noTool = new AgentAnswer("조사했습니다.", List.of(), null, null, List.of());

        EventAnalysis analysis =
                investigator(outcome(Status.COMPLETED, List.of(), noTool)).investigate(EVENT);

        assertThat(analysis.status()).isEqualTo(AnalysisStatus.REJECTED);
        assertThat(analysis.summary()).isEqualTo(EventInvestigator.REJECTED_TEXT);
    }

    @Test
    void 한도에_걸려_중단되면_ERROR이고_사유를_적는다() {
        for (Status status :
                List.of(
                        Status.OUTPUT_TRUNCATED,
                        Status.ITERATION_LIMIT,
                        Status.TOKEN_BUDGET,
                        Status.TIMEOUT,
                        Status.REPEATED_CALL)) {
            EventAnalysis analysis = investigator(outcome(status, CALLS, null)).investigate(EVENT);

            assertThat(analysis.status()).as(status.name()).isEqualTo(AnalysisStatus.ERROR);
            assertThat(analysis.summary())
                    .isEqualTo(EventInvestigator.ERROR_TEXT_PREFIX + status.name());
            assertThat(analysis.claims().size()).isZero();
        }
    }

    @Test
    void 모델_호출이_실패하면_ERROR이고_토큰_수는_비운다() {
        EventInvestigator failing =
                investigator(question -> {
                    throw new LlmClientException("down", 503);
                });

        EventAnalysis analysis = failing.investigate(EVENT);

        assertThat(analysis.status()).isEqualTo(AnalysisStatus.ERROR);
        assertThat(analysis.summary()).isEqualTo(EventInvestigator.LLM_ERROR_TEXT);
        assertThat(analysis.tokensIn()).isNull();
        assertThat(analysis.tokensOut()).isNull();
        assertThat(analysis.createdMs()).isEqualTo(NOW);
    }

    @Test
    void 조사하지_않는_이벤트_유형은_실행하지_않고_거부한다() {
        EventView takeoff =
                new EventView(
                        "TAKEOFF:71be01:1", "TAKEOFF", "71be01", null, 1L, null, null, null, null);

        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        investigator(outcome(Status.COMPLETED, CALLS, ANSWER))
                                .investigate(takeoff));
        assertThat(requests).isEmpty();
    }
}
