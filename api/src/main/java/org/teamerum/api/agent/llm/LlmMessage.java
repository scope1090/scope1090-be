package org.teamerum.api.agent.llm;

import java.util.List;

public record LlmMessage(Role role, List<ContentBlock> content) {

    public enum Role {
        USER,
        ASSISTANT
    }

    public static LlmMessage user(String text) {
        return new LlmMessage(Role.USER, List.of(new ContentBlock.Text(text)));
    }

    public static LlmMessage assistant(List<ContentBlock> content) {
        return new LlmMessage(Role.ASSISTANT, content);
    }

    public static LlmMessage toolResults(List<ContentBlock.ToolResultBlock> results) {
        return new LlmMessage(Role.USER, List.copyOf(results));
    }
}
