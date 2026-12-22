package org.teamerum.api.watch.service;

public class WatchItemNotFoundException extends RuntimeException {

    public WatchItemNotFoundException() {
        super("watch item not found");
    }
}
