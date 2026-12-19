package org.teamerum.api.port;

public class EventStoreUnavailableException extends RuntimeException {

    public EventStoreUnavailableException(Throwable cause) {
        super(cause);
    }
}
