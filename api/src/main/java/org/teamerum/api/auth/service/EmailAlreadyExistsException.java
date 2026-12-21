package org.teamerum.api.auth.service;

public class EmailAlreadyExistsException extends RuntimeException {

    public EmailAlreadyExistsException() {
        super("email already exists");
    }
}
