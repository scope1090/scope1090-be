package org.teamerum.api.watch.service;

public class AlreadyWatchedException extends RuntimeException {

    public AlreadyWatchedException() {
        super("aircraft already watched");
    }
}
