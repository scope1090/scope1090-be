package org.teamerum.api.agent.tool;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.teamerum.api.agent.llm.ToolDefinition;

public class ToolRegistry {

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public ToolRegistry(
            AircraftTools aircraft, EventTools events, AirportTools airports, TrackTools tracks) {
        register(
                "get_aircraft_in_area",
                "Aircraft currently inside a lat/lon bounding box (max 50, nearest to the center first).",
                schema(
                        List.of("min_lat", "max_lat", "min_lon", "max_lon"),
                        property("min_lat", "number", "South edge, degrees (-90 to 90)"),
                        property("max_lat", "number", "North edge, degrees (-90 to 90)"),
                        property("min_lon", "number", "West edge, degrees (-180 to 180)"),
                        property("max_lon", "number", "East edge, degrees (-180 to 180)"),
                        property(
                                "min_alt_ft",
                                "integer",
                                "Only aircraft at or above this altitude in feet")),
                (callId, args) ->
                        aircraft.getAircraftInArea(
                                callId,
                                args.number("min_lat"),
                                args.number("max_lat"),
                                args.number("min_lon"),
                                args.number("max_lon"),
                                args.intValue("min_alt_ft")));
        register(
                "search_aircraft",
                "Find aircraft whose callsign or icao24 starts with a prefix (max 20).",
                schema(
                        List.of("q"),
                        property("q", "string", "Callsign or icao24 prefix, 2 to 8 characters")),
                (callId, args) -> aircraft.searchAircraft(callId, args.string("q")));
        register(
                "get_aircraft_detail",
                "Latest state of one aircraft with age_sec and quality.",
                schema(
                        List.of("icao24"),
                        property("icao24", "string", "6 lowercase hex characters")),
                (callId, args) -> aircraft.getAircraftDetail(callId, args.string("icao24")));
        register(
                "get_track_summary",
                "Summary statistics of one aircraft's track in a time range (distance in nm, duration, altitude and speed, turns, data gaps). No raw points.",
                schema(
                        List.of("icao24", "from_ms", "to_ms"),
                        property("icao24", "string", "6 lowercase hex characters"),
                        property("from_ms", "integer", "Range start, epoch milliseconds"),
                        property(
                                "to_ms",
                                "integer",
                                "Range end, epoch milliseconds (at most 24 hours after from_ms)")),
                (callId, args) ->
                        tracks.getTrackSummary(
                                callId,
                                args.string("icao24"),
                                args.longValue("from_ms"),
                                args.longValue("to_ms")));
        register(
                "get_airport_traffic",
                "Aircraft near an airport and its recent takeoffs and landings.",
                schema(
                        List.of("icao", "window_min"),
                        property("icao", "string", "Airport ICAO code, 4 uppercase letters"),
                        property(
                                "window_min",
                                "integer",
                                "Look-back window in minutes (1 to 1440)")),
                (callId, args) ->
                        airports.getAirportTraffic(
                                callId, args.string("icao"), args.intValue("window_min")));
        register(
                "get_events",
                "Flight events in a time range (max 50, newest first).",
                schema(
                        List.of("from_ms", "to_ms"),
                        property(
                                "type",
                                "string",
                                "Event type, e.g. EMERGENCY_SQUAWK, RAPID_DESCENT, SIGNAL_LOST, TAKEOFF, LANDING"),
                        property("icao24", "string", "6 lowercase hex characters"),
                        property("airport", "string", "Airport ICAO code, 4 uppercase letters"),
                        property("from_ms", "integer", "Range start, epoch milliseconds"),
                        property(
                                "to_ms",
                                "integer",
                                "Range end, epoch milliseconds (at most 24 hours after from_ms)")),
                (callId, args) ->
                        events.getEvents(
                                callId,
                                args.string("type"),
                                args.string("icao24"),
                                args.string("airport"),
                                args.longValue("from_ms"),
                                args.longValue("to_ms")));
    }

    public List<ToolDefinition> definitions() {
        return entries.values().stream().map(Entry::definition).toList();
    }

    public ToolResult<?> execute(String callId, String name, Map<String, Object> input) {
        Entry entry = entries.get(name);
        if (entry == null) {
            return ToolResult.invalidInput(callId, "unknown tool: " + name);
        }
        try {
            return entry.handler().execute(callId, new ToolArgs(input));
        } catch (ToolInputException e) {
            return ToolResult.invalidInput(callId, e.getMessage());
        }
    }

    private void register(
            String name, String description, Map<String, Object> inputSchema, ToolHandler handler) {
        entries.put(name, new Entry(new ToolDefinition(name, description, inputSchema), handler));
    }

    @SafeVarargs
    private static Map<String, Object> schema(
            List<String> required, Map.Entry<String, Object>... properties) {
        Map<String, Object> props = new LinkedHashMap<>();
        for (Map.Entry<String, Object> property : properties) {
            props.put(property.getKey(), property.getValue());
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        schema.put("required", required);
        return schema;
    }

    private static Map.Entry<String, Object> property(
            String name, String type, String description) {
        return Map.entry(name, Map.of("type", type, "description", description));
    }

    @FunctionalInterface
    private interface ToolHandler {
        ToolResult<?> execute(String callId, ToolArgs args);
    }

    private record Entry(ToolDefinition definition, ToolHandler handler) {}
}
