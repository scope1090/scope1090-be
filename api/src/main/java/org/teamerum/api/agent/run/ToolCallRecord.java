package org.teamerum.api.agent.run;

import org.teamerum.api.agent.tool.ToolResult;

import java.util.Map;

public record ToolCallRecord(
        String callId, String tool, Map<String, Object> input, ToolResult<?> result) {}
