package org.teamerum.api.agent.tool;

import com.fasterxml.jackson.annotation.JsonValue;

public enum ToolStatus {
    OK("ok"),
    NO_DATA("no_data"),
    INVALID_INPUT("invalid_input"),
    UNAVAILABLE("unavailable");

    private final String value;

    ToolStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }
}
