package org.teamerum.api.agent;

import java.util.Map;

public record ToolCallRecord(
        String callId, String tool, Map<String, Object> input, ToolResult<?> result) {}
