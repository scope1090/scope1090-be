package org.teamerum.api.watch.repository;

public record WatchItemRow(
        long id,
        long userId,
        String authorName,
        String icao24,
        String memo,
        long createdMs,
        long updatedMs) {}
