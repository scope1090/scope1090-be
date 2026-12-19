package org.teamerum.api.agent.llm;

import java.util.Map;

public sealed interface ContentBlock {

    record Text(String text) implements ContentBlock {}

    record ToolUse(String id, String name, Map<String, Object> input) implements ContentBlock {}

    record ToolResultBlock(String toolUseId, String content) implements ContentBlock {}

    record Raw(Map<String, Object> value) implements ContentBlock {}
}
