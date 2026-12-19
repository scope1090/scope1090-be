package org.teamerum.api.agent.validate;

public record Violation(Code code, String detail) {

    public enum Code {
        UNKNOWN_CALL,
        CALL_WITHOUT_DATA,
        FIELD_NOT_FOUND,
        VALUE_MISMATCH,
        NUMBER_NOT_IN_RESULT,
        STALE_CURRENT,
        FORMAT_ERROR
    }
}
