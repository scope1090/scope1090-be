package org.teamerum.api.agent.investigate;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
import org.teamerum.api.event.AnalysisStatus;
import org.teamerum.api.event.EventView;

class EventInvestigatorRunTest {

    private static final Clock CLOCK =
            Clock.fixed(Instant.ofEpochMilli(1_800_000_100_000L), ZoneOffset.UTC);
    private static final EventView EVENT =
            new EventView(
                    "SIGNAL_LOST:71be01:1800000000000",
                    "SIGNAL_LOST",
                    "71be01",
                    "KAL123",
                    1_800_000_000_000L,
                    null,
                    null,
                    null,
                    null);
    private static final List<ToolCallRecord> CALLS =
            List.of(
                    new ToolCallRecord(
                            "call_1",
                            "get_aircraft_detail",
                            Map.of(),
                            ToolResult.noData("call_1", "x")));

    private static EventInvestigator investigator(AgentRunner runner) {
        return new EventInvestigator(runner, "claude-haiku-5-5", CLOCK);
    }

    @Test
    void 조사가_끝나면_저장할_결과와_실행_결과를_함께_돌려준다() {
        AgentAnswer answer = new AgentAnswer("신호가 끊겼습니다.", List.of(), null, null, List.of());
        AgentOutcome outcome =
                new AgentOutcome(
                        Status.COMPLETED,
                        answer.answer(),
                        CALLS,
                        new Usage(10, 5),
                        List.of(),
                        answer);

        InvestigationResult result = investigator(question -> outcome).run(EVENT);

        assertThat(result.storable()).isTrue();
        assertThat(result.analysis().status()).isEqualTo(AnalysisStatus.OK);
        assertThat(result.outcome()).isSameAs(outcome);
    }

    @Test
    void 검증기가_거부한_결과도_저장_대상이다() {
        AgentOutcome outcome =
                new AgentOutcome(Status.UNVERIFIED, "확인 불가", CALLS, new Usage(10, 5));

        InvestigationResult result = investigator(question -> outcome).run(EVENT);

        assertThat(result.storable()).isTrue();
        assertThat(result.analysis().status()).isEqualTo(AnalysisStatus.REJECTED);
    }

    @Test
    void 한도에_걸린_ERROR도_저장_대상이다() {
        AgentOutcome outcome = new AgentOutcome(Status.TIMEOUT, "시간 초과", CALLS, new Usage(10, 5));

        InvestigationResult result = investigator(question -> outcome).run(EVENT);

        assertThat(result.storable()).isTrue();
        assertThat(result.analysis().status()).isEqualTo(AnalysisStatus.ERROR);
    }

    @Test
    void 모델_호출이_실패하면_저장하지_않는다() {
        InvestigationResult result =
                investigator(
                                question -> {
                                    throw new LlmClientException("unauthorized", 401);
                                })
                        .run(EVENT);

        assertThat(result.storable()).isFalse();
        assertThat(result.outcome()).isNull();
        assertThat(result.analysis().status()).isEqualTo(AnalysisStatus.ERROR);
    }
}
