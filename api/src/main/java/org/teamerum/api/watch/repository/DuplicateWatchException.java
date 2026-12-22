package org.teamerum.api.watch.repository;

public class DuplicateWatchException extends RuntimeException {

    public DuplicateWatchException() {
        super("aircraft already watched");
    }
}
