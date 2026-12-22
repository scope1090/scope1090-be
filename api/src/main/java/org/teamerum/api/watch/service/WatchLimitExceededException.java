package org.teamerum.api.watch.service;

public class WatchLimitExceededException extends RuntimeException {

    public WatchLimitExceededException() {
        super("watch item limit exceeded");
    }
}
