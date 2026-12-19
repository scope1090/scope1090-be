package org.teamerum.api.agent.llm;

public class LlmClientException extends RuntimeException {

    private final int statusCode;

    public LlmClientException(String message, int statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    public LlmClientException(String message, Throwable cause) {
        super(message, cause);
        this.statusCode = -1;
    }

    public int statusCode() {
        return statusCode;
    }
}
