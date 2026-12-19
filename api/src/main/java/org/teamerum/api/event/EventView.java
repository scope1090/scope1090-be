package org.teamerum.api.event;

import tools.jackson.databind.JsonNode;

public record EventView(
        String eventId,
        String type,
        String icao24,
        String callsign,
        long tsEventMs,
        Double lat,
        Double lon,
        String airportIcao,
        JsonNode details) {}
