package org.teamerum.api.event;

public record EventQuery(
        String type, String icao24, String airport, Long fromMs, Long toMs, int limit) {}
