package org.teamerum.api.agent.validate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.validate.Violation.Code;

class DefaultAnswerCheckerTest {

    private final DefaultAnswerChecker checker = new DefaultAnswerChecker();

    private static final List<ToolCallRecord> CALLS =
            List.of(
                    new ToolCallRecord(
                            "call_1",
                            "get_aircraft_detail",
                            Map.of(),
                            ToolResult.ok("call_1", Map.of("alt_baro_ft", 12000, "age_sec", 3))));

    @Test
    void 파싱과_모든_검증을_통과하면_답변을_돌려준다() {
        var result =
                checker.check(
                        "{\"answer\":\"현재 고도는 12000ft입니다.\",\"claims\":["
                                + "{\"field\":\"alt_baro_ft\",\"value\":12000,"
                                + "\"source_call_id\":\"call_1\"}]}",
                        CALLS);

        assertThat(result.accepted()).isTrue();
        assertThat(result.answer().answer()).isEqualTo("현재 고도는 12000ft입니다.");
    }

    @Test
    void JSON이_아니면_FORMAT_ERROR_하나다() {
        var result = checker.check("그냥 문장", CALLS);

        assertThat(result.accepted()).isFalse();
        assertThat(result.answer()).isNull();
        assertThat(result.violations())
                .extracting(Violation::code)
                .containsExactly(Code.FORMAT_ERROR);
    }

    @Test
    void claims와_본문_위반을_모두_모아서_돌려준다() {
        var result =
                checker.check(
                        "{\"answer\":\"고도는 13000ft입니다.\",\"claims\":["
                                + "{\"field\":\"alt_baro_ft\",\"value\":13000,"
                                + "\"source_call_id\":\"call_1\"}]}",
                        CALLS);

        assertThat(result.accepted()).isFalse();
        assertThat(result.violations())
                .extracting(Violation::code)
                .containsExactly(Code.VALUE_MISMATCH, Code.NUMBER_NOT_IN_RESULT);
    }
}
