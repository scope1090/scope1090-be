package org.teamerum.api.port;

public class CorruptAircraftStateException extends RuntimeException {

    public CorruptAircraftStateException(String message, Throwable cause) {
        super(message, cause);
    }
}
