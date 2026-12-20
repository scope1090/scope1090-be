package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import org.teamerum.api.agent.validate.AgentAnswer.Claim;

class GoldenRunnerTest {

    private static GoldenCase golden(String id) {
        return new GoldenCase(
                id,
                "detail",
                "질문 " + id,
                List.of(new GoldenCase.ExpectedTool("get_aircraft_detail", Map.of())),
                List.of(new GoldenCase.ExpectedValue("alt_baro_ft", 12000)),
                0);
    }

    private static AgentOutcome good() {
        var call =
                new ToolCallRecord(
                        "call_1",
                        "get_aircraft_detail",
                        Map.of("icao24", "71be01"),
                        ToolResult.ok("call_1", Map.of("alt_baro_ft", 12000)));
        var answer =
                new AgentAnswer(
                        "고도는 12000ft입니다.",
                        List.of(new Claim("alt_baro_ft", 12000, "call_1")),
                        null,
                        "",
                        List.of());
        return new AgentOutcome(
                Status.COMPLETED,
                answer.answer(),
                List.of(call),
                new Usage(10, 5),
                List.of(),
                answer);
    }

    @Test
    void 케이스마다_질문을_보내고_채점한다() {
        var asked = new ArrayList<String>();
        AgentRunner runner =
                question -> {
                    asked.add(question);
                    return good();
                };

        var report = GoldenRunner.run(List.of(golden("a"), golden("b")), runner);

        assertThat(asked).containsExactly("질문 a", "질문 b");
        assertThat(report.entries()).hasSize(2);
        assertThat(report.summary().cases()).isEqualTo(2);
        assertThat(report.summary().toolAccuracy()).isEqualTo(1.0);
        assertThat(report.summary().valueMatchRate()).isEqualTo(1.0);
        assertThat(report.entries().get(0).calledTools()).containsExactly("get_aircraft_detail");
    }

    @Test
    void 한_케이스가_실패해도_나머지는_계속_돌리고_실패로_기록한다() {
        AgentRunner runner =
                question -> {
                    if (question.endsWith("a")) {
                        throw new LlmClientException("서버 오류", 500);
                    }
                    return good();
                };

        var report = GoldenRunner.run(List.of(golden("a"), golden("b")), runner);

        var failed = report.entries().get(0);
        assertThat(failed.error()).contains("LlmClientException").contains("서버 오류");
        assertThat(failed.score().toolsCorrect()).isFalse();
        assertThat(failed.score().matchedValues()).isZero();
        assertThat(failed.score().totalValues()).isEqualTo(1);
        assertThat(report.entries().get(1).error()).isNull();
        assertThat(report.summary().toolAccuracy()).isEqualTo(0.5);
    }

    @Test
    void 일반_예외도_케이스_실패로_기록한다() {
        AgentRunner runner =
                question -> {
                    throw new IllegalStateException("깨짐");
                };

        var report = GoldenRunner.run(List.of(golden("a")), runner);

        assertThat(report.entries().get(0).error()).contains("IllegalStateException");
    }

    @Test
    void 인증_오류는_전체를_중단한다() {
        var asked = new ArrayList<String>();
        AgentRunner runner =
                question -> {
                    asked.add(question);
                    throw new LlmClientException("인증 실패", 401);
                };

        assertThatThrownBy(() -> GoldenRunner.run(List.of(golden("a"), golden("b")), runner))
                .isInstanceOf(LlmClientException.class);
        assertThat(asked).hasSize(1);
    }

    @Test
    void 연속_실패가_한도에_닿으면_나머지는_실행하지_않고_건너뜀으로_기록한다() {
        var asked = new ArrayList<String>();
        AgentRunner runner =
                question -> {
                    asked.add(question);
                    throw new LlmClientException("한도 초과", 429);
                };
        var cases = List.of(golden("a"), golden("b"), golden("c"), golden("d"));

        var report = GoldenRunner.run(cases, runner, 2);

        assertThat(asked).containsExactly("질문 a", "질문 b");
        assertThat(report.entries()).hasSize(2);
        assertThat(report.skipped()).containsExactly("c", "d");
    }

    @Test
    void 성공하면_연속_실패_횟수를_다시_센다() {
        AgentRunner runner =
                question -> {
                    if (question.endsWith("a") || question.endsWith("c")) {
                        throw new LlmClientException("일시 오류", 500);
                    }
                    return good();
                };
        var cases = List.of(golden("a"), golden("b"), golden("c"), golden("d"));

        var report = GoldenRunner.run(cases, runner, 2);

        assertThat(report.entries()).hasSize(4);
        assertThat(report.skipped()).isEmpty();
    }

    @Test
    void 한도를_주지_않으면_끝까지_실행한다() {
        AgentRunner runner =
                question -> {
                    throw new IllegalStateException("깨짐");
                };

        var report = GoldenRunner.run(List.of(golden("a"), golden("b"), golden("c")), runner);

        assertThat(report.entries()).hasSize(3);
        assertThat(report.skipped()).isEmpty();
    }

    @Test
    void 결과에_상태와_호출한_도구와_응답_앞부분을_상세로_남긴다() {
        AgentRunner runner = question -> good();

        var report = GoldenRunner.run(List.of(golden("a")), runner);

        assertThat(report.entries().get(0).detail())
                .contains("상태 COMPLETED")
                .contains("get_aircraft_detail")
                .contains("icao24=71be01")
                .contains("고도는 12000ft입니다.");
    }

    @Test
    void 상세에_claims의_field와_값을_남긴다() {
        AgentRunner runner = question -> good();

        var report = GoldenRunner.run(List.of(golden("a")), runner);

        assertThat(report.entries().get(0).detail()).contains("claims [alt_baro_ft=12000]");
    }
}
