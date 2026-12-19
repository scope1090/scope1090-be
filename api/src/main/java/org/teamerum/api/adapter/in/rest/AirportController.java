package org.teamerum.api.adapter.in.rest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.airport.AirportDirectory;
import org.teamerum.api.airport.AirportTraffic;
import org.teamerum.api.airport.AirportZone;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.AircraftView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.EventReader;
import org.teamerum.common.geo.Airport;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.EventType;

@RestController
class AirportController {

    private static final Pattern AIRPORT = Pattern.compile("[A-Z]{4}");
    private static final int DEFAULT_WINDOW_MIN = 60;
    private static final int MAX_WINDOW_MIN = 1440;
    private static final int EVENT_LIMIT = 1000;

    private final LiveIndex index;
    private final EventReader events;
    private final AirportDirectory airports;
    private final double radiusKm;

    AirportController(
            LiveIndex index,
            EventReader events,
            AirportDirectory airports,
            @Value("${api.geofence.enter-km}") double radiusKm) {
        this.index = index;
        this.events = events;
        this.airports = airports;
        this.radiusKm = radiusKm;
    }

    @GetMapping("/api/v1/airports/{icao}/traffic")
    AirportTraffic traffic(
            @PathVariable("icao") String icao,
            @RequestParam(name = "window_min", required = false) String windowMin) {
        if (!AIRPORT.matcher(icao).matches()) {
            throw ApiException.invalidParameter("icao", "icao must match ^[A-Z]{4}$");
        }
        int window = windowMin == null ? DEFAULT_WINDOW_MIN : window(windowMin);
        long streamNowMs = streamNowMs();
        if (!airports.available()) {
            throw ApiException.airportDataUnavailable();
        }
        Airport airport =
                airports.find(icao).orElseThrow(() -> ApiException.notFound("airport not found"));

        List<AircraftState> inside =
                AirportZone.within(
                        airport, radiusKm, index.candidatesIn(AirportZone.bbox(airport, radiusKm)));
        List<AircraftView> aircraft =
                inside.stream().map(state -> AircraftView.of(state, streamNowMs)).toList();

        long fromMs = Math.max(0, streamNowMs - window * 60_000L);
        List<EventView> takeoffs = recent(EventType.TAKEOFF, icao, fromMs);
        List<EventView> landings = recent(EventType.LANDING, icao, fromMs);
        List<EventView> merged = new ArrayList<>(takeoffs);
        merged.addAll(landings);
        merged.sort(
                Comparator.comparingLong(EventView::tsEventMs)
                        .reversed()
                        .thenComparing(EventView::eventId, Comparator.reverseOrder()));

        return new AirportTraffic(
                streamNowMs,
                new AirportTraffic.AirportInfo(
                        airport.ident(), airport.name(), airport.lat(), airport.lon()),
                window,
                new AirportTraffic.Counts(aircraft.size(), takeoffs.size(), landings.size()),
                aircraft,
                merged);
    }

    private List<EventView> recent(EventType type, String icao, long fromMs) {
        return events.find(new EventQuery(type.name(), null, icao, fromMs, null, EVENT_LIMIT));
    }

    private long streamNowMs() {
        Long streamNowMs = index.streamNowMs();
        if (!index.ready() || streamNowMs == null) {
            throw ApiException.notReady();
        }
        return streamNowMs;
    }

    private static int window(String raw) {
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalidParameter("window_min", "window_min must be an integer");
        }
        if (value < 1 || value > MAX_WINDOW_MIN) {
            throw ApiException.invalidParameter(
                    "window_min", "window_min must be between 1 and " + MAX_WINDOW_MIN);
        }
        return value;
    }
}
