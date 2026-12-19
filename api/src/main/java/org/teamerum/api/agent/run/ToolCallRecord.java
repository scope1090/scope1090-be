package org.teamerum.api.agent.run;

import java.util.Map;
import org.teamerum.api.agent.tool.ToolResult;

public record ToolCallRecord(
        String callId, String tool, Map<String, Object> input, ToolResult<?> result) {}
