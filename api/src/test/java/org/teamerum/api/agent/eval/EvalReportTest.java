package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentOutcome.Status;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.agent.validate.AgentAnswer.Claim;

class EvalReportTest {

    private static GoldenCase golden(String id) {
        return new GoldenCase(
                id,
                "detail",
                "질문 " + id,
                List.of(new GoldenCase.ExpectedTool("get_events", Map.of())),
                List.of(new GoldenCase.ExpectedValue("count", 3)),
                0);
    }

    private static EvalReport.Entry entry(String id, int claimed) {
        var golden = golden(id);
        var answer =
                new AgentAnswer(
                        "답", List.of(new Claim("count", claimed, "call_1")), null, "", List.of());
        var outcome =
                new AgentOutcome(
                        Status.COMPLETED, "답", List.of(), new Usage(10, 5), List.of(), answer);
        return new EvalReport.Entry(golden, GoldenScorer.score(golden, outcome), List.of(), null);
    }

    @Test
    void 요약과_케이스별_표를_마크다운으로_만든다() {
        var report = new EvalReport(List.of(entry("ok", 3), entry("bad", 2)));
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("모델", "test-model");

        String markdown = report.toMarkdown(meta);

        assertThat(markdown)
                .startsWith("# Agent 골든셋 평가")
                .contains("- 모델: test-model")
                .contains("| 케이스 수 | 2 |")
                .contains("| 수치 일치율 | 50.0% (1/2) |")
                .contains("| id | 상태 | 도구 | 값 | 거부 | 우회 | 호출 | 토큰 |")
                .contains("| ok | completed |")
                .contains("| bad | completed |");
    }

    @Test
    void 목표_충족_여부를_함께_적는다() {
        var report = new EvalReport(List.of(entry("bad", 2)));

        String markdown = report.toMarkdown(Map.of());

        assertThat(markdown).contains("수치 일치율 95% 이상: 미충족");
    }

    @Test
    void 도구_결과에_없는_claim이_통과하면_우회_미충족으로_적는다() {
        var report = new EvalReport(List.of(entry("bad", 2)));

        String markdown = report.toMarkdown(Map.of());

        assertThat(markdown).contains("검증기 우회 0건: 미충족").contains("| bad | completed |");
        assertThat(markdown).contains("우회: 도구 결과 원문에 없는 claim 통과");
    }

    @Test
    void 실패한_케이스는_사유를_상세에_적는다() {
        var report = new EvalReport(List.of(entry("bad", 2)));

        String markdown = report.toMarkdown(Map.of());

        assertThat(markdown)
                .contains("## 실패 상세")
                .contains("**bad**")
                .contains("도구 불일치")
                .contains("값 일치 0/1");
    }

    @Test
    void 오류_케이스는_ERROR로_표시하고_오류_문장을_적는다() {
        var golden = golden("err");
        var report =
                new EvalReport(
                        List.of(
                                new EvalReport.Entry(
                                        golden,
                                        CaseScore.failed(golden),
                                        List.of(),
                                        "IllegalStateException: 깨짐")));

        String markdown = report.toMarkdown(Map.of());

        assertThat(markdown).contains("| err | ERROR |").contains("오류: IllegalStateException: 깨짐");
    }

    @Test
    void 문제가_없으면_실패_상세를_쓰지_않는다() {
        var golden = golden("ok");
        var answer =
                new AgentAnswer("답", List.of(new Claim("count", 3, "call_1")), null, "", List.of());
        var outcome =
                new AgentOutcome(
                        Status.COMPLETED,
                        "답",
                        List.of(
                                new org.teamerum.api.agent.tool.ToolCallRecord(
                                        "call_1",
                                        "get_events",
                                        Map.of(),
                                        org.teamerum.api.agent.tool.ToolResult.ok(
                                                "call_1", Map.of("count", 3)))),
                        new Usage(10, 5),
                        List.of(),
                        answer);
        var report =
                new EvalReport(
                        List.of(
                                new EvalReport.Entry(
                                        golden,
                                        GoldenScorer.score(golden, outcome),
                                        List.of("get_events"),
                                        null)));

        String markdown = report.toMarkdown(Map.of());

        assertThat(markdown).doesNotContain("실패 상세");
        assertThat(markdown).contains("수치 일치율 95% 이상: 충족");
    }

    @Test
    void 건너뛴_케이스가_있으면_중단_사유와_id를_적는다() {
        var report = new EvalReport(List.of(entry("ok", 3)), List.of("x", "y"));

        String markdown = report.toMarkdown(Map.of());

        assertThat(markdown).contains("중단: 연속 실패로 2개 케이스를 실행하지 않았다 [x, y]");
        assertThat(markdown).contains("| 케이스 수 | 1 |");
    }

    @Test
    void 건너뛴_케이스가_없으면_중단_문구를_쓰지_않는다() {
        var report = new EvalReport(List.of(entry("ok", 3)));

        assertThat(report.toMarkdown(Map.of())).doesNotContain("중단");
    }

    @Test
    void 실패_상세에_진단_정보를_함께_적는다() {
        var base = entry("bad", 2);
        var entry =
                new EvalReport.Entry(
                        base.golden(), base.score(), List.of(), null, "상태 COMPLETED; 응답 틀린 답");

        String markdown = new EvalReport(List.of(entry)).toMarkdown(Map.of());

        assertThat(markdown).contains("- 상세: 상태 COMPLETED; 응답 틀린 답");
    }

    @Test
    void 검증기가_거부했던_케이스는_통과해도_상세에_적는다() {
        var golden = golden("ok");
        var violation =
                new org.teamerum.api.agent.validate.Violation(
                        org.teamerum.api.agent.validate.Violation.Code.NUMBER_NOT_IN_RESULT, "7");
        var answer =
                new AgentAnswer("답", List.of(new Claim("count", 3, "call_1")), null, "", List.of());
        var outcome =
                new AgentOutcome(
                        Status.COMPLETED,
                        "답",
                        List.of(
                                new org.teamerum.api.agent.tool.ToolCallRecord(
                                        "call_1",
                                        "get_events",
                                        Map.of(),
                                        org.teamerum.api.agent.tool.ToolResult.ok(
                                                "call_1", Map.of("count", 3)))),
                        new Usage(10, 5),
                        List.of(violation),
                        answer);
        var entry =
                new EvalReport.Entry(
                        golden,
                        GoldenScorer.score(golden, outcome),
                        List.of("get_events"),
                        null,
                        "상태 COMPLETED; 검증기 거부 [NUMBER_NOT_IN_RESULT(7)]");

        String markdown = new EvalReport(List.of(entry)).toMarkdown(Map.of());

        assertThat(markdown).contains("## 실패 상세").contains("NUMBER_NOT_IN_RESULT(7)");
    }
}
