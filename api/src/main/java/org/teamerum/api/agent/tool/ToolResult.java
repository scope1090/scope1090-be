package org.teamerum.api.agent.tool;

public record ToolResult<T>(String callId, ToolStatus status, T data, String message) {

    public static <T> ToolResult<T> ok(String callId, T data) {
        return new ToolResult<>(callId, ToolStatus.OK, data, null);
    }

    public static <T> ToolResult<T> noData(String callId, String message) {
        return new ToolResult<>(callId, ToolStatus.NO_DATA, null, message);
    }

    public static <T> ToolResult<T> invalidInput(String callId, String message) {
        return new ToolResult<>(callId, ToolStatus.INVALID_INPUT, null, message);
    }

    public static <T> ToolResult<T> unavailable(String callId, String message) {
        return new ToolResult<>(callId, ToolStatus.UNAVAILABLE, null, message);
    }
}
