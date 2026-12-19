package org.teamerum.api.adapter.in.rest;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.event.EventList;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.EventReader;
import org.teamerum.common.model.EventType;

@RestController
class EventController {

    private static final Pattern ICAO24 = Pattern.compile("[0-9a-f]{6}");
    private static final Pattern AIRPORT = Pattern.compile("[A-Z]{4}");
    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 1000;

    private final LiveIndex index;
    private final EventReader reader;

    EventController(LiveIndex index, EventReader reader) {
        this.index = index;
        this.reader = reader;
    }

    @GetMapping("/api/v1/events")
    EventList events(
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "icao24", required = false) String icao24,
            @RequestParam(name = "airport", required = false) String airport,
            @RequestParam(name = "from_ms", required = false) String fromMs,
            @RequestParam(name = "to_ms", required = false) String toMs,
            @RequestParam(name = "limit", required = false) String limit) {
        if (type != null && !isEventType(type)) {
            throw ApiException.invalidParameter("type", "type must be an event type");
        }
        if (icao24 != null && !ICAO24.matcher(icao24).matches()) {
            throw ApiException.invalidParameter("icao24", "icao24 must match ^[0-9a-f]{6}$");
        }
        if (airport != null && !AIRPORT.matcher(airport).matches()) {
            throw ApiException.invalidParameter("airport", "airport must match ^[A-Z]{4}$");
        }
        Long from = number("from_ms", fromMs);
        Long to = number("to_ms", toMs);
        if (from != null && to != null && from > to) {
            throw ApiException.invalidParameter(
                    "from_ms", "from_ms must not be greater than to_ms");
        }
        int max = limit == null ? DEFAULT_LIMIT : limit(limit);
        long streamNowMs = streamNowMs();
        List<EventView> events = reader.find(new EventQuery(type, icao24, airport, from, to, max));
        return new EventList(streamNowMs, events.size(), events);
    }

    private long streamNowMs() {
        Long streamNowMs = index.streamNowMs();
        if (!index.ready() || streamNowMs == null) {
            throw ApiException.notReady();
        }
        return streamNowMs;
    }

    private static boolean isEventType(String value) {
        for (EventType type : EventType.values()) {
            if (type.name().equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static Long number(String param, String raw) {
        if (raw == null) {
            return null;
        }
        try {
            long value = Long.parseLong(raw);
            if (value < 0) {
                throw ApiException.invalidParameter(param, param + " must not be negative");
            }
            return value;
        } catch (NumberFormatException e) {
            throw ApiException.invalidParameter(param, param + " must be an integer");
        }
    }

    private static int limit(String raw) {
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalidParameter("limit", "limit must be an integer");
        }
        if (value < 1 || value > MAX_LIMIT) {
            throw ApiException.invalidParameter(
                    "limit", "limit must be between 1 and " + MAX_LIMIT);
        }
        return value;
    }
}
