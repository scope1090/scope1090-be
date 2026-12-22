package org.teamerum.api.watch.service;

public class WatchItemForbiddenException extends RuntimeException {

    public WatchItemForbiddenException() {
        super("not the author of this watch item");
    }
}
