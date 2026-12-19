package org.teamerum.common.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public record AircraftEvent(
        int schemaVersion,
        String eventId,
        EventType type,
        String icao24,
        String callsign,
        long tsEventMs,
        double lat,
        double lon,
        String airportIcao,
        Map<String, Object> details) {

    public static final int SCHEMA_VERSION = 1;

    public AircraftEvent {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(icao24, "icao24");
        details =
                (details == null)
                        ? null
                        : Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    /** {type}:{icao24}:{ts_event_ms} */
    public static String eventId(EventType type, String icao24, long tsEventMs) {
        return type.name() + ":" + icao24 + ":" + tsEventMs;
    }

    public static AircraftEvent of(
            EventType type,
            String icao24,
            String callsign,
            long tsEventMs,
            double lat,
            double lon,
            String airportIcao,
            Map<String, Object> details) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(icao24, "icao24");
        return new AircraftEvent(
                SCHEMA_VERSION,
                eventId(type, icao24, tsEventMs),
                type,
                icao24,
                callsign,
                tsEventMs,
                lat,
                lon,
                airportIcao,
                details);
    }
}
