package org.teamerum.api.agent.tool;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.teamerum.api.airport.AirportDirectory;
import org.teamerum.api.airport.AirportTraffic;
import org.teamerum.api.airport.AirportZone;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.AircraftView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.EventStoreUnavailableException;
import org.teamerum.common.geo.Airport;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.EventType;

public class AirportTools {

    private static final int EVENT_FETCH_LIMIT = 1000;

    private final LiveIndex index;
    private final EventReader events;
    private final AirportDirectory airports;
    private final double radiusKm;

    public AirportTools(
            LiveIndex index, EventReader events, AirportDirectory airports, double radiusKm) {
        this.index = index;
        this.events = events;
        this.airports = airports;
        this.radiusKm = radiusKm;
    }

    public ToolResult<AirportTrafficData> getAirportTraffic(
            String callId, String icao, Integer windowMin) {
        try {
            String code = ToolInputs.airport(icao);
            int window = ToolInputs.windowMin(windowMin);
            long streamNowMs = readyStreamNowMs();
            if (!airports.available()) {
                return ToolResult.unavailable(callId, "airport data unavailable");
            }
            Airport airport = airports.find(code).orElse(null);
            if (airport == null) {
                return ToolResult.noData(callId, "airport not found");
            }
            return ToolResult.ok(callId, traffic(airport, window, streamNowMs));
        } catch (ToolInputException e) {
            return ToolResult.invalidInput(callId, e.getMessage());
        } catch (ToolUnavailableException e) {
            return ToolResult.unavailable(callId, e.getMessage());
        } catch (EventStoreUnavailableException e) {
            return ToolResult.unavailable(callId, "event store unavailable");
        }
    }

    private AirportTrafficData traffic(Airport airport, int window, long streamNowMs) {
        List<AircraftState> inside =
                AirportZone.within(
                        airport, radiusKm, index.candidatesIn(AirportZone.bbox(airport, radiusKm)));
        List<AircraftView> aircraft =
                inside.stream()
                        .limit(ToolInputs.MAX_ROWS)
                        .map(state -> AircraftView.of(state, streamNowMs))
                        .toList();

        long fromMs = Math.max(0, streamNowMs - window * 60_000L);
        List<EventView> takeoffs = recent(EventType.TAKEOFF, airport.ident(), fromMs);
        List<EventView> landings = recent(EventType.LANDING, airport.ident(), fromMs);
        List<EventView> merged = new ArrayList<>(takeoffs);
        merged.addAll(landings);
        merged.sort(
                Comparator.comparingLong(EventView::tsEventMs)
                        .reversed()
                        .thenComparing(EventView::eventId, Comparator.reverseOrder()));
        List<EventView> shown = merged.stream().limit(ToolInputs.MAX_ROWS).toList();

        return new AirportTrafficData(
                streamNowMs,
                new AirportTraffic.AirportInfo(
                        airport.ident(), airport.name(), airport.lat(), airport.lon()),
                window,
                new AirportTraffic.Counts(inside.size(), takeoffs.size(), landings.size()),
                aircraft,
                inside.size() > aircraft.size(),
                shown,
                merged.size() > shown.size());
    }

    private List<EventView> recent(EventType type, String icao, long fromMs) {
        return events.find(
                new EventQuery(type.name(), null, icao, fromMs, null, EVENT_FETCH_LIMIT));
    }

    private long readyStreamNowMs() {
        Long streamNowMs = index.streamNowMs();
        if (!index.ready() || streamNowMs == null) {
            throw new ToolUnavailableException("index warming up");
        }
        return streamNowMs;
    }
}
