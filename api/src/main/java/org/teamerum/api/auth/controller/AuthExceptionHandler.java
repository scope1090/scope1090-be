package org.teamerum.api.auth.controller;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.teamerum.api.auth.service.EmailAlreadyExistsException;
import org.teamerum.api.auth.service.InvalidRequestException;

@RestControllerAdvice(assignableTypes = AuthController.class)
class AuthExceptionHandler {

    @ExceptionHandler(InvalidRequestException.class)
    ResponseEntity<ErrorResponse> handle(InvalidRequestException e) {
        return response(
                HttpStatus.BAD_REQUEST,
                "INVALID_PARAMETER",
                e.getMessage(),
                Map.of("param", e.param()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> handle(HttpMessageNotReadableException e) {
        return response(
                HttpStatus.BAD_REQUEST,
                "INVALID_PARAMETER",
                "request body is invalid",
                Map.of("param", "body"));
    }

    @ExceptionHandler(EmailAlreadyExistsException.class)
    ResponseEntity<ErrorResponse> handle(EmailAlreadyExistsException e) {
        return response(HttpStatus.CONFLICT, "EMAIL_ALREADY_EXISTS", e.getMessage(), null);
    }

    private static ResponseEntity<ErrorResponse> response(
            HttpStatus status, String code, String message, Map<String, String> details) {
        return ResponseEntity.status(status)
                .body(new ErrorResponse(new ErrorBody(code, message, details)));
    }

    record ErrorResponse(ErrorBody error) {}

    record ErrorBody(String code, String message, Map<String, String> details) {}
}
