package org.teamerum.api.adapter.out.mysql;

import org.teamerum.api.event.EventView;
import org.teamerum.common.Json;

public record FlightEventRow(
        String eventId,
        String type,
        String icao24,
        String callsign,
        long tsEventMs,
        Double lat,
        Double lon,
        String airportIcao,
        String details) {

    EventView toView() {
        return new EventView(
                eventId,
                type,
                icao24,
                callsign,
                tsEventMs,
                lat,
                lon,
                airportIcao,
                details == null ? null : Json.mapper().readTree(details));
    }
}
