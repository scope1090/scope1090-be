package org.teamerum.api.airport;

import java.util.List;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.AircraftView;

public record AirportTraffic(
        long streamNowMs,
        AirportInfo airport,
        int windowMin,
        Counts counts,
        List<AircraftView> aircraft,
        List<EventView> events) {

    public record AirportInfo(String icao, String name, double lat, double lon) {}

    public record Counts(int aircraft, int takeoff, int landing) {}
}
