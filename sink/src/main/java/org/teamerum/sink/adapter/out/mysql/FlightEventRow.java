package org.teamerum.sink.adapter.out.mysql;

import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftEvent;

public record FlightEventRow(AircraftEvent event, String type, String details) {

    static FlightEventRow from(AircraftEvent event) {
        String details = event.details() == null ? null : Json.toJson(event.details());
        return new FlightEventRow(event, event.type().name(), details);
    }
}
