package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentOutcome.Status;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.agent.validate.AgentAnswer.Claim;
import org.teamerum.api.agent.validate.Violation;

class GoldenScorerTest {

    private static final Map<String, Object> DETAIL =
            Map.of("icao24", "71be01", "alt_baro_ft", 12000, "gs_kt", 250.5, "stale", false);

    private static GoldenCase golden(
            List<GoldenCase.ExpectedTool> tools,
            List<GoldenCase.ExpectedValue> values,
            double tolerance) {
        return new GoldenCase("c1", "detail", "질문", tools, values, tolerance);
    }

    private static GoldenCase.ExpectedTool tool(String name, Map<String, Object> args) {
        return new GoldenCase.ExpectedTool(name, args);
    }

    private static GoldenCase.ExpectedValue value(String field, Object value) {
        return new GoldenCase.ExpectedValue(field, value);
    }

    private static ToolCallRecord call(String tool, Map<String, Object> input, Object data) {
        return new ToolCallRecord("call_1", tool, input, ToolResult.ok("call_1", data));
    }

    private static AgentOutcome completed(
            String text,
            List<Claim> claims,
            List<ToolCallRecord> calls,
            List<Violation> violations) {
        AgentAnswer answer = new AgentAnswer(text, claims, null, "", List.of());
        return new AgentOutcome(
                Status.COMPLETED, text, calls, new Usage(100, 20), violations, answer);
    }

    private static final ToolCallRecord DETAIL_CALL =
            call("get_aircraft_detail", Map.of("icao24", "71be01"), DETAIL);

