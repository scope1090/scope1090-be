package org.teamerum.api.watch.service;

public record WatchItem(
        long id,
        String icao24,
        String memo,
        long createdMs,
        long updatedMs,
        Author author,
        boolean mine) {

    public record Author(long id, String displayName) {}
}
