package org.teamerum.api.adapter.in.rest;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.teamerum.api.agent.llm.LlmClientException;
import org.teamerum.api.port.AircraftStoreUnavailableException;
import org.teamerum.api.port.CorruptAircraftStateException;
import org.teamerum.api.port.EventStoreUnavailableException;
import org.teamerum.api.port.TrackStoreUnavailableException;

@RestControllerAdvice(
        assignableTypes = {
            AircraftController.class,
            TrackController.class,
            EventController.class,
            AirportController.class,
            AgentController.class
        })
class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorResponse> handle(ApiException e) {
        return response(e.status(), e.code(), e.getMessage(), e.details());
    }

    @ExceptionHandler(AircraftStoreUnavailableException.class)
    ResponseEntity<ErrorResponse> handle(AircraftStoreUnavailableException e) {
        log.warn("Redis 조회 실패", e);
        return response(
                HttpStatus.SERVICE_UNAVAILABLE,
                "UPSTREAM_UNAVAILABLE",
                "aircraft store unavailable",
                null);
    }

    @ExceptionHandler(TrackStoreUnavailableException.class)
    ResponseEntity<ErrorResponse> handle(TrackStoreUnavailableException e) {
        log.warn("MySQL 항적 조회 실패", e);
        return response(
                HttpStatus.SERVICE_UNAVAILABLE,
                "UPSTREAM_UNAVAILABLE",
                "track store unavailable",
                null);
    }

    @ExceptionHandler(EventStoreUnavailableException.class)
    ResponseEntity<ErrorResponse> handle(EventStoreUnavailableException e) {
        log.warn("MySQL 이벤트 조회 실패", e);
        return response(
                HttpStatus.SERVICE_UNAVAILABLE,
                "UPSTREAM_UNAVAILABLE",
                "event store unavailable",
                null);
    }

    @ExceptionHandler(LlmClientException.class)
    ResponseEntity<ErrorResponse> handle(LlmClientException e) {
        log.warn("LLM 호출 실패 (status={})", e.statusCode(), e);
        return response(HttpStatus.BAD_GATEWAY, "UPSTREAM_UNAVAILABLE", "llm unavailable", null);
    }

    @ExceptionHandler(CorruptAircraftStateException.class)
    ResponseEntity<ErrorResponse> handle(CorruptAircraftStateException e) {
        log.error("항공기 상태 복원 실패", e);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "internal error", null);
    }

    private static ResponseEntity<ErrorResponse> response(
            HttpStatus status, String code, String message, Map<String, String> details) {
        return ResponseEntity.status(status)
                .body(new ErrorResponse(new ErrorBody(code, message, details)));
    }

    record ErrorResponse(ErrorBody error) {}

    record ErrorBody(String code, String message, Map<String, String> details) {}
}