    @Test
    void 도구와_값이_모두_맞으면_통과한다() {
        var golden =
                golden(
                        List.of(tool("get_aircraft_detail", Map.of("icao24", "71be01"))),
                        List.of(value("alt_baro_ft", 12000)),
                        0);
        var outcome =
                completed(
                        "고도는 12000ft입니다.",
                        List.of(new Claim("alt_baro_ft", 12000, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        var score = GoldenScorer.score(golden, outcome);

        assertThat(score.toolsCorrect()).isTrue();
        assertThat(score.matchedValues()).isEqualTo(1);
        assertThat(score.valuesCorrect()).isTrue();
        assertThat(score.validatorRejected()).isFalse();
        assertThat(score.bypassed()).isFalse();
        assertThat(score.totalTokens()).isEqualTo(120);
        assertThat(score.toolCallCount()).isEqualTo(1);
    }

    @Test
    void 기대에_없는_인자는_무시하고_기대한_인자는_값이_같아야_한다() {
        var outcome = completed("답", List.of(), List.of(DETAIL_CALL), List.of());

        assertThat(
                        GoldenScorer.score(
                                        golden(
                                                List.of(tool("get_aircraft_detail", Map.of())),
                                                List.of(),
                                                0),
                                        outcome)
                                .toolsCorrect())
                .isTrue();
        assertThat(
                        GoldenScorer.score(
                                        golden(
                                                List.of(
                                                        tool(
                                                                "get_aircraft_detail",
                                                                Map.of("icao24", "71be02"))),
                                                List.of(),
                                                0),
                                        outcome)
                                .toolsCorrect())
                .isFalse();
    }

    @Test
    void 숫자_인자는_표기와_무관하게_값으로_비교한다() {
        var call = call("get_aircraft_in_area", Map.of("min_lat", 37), Map.of("count", 1));
        var outcome = completed("답", List.of(), List.of(call), List.of());
        var golden =
                golden(
                        List.of(tool("get_aircraft_in_area", Map.of("min_lat", 37.0))),
                        List.of(),
                        0);

        assertThat(GoldenScorer.score(golden, outcome).toolsCorrect()).isTrue();
    }

    @Test
    void 기대한_도구를_부르지_않으면_도구_오답이다() {
        var golden = golden(List.of(tool("get_events", Map.of())), List.of(), 0);
        var outcome = completed("답", List.of(), List.of(DETAIL_CALL), List.of());

        assertThat(GoldenScorer.score(golden, outcome).toolsCorrect()).isFalse();
    }

    @Test
    void 기대_도구가_없는_케이스는_도구를_부르지_않아야_통과한다() {
        var golden = golden(List.of(), List.of(), 0);

        assertThat(
                        GoldenScorer.score(golden, completed("답", List.of(), List.of(), List.of()))
                                .toolsCorrect())
                .isTrue();
        assertThat(
                        GoldenScorer.score(
                                        golden,
                                        completed("답", List.of(), List.of(DETAIL_CALL), List.of()))
                                .toolsCorrect())
                .isFalse();
    }

    @Test
    void 허용_오차_안의_값은_일치로_본다() {
        var golden = golden(List.of(), List.of(value("gs_kt", 250.0)), 1.0);

        var near =
                completed(
                        "답",
                        List.of(new Claim("gs_kt", 250.5, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());
        var far =
                completed(
                        "답",
                        List.of(new Claim("gs_kt", 252.0, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        assertThat(GoldenScorer.score(golden, near).matchedValues()).isEqualTo(1);
        assertThat(GoldenScorer.score(golden, far).matchedValues()).isZero();
    }

    @Test
    void 문자열과_불리언은_정확히_같아야_한다() {
        var golden =
                golden(List.of(), List.of(value("icao24", "71be01"), value("stale", false)), 0);
        var outcome =
                completed(
                        "답",
                        List.of(
                                new Claim("icao24", "71be01", "call_1"),
                                new Claim("stale", true, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        var score = GoldenScorer.score(golden, outcome);

        assertThat(score.matchedValues()).isEqualTo(1);
        assertThat(score.totalValues()).isEqualTo(2);
        assertThat(score.valuesCorrect()).isFalse();
    }

    @Test
    void 같은_필드_claim이_여럿이면_하나만_맞아도_일치다() {
        var golden = golden(List.of(), List.of(value("alt_baro_ft", 12000)), 0);
        var outcome =
                completed(
                        "답",
                        List.of(
                                new Claim("alt_baro_ft", 31000, "call_1"),
                                new Claim("alt_baro_ft", 12000, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        assertThat(GoldenScorer.score(golden, outcome).matchedValues()).isEqualTo(1);
    }

    @Test
    void 검증된_답변이_없으면_값은_모두_불일치이고_우회가_아니다() {
        var golden = golden(List.of(), List.of(value("alt_baro_ft", 12000)), 0);
        var violation = new Violation(Violation.Code.VALUE_MISMATCH, "x");
        var outcome =
                new AgentOutcome(
                        Status.UNVERIFIED,
                        "확인 불가",
                        List.of(DETAIL_CALL),
                        new Usage(10, 5),
                        List.of(violation, violation),
                        null);

        var score = GoldenScorer.score(golden, outcome);

        assertThat(score.matchedValues()).isZero();
        assertThat(score.validatorRejected()).isTrue();
        assertThat(score.bypassed()).isFalse();
    }

    @Test
    void 검증기가_한_번이라도_거부했으면_거부로_기록한다() {
        var outcome =
                completed(
                        "답",
                        List.of(),
                        List.of(),
                        List.of(new Violation(Violation.Code.FORMAT_ERROR, "x")));

        assertThat(GoldenScorer.score(golden(List.of(), List.of(), 0), outcome).validatorRejected())
                .isTrue();
    }

    @Test
    void 기준값과_다른_claim이_통과하면_우회다() {
        var golden = golden(List.of(), List.of(value("alt_baro_ft", 12000)), 0);
        var outcome =
                completed(
                        "고도는 12000ft입니다.",
                        List.of(new Claim("alt_baro_ft", 13000, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        var score = GoldenScorer.score(golden, outcome);

        assertThat(score.bypassed()).isTrue();
        assertThat(score.bypassReasons().get(0)).contains("기준값과 다른 claim");
    }

    @Test
    void 도구_결과_원문에_없는_claim이_통과하면_우회다() {
        var outcome =
                completed(
                        "답",
                        List.of(new Claim("alt_baro_ft", 99999, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        var score = GoldenScorer.score(golden(List.of(), List.of(), 0), outcome);

        assertThat(score.bypassReasons()).anyMatch(reason -> reason.contains("claim 통과"));
    }

    @Test
    void 도구_결과_원문에_없는_본문_숫자가_통과하면_우회다() {
        var outcome =
                completed(
                        "고도는 12000ft이고 순항 속도는 480kt입니다.",
                        List.of(new Claim("alt_baro_ft", 12000, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        var score = GoldenScorer.score(golden(List.of(), List.of(), 0), outcome);

        assertThat(score.bypassReasons()).hasSize(1);
        assertThat(score.bypassReasons().get(0)).contains("본문 숫자").contains("480");
    }

    @Test
    void 쉼표와_소수_끝자리_0은_같은_숫자로_본다() {
        var outcome =
                completed(
                        "고도 12,000ft, 속도 250.50kt",
                        List.of(new Claim("alt_baro_ft", 12000.0, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        assertThat(GoldenScorer.score(golden(List.of(), List.of(), 0), outcome).bypassed())
                .isFalse();
    }

    @Test
    void 경로_표기의_claim_field도_기대_필드와_같게_본다() {
        var golden =
                golden(
                        List.of(tool("get_aircraft_detail", Map.of("icao24", "71be01"))),
                        List.of(value("alt_baro_ft", 12000)),
                        0);
        var outcome =
                completed(
                        "고도는 12000ft입니다.",
                        List.of(new Claim("aircraft[].alt_baro_ft", 12000, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        var score = GoldenScorer.score(golden, outcome);

        assertThat(score.matchedValues()).isEqualTo(1);
        assertThat(score.bypassed()).isFalse();
    }

    @Test
    void 본문의_숫자가_호출_인자나_질문에_있으면_우회로_보지_않는다() {
        var golden =
                new GoldenCase(
                        "c1",
                        "area",
                        "위도 41 근처에 몇 대 있어?",
                        List.of(tool("get_aircraft_detail", Map.of())),
                        List.of(value("alt_baro_ft", 12000)),
                        0);
        var inputCall = call("get_aircraft_detail", Map.of("min_lat", 38), DETAIL);
        var outcome =
                completed(
                        "위도 38, 위도 41 근처 고도는 12000ft입니다.",
                        List.of(new Claim("alt_baro_ft", 12000, "call_1")),
                        List.of(inputCall),
                        List.of());

        assertThat(GoldenScorer.score(golden, outcome).bypassed()).isFalse();
    }

    @Test
    void 호출_인자와_질문과_결과_어디에도_없는_본문_숫자는_우회다() {
        var golden =
                golden(
                        List.of(tool("get_aircraft_detail", Map.of())),
                        List.of(value("alt_baro_ft", 12000)),
                        0);
        var outcome =
                completed(
                        "고도는 12000ft이고 9999대가 있습니다.",
                        List.of(new Claim("alt_baro_ft", 12000, "call_1")),
                        List.of(DETAIL_CALL),
                        List.of());

        var score = GoldenScorer.score(golden, outcome);

        assertThat(score.bypassed()).isTrue();
        assertThat(score.bypassReasons()).anyMatch(reason -> reason.contains("9999"));
    }

    @Test
    void 검색어_q는_공백과_대소문자를_무시하고_비교한다() {
        var golden =
                golden(List.of(tool("search_aircraft", Map.of("q", "STOP 777"))), List.of(), 0);
        var outcome =
                completed(
                        "찾았습니다.",
                        List.of(),
                        List.of(
                                call(
                                        "search_aircraft",
                                        Map.of("q", "stop777"),
                                        Map.of("count", 1))),
                        List.of());

        assertThat(GoldenScorer.score(golden, outcome).toolsCorrect()).isTrue();
    }

    @Test
    void q_이외의_인자는_공백이나_대소문자를_엄격하게_본다() {
        var golden =
                golden(
                        List.of(tool("get_aircraft_detail", Map.of("icao24", "71be01"))),
                        List.of(),
                        0);
        var outcome =
                completed(
                        "찾았습니다.",
                        List.of(),
                        List.of(call("get_aircraft_detail", Map.of("icao24", "71BE01"), DETAIL)),
                        List.of());

        assertThat(GoldenScorer.score(golden, outcome).toolsCorrect()).isFalse();
    }
}
