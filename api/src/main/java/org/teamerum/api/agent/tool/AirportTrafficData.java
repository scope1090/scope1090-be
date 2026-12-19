package org.teamerum.api.agent.tool;

import java.util.List;
import org.teamerum.api.airport.AirportTraffic;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.AircraftView;

public record AirportTrafficData(
        long streamNowMs,
        AirportTraffic.AirportInfo airport,
        int windowMin,
        AirportTraffic.Counts counts,
        List<AircraftView> aircraft,
        boolean aircraftTruncated,
        List<EventView> events,
        boolean eventsTruncated) {}
