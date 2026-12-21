package org.teamerum.api.auth.service;

public class LoginRateLimitedException extends RuntimeException {

    public LoginRateLimitedException() {
        super("too many login attempts");
    }
}
