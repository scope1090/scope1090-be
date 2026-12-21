package org.teamerum.api.auth.service;

public class InvalidTokenException extends RuntimeException {

    public InvalidTokenException() {
        super("invalid token");
    }
}
