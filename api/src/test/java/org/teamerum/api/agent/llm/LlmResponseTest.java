package org.teamerum.api.agent.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LlmResponseTest {

    @Test
    void 텍스트_블록만_이어서_돌려준다() {
        var response =
                new LlmResponse(
                        List.of(
                                new ContentBlock.Text("첫째"),
                                new ContentBlock.ToolUse(
                                        "t1", "search_aircraft", Map.of("q", "KAL")),
                                new ContentBlock.Text("둘째")),
                        StopReason.TOOL_USE,
                        new Usage(10, 5));

        assertThat(response.text()).isEqualTo("첫째둘째");
    }

    @Test
    void 도구_호출_블록만_골라_돌려준다() {
        var toolUse = new ContentBlock.ToolUse("t1", "search_aircraft", Map.of("q", "KAL"));
        var response =
                new LlmResponse(
                        List.of(new ContentBlock.Text("검색하겠습니다"), toolUse),
                        StopReason.TOOL_USE,
                        new Usage(10, 5));

        assertThat(response.toolUses()).containsExactly(toolUse);
    }

    @Test
    void 내용이_없으면_빈_텍스트와_빈_목록이다() {
        var response = new LlmResponse(List.of(), StopReason.END_TURN, new Usage(0, 0));

        assertThat(response.text()).isEmpty();
        assertThat(response.toolUses()).isEmpty();
    }

    @Test
    void 사용량은_입력과_출력_토큰의_합을_낸다() {
        assertThat(new Usage(1_200, 300).total()).isEqualTo(1_500);
    }
}
