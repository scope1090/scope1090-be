package org.teamerum.api.watch.controller;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.teamerum.api.auth.service.InvalidRequestException;
import org.teamerum.api.auth.service.InvalidTokenException;
import org.teamerum.api.watch.service.AlreadyWatchedException;
import org.teamerum.api.watch.service.WatchItemForbiddenException;
import org.teamerum.api.watch.service.WatchItemNotFoundException;
import org.teamerum.api.watch.service.WatchLimitExceededException;

@RestControllerAdvice(assignableTypes = WatchItemController.class)
class WatchItemExceptionHandler {

    @ExceptionHandler(InvalidRequestException.class)
    ResponseEntity<ErrorResponse> handle(InvalidRequestException e) {
        return invalid(e.getMessage(), e.param());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> handle(MethodArgumentTypeMismatchException e) {
        return invalid(e.getName() + " is invalid", e.getName());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> handle(HttpMessageNotReadableException e) {
        return invalid("request body is invalid", "body");
    }

    @ExceptionHandler(InvalidTokenException.class)
    ResponseEntity<ErrorResponse> handle(InvalidTokenException e) {
        return response(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "authentication required", null);
    }

    @ExceptionHandler(WatchItemForbiddenException.class)
    ResponseEntity<ErrorResponse> handle(WatchItemForbiddenException e) {
        return response(HttpStatus.FORBIDDEN, "FORBIDDEN", e.getMessage(), null);
    }

    @ExceptionHandler(WatchItemNotFoundException.class)
    ResponseEntity<ErrorResponse> handle(WatchItemNotFoundException e) {
        return response(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage(), null);
    }

    @ExceptionHandler(AlreadyWatchedException.class)
    ResponseEntity<ErrorResponse> handle(AlreadyWatchedException e) {
        return response(HttpStatus.CONFLICT, "ALREADY_WATCHED", e.getMessage(), null);
    }

    @ExceptionHandler(WatchLimitExceededException.class)
    ResponseEntity<ErrorResponse> handle(WatchLimitExceededException e) {
        return response(HttpStatus.CONFLICT, "WATCH_LIMIT_EXCEEDED", e.getMessage(), null);
    }

    private static ResponseEntity<ErrorResponse> invalid(String message, String param) {
        return response(
                HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", message, Map.of("param", param));
    }

    private static ResponseEntity<ErrorResponse> response(
            HttpStatus status, String code, String message, Map<String, String> details) {
        return ResponseEntity.status(status)
                .body(new ErrorResponse(new ErrorBody(code, message, details)));
    }

    record ErrorResponse(ErrorBody error) {}

    record ErrorBody(String code, String message, Map<String, String> details) {}
}
