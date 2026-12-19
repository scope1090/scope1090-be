package org.teamerum.api.agent.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class LlmMessageTest {

    @Test
    void 사용자_메시지는_텍스트_블록_하나를_가진다() {
        var message = LlmMessage.user("인천공항 근처 항공기 알려줘");

        assertThat(message.role()).isEqualTo(LlmMessage.Role.USER);
        assertThat(message.content()).containsExactly(new ContentBlock.Text("인천공항 근처 항공기 알려줘"));
    }

    @Test
    void 어시스턴트_메시지는_받은_블록을_그대로_담는다() {
        var blocks = List.<ContentBlock>of(new ContentBlock.Text("답변"));

        var message = LlmMessage.assistant(blocks);

        assertThat(message.role()).isEqualTo(LlmMessage.Role.ASSISTANT);
        assertThat(message.content()).isEqualTo(blocks);
    }

    @Test
    void 도구_결과_메시지는_사용자_역할로_결과_블록을_담는다() {
        var result = new ContentBlock.ToolResultBlock("t1", "{\"status\":\"ok\"}");

        var message = LlmMessage.toolResults(List.of(result));

        assertThat(message.role()).isEqualTo(LlmMessage.Role.USER);
        assertThat(message.content()).containsExactly(result);
    }
}
