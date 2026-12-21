package org.teamerum.api.auth.repository;

public class DuplicateEmailException extends RuntimeException {

    public DuplicateEmailException() {
        super("duplicate email");
    }
}
