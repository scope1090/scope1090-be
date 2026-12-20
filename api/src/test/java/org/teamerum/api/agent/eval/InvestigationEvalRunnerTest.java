package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.llm.LlmClientException;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentOutcome.Status;
import org.teamerum.api.agent.run.AgentRunner;

class InvestigationEvalRunnerTest {

    private static final Clock CLOCK =
            Clock.fixed(Instant.ofEpochMilli(EvalFixture.STREAM_NOW_MS), ZoneOffset.UTC);
    private static final String YAML =
            """
            cases:
              - id: a
                event: {type: SIGNAL_LOST, icao24: "71be01", callsign: "KAL123", seconds_ago: 100}
              - id: b
                event: {type: SIGNAL_LOST, icao24: "71be02", callsign: "AAR456", seconds_ago: 100}
            """;

    private final List<InvestigationGoldenLoader.InvestigationCase> cases =
            InvestigationGoldenLoader.load(YAML);

    private InvestigationEvalRunner runner(AgentRunner agent) {
        return new InvestigationEvalRunner(agent, "fake", CLOCK, cases);
    }

    private static AgentOutcome outcome(Status status) {
        return new AgentOutcome(status, "text", List.of(), new Usage(10, 5));
    }

    @Test
    void 조사_결과의_저장_상태를_기록하고_실행_결과를_돌려준다() {
        var runner = runner(question -> outcome(Status.COMPLETED));
        String question = cases.get(0).golden().question();

        AgentOutcome result = runner.run(question);

        assertThat(result.status()).isEqualTo(Status.COMPLETED);
        assertThat(runner.storedStatus(question)).isEqualTo("REJECTED");
    }

    @Test
    void 한도에_걸린_조사는_ERROR로_기록한다() {
        var runner = runner(question -> outcome(Status.ITERATION_LIMIT));
        String question = cases.get(0).golden().question();

        runner.run(question);

        assertThat(runner.storedStatus(question)).isEqualTo("ERROR");
    }

    @Test
    void 모델_호출_실패는_저장하지_않은_것으로_기록하고_원래_예외를_다시_던진다() {
        var failure = new LlmClientException("서버 오류", 500);
        var runner =
                runner(question -> {
                    throw failure;
                });
        String question = cases.get(0).golden().question();

        assertThatThrownBy(() -> runner.run(question)).isSameAs(failure);
        assertThat(runner.storedStatus(question)).isEqualTo("NOT_STORED");
    }

    @Test
    void 골든셋에_없는_질문은_거부한다() {
        var runner = runner(question -> outcome(Status.COMPLETED));

        assertThatThrownBy(() -> runner.run("다른 질문")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 분포는_실행하지_못한_케이스를_FAILED로_센다() {
        var runner = runner(question -> outcome(Status.COMPLETED));
        runner.run(cases.get(0).golden().question());

        String markdown =
                runner.distributionMarkdown(
                        cases.stream().map(item -> item.golden().question()).toList());

        assertThat(markdown).contains("| REJECTED | 1 |").contains("FAILED (그 밖의 실행 오류) | 1 |");
    }
}
