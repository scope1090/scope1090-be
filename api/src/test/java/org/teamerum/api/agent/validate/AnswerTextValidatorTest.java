package org.teamerum.api.agent.validate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.validate.AgentAnswer.Claim;
import org.teamerum.api.agent.validate.Violation.Code;

class AnswerTextValidatorTest {

    private static ToolCallRecord ok(String callId, Object data) {
        return new ToolCallRecord(
                callId, "get_aircraft_detail", Map.of(), ToolResult.ok(callId, data));
    }

    private static AgentAnswer answer(String text, Claim... claims) {
        return new AgentAnswer(text, List.of(claims), null, "", List.of());
    }

    private static final Map<String, Object> DETAIL =
            Map.of(
                    "icao24",
                    "71be01",
                    "callsign",
                    "KAL123",
                    "alt_baro_ft",
                    12000,
                    "gs_kt",
                    250.5,
                    "age_sec",
                    3);

    private static List<Violation> check(AgentAnswer answer, ToolCallRecord... calls) {
        return AnswerTextValidator.validate(answer, List.of(calls));
    }

    @Test
    void 본문_숫자가_claims에_있으면_통과한다() {
        var violations =
                check(
                        answer("고도는 12000ft입니다.", new Claim("alt_baro_ft", 12000, "call_1")),
                        ok("call_1", DETAIL));

        assertThat(violations).isEmpty();
    }

    @Test
    void 본문_숫자가_도구_결과에만_있어도_통과한다() {
        assertThat(check(answer("속도는 250.5kt입니다."), ok("call_1", DETAIL))).isEmpty();
    }

    @Test
    void 쉼표_표기와_소수_끝자리_0은_같은_숫자로_본다() {
        assertThat(check(answer("고도 12,000ft, 속도 250.50kt"), ok("call_1", DETAIL))).isEmpty();
    }

