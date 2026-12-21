package org.teamerum.api.adapter.in.rest;

import java.util.Map;
import org.springframework.http.HttpStatus;

class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Map<String, String> details;

    private ApiException(
            HttpStatus status, String code, String message, Map<String, String> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details;
    }

    static ApiException invalidParameter(String param, String message) {
        return new ApiException(
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", message, Map.of("param", param));
    }

    static ApiException invalidBbox(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BBOX", message, null);
    }

    static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", message, null);
    }

    static ApiException rateLimited() {
        return new ApiException(
                HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "too many agent requests", null);
    }

    static ApiException dailyLimitExceeded() {
        return new ApiException(
                HttpStatus.TOO_MANY_REQUESTS,
                "RATE_LIMITED",
                "daily agent request limit exceeded",
                null);
    }

    static ApiException notReady() {
        return new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE, "NOT_READY", "index warming up", null);
    }

    static ApiException airportDataUnavailable() {
        return new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "UPSTREAM_UNAVAILABLE",
                "airport data unavailable",
                null);
    }

    HttpStatus status() {
        return status;
    }

    String code() {
        return code;
    }

    Map<String, String> details() {
        return details;
    }
}
