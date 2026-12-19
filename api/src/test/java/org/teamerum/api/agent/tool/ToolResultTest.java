package org.teamerum.api.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ToolResultTest {

    @Test
    void ok는_호출_번호와_데이터를_담고_상태는_ok이다() {
        var result = ToolResult.ok("call_1", "data");

        assertThat(result.callId()).isEqualTo("call_1");
        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(result.data()).isEqualTo("data");
        assertThat(result.message()).isNull();
    }

    @Test
    void noData는_데이터_없이_no_data_상태와_사유를_담는다() {
        var result = ToolResult.noData("call_2", "no aircraft in area");

        assertThat(result.status()).isEqualTo(ToolStatus.NO_DATA);
        assertThat(result.data()).isNull();
        assertThat(result.message()).isEqualTo("no aircraft in area");
    }

    @Test
    void invalidInput은_데이터_없이_invalid_input_상태와_사유를_담는다() {
        var result = ToolResult.invalidInput("call_3", "icao24 must match [0-9a-f]{6}");

        assertThat(result.status()).isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(result.data()).isNull();
        assertThat(result.message()).isEqualTo("icao24 must match [0-9a-f]{6}");
    }

    @Test
    void unavailable은_데이터_없이_unavailable_상태와_사유를_담는다() {
        var result = ToolResult.unavailable("call_4", "index warming up");

        assertThat(result.status()).isEqualTo(ToolStatus.UNAVAILABLE);
        assertThat(result.data()).isNull();
        assertThat(result.message()).isEqualTo("index warming up");
    }

    @Test
    void 상태는_응답에_쓰는_소문자_이름을_가진다() {
        assertThat(ToolStatus.OK.value()).isEqualTo("ok");
        assertThat(ToolStatus.NO_DATA.value()).isEqualTo("no_data");
        assertThat(ToolStatus.INVALID_INPUT.value()).isEqualTo("invalid_input");
        assertThat(ToolStatus.UNAVAILABLE.value()).isEqualTo("unavailable");
    }
}
