package org.teamerum.api.agent.llm;

import java.util.List;
import java.util.stream.Collectors;

public record LlmResponse(List<ContentBlock> content, StopReason stopReason, Usage usage) {

    public String text() {
        return content.stream()
                .filter(ContentBlock.Text.class::isInstance)
                .map(block -> ((ContentBlock.Text) block).text())
                .collect(Collectors.joining());
    }

    public List<ContentBlock.ToolUse> toolUses() {
        return content.stream()
                .filter(ContentBlock.ToolUse.class::isInstance)
                .map(ContentBlock.ToolUse.class::cast)
                .toList();
    }
}
