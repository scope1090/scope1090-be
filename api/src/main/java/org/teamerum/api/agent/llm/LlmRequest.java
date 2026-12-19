package org.teamerum.api.agent.llm;

import java.util.List;

public record LlmRequest(
        String system, List<LlmMessage> messages, List<ToolDefinition> tools, int maxTokens) {}
