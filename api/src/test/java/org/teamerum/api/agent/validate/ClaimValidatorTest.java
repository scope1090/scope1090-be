package org.teamerum.api.agent.validate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.validate.AgentAnswer.Claim;
import org.teamerum.api.agent.validate.Violation.Code;

class ClaimValidatorTest {

    private static ToolCallRecord ok(String callId, Object data) {
        return new ToolCallRecord(
                callId, "get_aircraft_detail", Map.of(), ToolResult.ok(callId, data));
    }

    private static AgentAnswer answer(Claim... claims) {
        return new AgentAnswer("답", List.of(claims), null, "", List.of());
    }

    private static Claim claim(String field, Object value, String callId) {
        return new Claim(field, value, callId);
    }

    private static final Map<String, Object> DETAIL =
            Map.of("icao24", "71be01", "alt_baro_ft", 12000, "gs_kt", 250.5, "on_ground", false);

    @Test
    void 값이_도구_결과와_같으면_위반이_없다() {
        var violations =
                ClaimValidator.validate(
                        answer(
                                claim("alt_baro_ft", 12000, "call_1"),
                                claim("gs_kt", 250.5, "call_1"),
                                claim("icao24", "71be01", "call_1"),
                                claim("on_ground", false, "call_1")),
                        List.of(ok("call_1", DETAIL)));

        assertThat(violations).isEmpty();
    }

    @Test
    void 정수와_소수_표기는_같은_숫자로_본다() {
        var violations =
                ClaimValidator.validate(
                        answer(claim("alt_baro_ft", 12000.0, "call_1")),
                        List.of(ok("call_1", DETAIL)));

        assertThat(violations).isEmpty();
    }

    @Test
    void 중첩된_목록_안의_필드도_찾고_여러_항공기_중_하나와_같으면_통과한다() {
        Object data =
                Map.of(
                        "count",
                        2,
                        "aircraft",
                        List.of(
                                Map.of("icao24", "71be01", "alt_baro_ft", 12000),
                                Map.of("icao24", "71be02", "alt_baro_ft", 31000)));

        var violations =
                ClaimValidator.validate(
                        answer(claim("alt_baro_ft", 31000, "call_1"), claim("count", 2, "call_1")),
                        List.of(ok("call_1", data)));

        assertThat(violations).isEmpty();
    }

    @Test
    void 값이_다르면_VALUE_MISMATCH이고_실제_값을_알려준다() {
        var violations =
                ClaimValidator.validate(
                        answer(claim("alt_baro_ft", 13000, "call_1")),
                        List.of(ok("call_1", DETAIL)));

        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).code()).isEqualTo(Code.VALUE_MISMATCH);
        assertThat(violations.get(0).detail())
                .contains("claims[0]")
                .contains("alt_baro_ft")
                .contains("13000")
                .contains("12000");
    }

    @Test
    void 숫자를_문자열로_적으면_불일치다() {
        var violations =
                ClaimValidator.validate(
                        answer(claim("alt_baro_ft", "12000", "call_1")),
                        List.of(ok("call_1", DETAIL)));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.VALUE_MISMATCH);
    }

    @Test
    void 없는_호출_ID를_인용하면_UNKNOWN_CALL이다() {
        var violations =
                ClaimValidator.validate(
                        answer(claim("alt_baro_ft", 12000, "call_9")),
                        List.of(ok("call_1", DETAIL)));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.UNKNOWN_CALL);
        assertThat(violations.get(0).detail()).contains("claims[0]").contains("call_9");
    }

    @Test
    void 결과에_없는_필드를_인용하면_FIELD_NOT_FOUND다() {
        var violations =
                ClaimValidator.validate(
                        answer(claim("vrate_fpm", -500, "call_1")), List.of(ok("call_1", DETAIL)));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.FIELD_NOT_FOUND);
        assertThat(violations.get(0).detail()).contains("vrate_fpm").contains("call_1");
    }

    @Test
    void 데이터가_없던_호출을_근거로_들면_CALL_WITHOUT_DATA다() {
        var noData =
                new ToolCallRecord(
                        "call_1", "get_events", Map.of(), ToolResult.noData("call_1", "없음"));

        var violations =
                ClaimValidator.validate(answer(claim("count", 0, "call_1")), List.of(noData));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.CALL_WITHOUT_DATA);
    }

    @Test
    void 결과_봉투의_필드는_근거가_되지_않는다() {
        var violations =
                ClaimValidator.validate(
                        answer(claim("status", "ok", "call_1")), List.of(ok("call_1", DETAIL)));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.FIELD_NOT_FOUND);
    }

    @Test
    void 콜사인은_LLM이_본_정제된_값과_비교한다() {
        var call = ok("call_1", Map.of("callsign", "kal<1"));

        assertThat(
                        ClaimValidator.validate(
                                answer(claim("callsign", "KAL1", "call_1")), List.of(call)))
                .isEmpty();
        assertThat(
                        ClaimValidator.validate(
                                answer(claim("callsign", "kal<1", "call_1")), List.of(call)))
                .extracting(Violation::code)
                .containsExactly(Code.VALUE_MISMATCH);
    }

    @Test
    void claims가_비어_있으면_위반이_없다() {
        assertThat(ClaimValidator.validate(answer(), List.of(ok("call_1", DETAIL)))).isEmpty();
    }

    @Test
    void 위반이_여럿이면_모두_순서대로_돌려준다() {
        var violations =
                ClaimValidator.validate(
                        answer(
                                claim("alt_baro_ft", 12000, "call_1"),
                                claim("alt_baro_ft", 1, "call_1"),
                                claim("nope", 1, "call_1"),
                                claim("alt_baro_ft", 12000, "call_7")),
                        List.of(ok("call_1", DETAIL)));

        assertThat(violations)
                .extracting(Violation::code)
                .containsExactly(Code.VALUE_MISMATCH, Code.FIELD_NOT_FOUND, Code.UNKNOWN_CALL);
        assertThat(violations.get(0).detail()).contains("claims[1]");
        assertThat(violations.get(1).detail()).contains("claims[2]");
        assertThat(violations.get(2).detail()).contains("claims[3]");
    }

    @Test
    void 경로_표기의_field도_마지막_키_이름으로_찾는다() {
        var call = ok("call_1", Map.of("aircraft", List.of(DETAIL)));

        var violations =
                ClaimValidator.validate(
                        answer(
                                claim("aircraft[].on_ground", false, "call_1"),
                                claim("aircraft[0].alt_baro_ft", 12000, "call_1")),
                        List.of(call));

        assertThat(violations).isEmpty();
    }

    @Test
    void 경로_표기여도_값이_다르면_VALUE_MISMATCH다() {
        var call = ok("call_1", Map.of("aircraft", List.of(DETAIL)));

        var violations =
                ClaimValidator.validate(
                        answer(claim("aircraft[].alt_baro_ft", 999, "call_1")), List.of(call));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.VALUE_MISMATCH);
    }

    @Test
    void normalizeField는_경로와_인덱스를_걷어낸다() {
        assertThat(ClaimValidator.normalizeField("on_ground")).isEqualTo("on_ground");
        assertThat(ClaimValidator.normalizeField("aircraft[].on_ground")).isEqualTo("on_ground");
        assertThat(ClaimValidator.normalizeField("aircraft[12].counts.takeoff"))
                .isEqualTo("takeoff");
    }
}