    @Test
    void 결과에_없는_숫자는_NUMBER_NOT_IN_RESULT다() {
        var violations = check(answer("고도는 13000ft입니다."), ok("call_1", DETAIL));

        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).code()).isEqualTo(Code.NUMBER_NOT_IN_RESULT);
        assertThat(violations.get(0).detail()).contains("13000");
    }

    @Test
    void 한글_바로_앞뒤에_붙은_숫자도_검사한다() {
        var violations = check(answer("약13000피트로 비행 중입니다."), ok("call_1", DETAIL));

        assertThat(violations)
                .extracting(Violation::code)
                .containsExactly(Code.NUMBER_NOT_IN_RESULT);
    }

    @Test
    void 콜사인과_ICAO_안의_숫자는_결과의_문자열에_있으면_통과한다() {
        assertThat(check(answer("KAL123(71be01)이 비행 중입니다."), ok("call_1", DETAIL))).isEmpty();
    }

    @Test
    void 같은_숫자가_여러_번_나와도_위반은_한_번이다() {
        var violations = check(answer("777ft, 다시 말해 777ft입니다."), ok("call_1", DETAIL));

        assertThat(violations).hasSize(1);
    }

    @Test
    void 숫자가_없는_본문은_위반이_없다() {
        assertThat(check(answer("조건에 맞는 항공기를 찾지 못했습니다."))).isEmpty();
    }

    @Test
    void age_sec이_60_이하면_현재라고_쓸_수_있다() {
        var violations =
                check(
                        answer("현재 고도는 12000ft입니다.", new Claim("alt_baro_ft", 12000, "call_1")),
                        ok("call_1", DETAIL));

        assertThat(violations).isEmpty();
    }

    @Test
    void age_sec이_60을_넘으면_현재는_STALE_CURRENT다() {
        var stale = Map.of("alt_baro_ft", 12000, "age_sec", 180);

        var violations = check(answer("현재 고도는 12000ft입니다."), ok("call_1", stale));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.STALE_CURRENT);
        assertThat(violations.get(0).detail()).contains("180");
    }

    @Test
    void 지금도_현재와_같이_취급한다() {
        var stale = Map.of("alt_baro_ft", 12000, "age_sec", 180);

        var violations = check(answer("지금 고도는 12000ft입니다."), ok("call_1", stale));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.STALE_CURRENT);
    }

    @Test
    void 몇_분_전_기준_표기는_age_sec을_분으로_바꾼_숫자를_허용한다() {
        var stale = Map.of("alt_baro_ft", 12000, "age_sec", 180);

        var violations = check(answer("3분 전 기준 고도는 12000ft입니다."), ok("call_1", stale));

        assertThat(violations).isEmpty();
    }

    @Test
    void 근거_데이터에_age_sec이_없으면_현재는_STALE_CURRENT다() {
        var events = Map.of("count", 3);

        var violations = check(answer("현재 이벤트는 3건입니다."), ok("call_1", events));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.STALE_CURRENT);
    }

    @Test
    void 목록의_항공기_중_하나라도_오래됐으면_현재는_거부한다() {
        var list =
                Map.of(
                        "aircraft",
                        List.of(Map.of("age_sec", 5), Map.of("age_sec", 200)),
                        "count",
                        2);

        var violations = check(answer("현재 2대가 있습니다."), ok("call_1", list));

        assertThat(violations).extracting(Violation::code).containsExactly(Code.STALE_CURRENT);
    }

    @Test
    void claims가_인용한_호출만_신선도_대상이다() {
        var fresh = Map.of("alt_baro_ft", 12000, "age_sec", 3);
        var stale = Map.of("alt_baro_ft", 9000, "age_sec", 500);

        var violations =
                check(
                        answer("현재 고도는 12000ft입니다.", new Claim("alt_baro_ft", 12000, "call_1")),
                        ok("call_1", fresh),
                        ok("call_2", stale));

        assertThat(violations).isEmpty();
    }

    @Test
    void 현재라는_말이_없으면_신선도는_검사하지_않는다() {
        var stale = Map.of("alt_baro_ft", 12000, "age_sec", 500);

        assertThat(check(answer("고도는 12000ft였습니다."), ok("call_1", stale))).isEmpty();
    }

    @Test
    void 데이터가_없던_호출의_숫자는_근거가_되지_않는다() {
        var noData =
                new ToolCallRecord(
                        "call_1", "get_events", Map.of(), ToolResult.noData("call_1", "0건"));

        var violations = check(answer("이벤트는 5건입니다."), noData);

        assertThat(violations)
                .extracting(Violation::code)
                .containsExactly(Code.NUMBER_NOT_IN_RESULT);
    }

    @Test
    void 도구_호출_인자의_숫자를_되풀이하는_것은_허용한다() {
        var call =
                new ToolCallRecord(
                        "call_1",
                        "get_aircraft_in_area",
                        Map.of("min_lat", 37, "max_lat", 38),
                        ToolResult.ok("call_1", Map.of("count", 3)));

        assertThat(check(answer("위도 37~38 범위에 3대가 있습니다."), call)).isEmpty();
    }

    @Test
    void 인자에도_결과에도_없는_숫자는_여전히_위반이다() {
        var call =
                new ToolCallRecord(
                        "call_1",
                        "get_aircraft_in_area",
                        Map.of("min_lat", 37),
                        ToolResult.ok("call_1", Map.of("count", 3)));

        var violations = check(answer("위도 37 범위에 9대가 있습니다."), call);

        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).detail()).contains("9");
    }

    @Test
    void 실패한_호출의_인자_숫자도_되풀이할_수_있다() {
        var failed =
                new ToolCallRecord(
                        "call_1",
                        "search_aircraft",
                        Map.of("q", "12345"),
                        ToolResult.noData("call_1", "no matching aircraft"));

        assertThat(check(answer("12345로 시작하는 항공기를 찾지 못했습니다."), failed)).isEmpty();
    }

    @Test
    void 조회_시간_범위는_시간_분_일_단위로_되풀이할_수_있다() {
        long hour = 3_600_000L;
        var call =
                new ToolCallRecord(
                        "call_1",
                        "get_events",
                        Map.of(
                                "from_ms",
                                1_000_000_000_000L,
                                "to_ms",
                                1_000_000_000_000L + 24 * hour),
                        ToolResult.ok("call_1", Map.of("count", 2)));

        assertThat(check(answer("최근 24시간 동안 2건입니다."), call)).isEmpty();
        assertThat(check(answer("최근 1440분 동안 2건입니다."), call)).isEmpty();
        assertThat(check(answer("최근 1일 동안 2건입니다."), call)).isEmpty();
    }

    @Test
    void window_min은_시간_단위로도_되풀이할_수_있다() {
        var call =
                new ToolCallRecord(
                        "call_1",
                        "get_airport_traffic",
                        Map.of("icao", "RKSI", "window_min", 120),
                        ToolResult.ok("call_1", Map.of("count", 2)));

        assertThat(check(answer("최근 2시간 동안 2건입니다."), call)).isEmpty();
    }

    @Test
    void 조회_범위와_맞지_않는_시간_숫자는_여전히_위반이다() {
        long hour = 3_600_000L;
        var call =
                new ToolCallRecord(
                        "call_1",
                        "get_events",
                        Map.of(
                                "from_ms",
                                1_000_000_000_000L,
                                "to_ms",
                                1_000_000_000_000L + 24 * hour),
                        ToolResult.ok("call_1", Map.of("count", 2)));

        assertThat(check(answer("최근 48시간 동안 2건입니다."), call)).hasSize(1);
    }

    @Test
    void 성공한_도구_결과가_없으면_숫자_없이_답하라고_안내한다() {
        var failed =
                new ToolCallRecord(
                        "call_1",
                        "get_aircraft_detail",
                        Map.of("icao24", "12345"),
                        ToolResult.invalidInput("call_1", "icao24 must match [0-9a-f]{6}"));

        var violations = check(answer("icao24는 16진수 6자리여야 합니다."), failed);

        assertThat(violations).isNotEmpty();
        assertThat(violations.get(0).detail()).contains("숫자 없이 답하세요");
    }

    @Test
    void 성공한_도구_결과가_있으면_결과_값을_인용하라고_안내한다() {
        var violations = check(answer("고도는 13000ft입니다."), ok("call_1", DETAIL));

        assertThat(violations.get(0).detail()).contains("결과에 있는 값을 그대로 인용하세요");
    }

    @Test
    void 성공한_도구_결과가_없으면_현재_표현을_검사하지_않는다() {
        var empty =
                new ToolCallRecord(
                        "call_1",
                        "get_aircraft_in_area",
                        Map.of("min_lat", 38.5),
                        ToolResult.noData("call_1", "no aircraft in area"));

        var violations = check(answer("현재 해당 범위에는 항공기가 없습니다."), empty);

        assertThat(violations).isEmpty();
    }
}
