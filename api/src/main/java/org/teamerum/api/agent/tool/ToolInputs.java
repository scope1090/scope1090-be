package org.teamerum.api.agent.tool;

import java.util.regex.Pattern;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.EventType;

public final class ToolInputs {

    public static final int MAX_ROWS = 50;
    public static final int MAX_SEARCH_ROWS = 20;
    public static final long MAX_RANGE_MS = 24 * 60 * 60 * 1000L;

    private static final Pattern ICAO24 = Pattern.compile("[0-9a-f]{6}");
    private static final Pattern AIRPORT = Pattern.compile("[A-Z]{4}");
    private static final int MIN_QUERY = 2;
    private static final int MAX_QUERY = 8;
    private static final int MIN_WINDOW_MIN = 1;
    private static final int MAX_WINDOW_MIN = 1440;

    private ToolInputs() {}

    public static String icao24(String raw) {
        if (raw == null || !ICAO24.matcher(raw).matches()) {
            throw new ToolInputException("icao24 must match [0-9a-f]{6}");
        }
        return raw;
    }

    public static String optionalIcao24(String raw) {
        return raw == null ? null : icao24(raw);
    }

    public static String airport(String raw) {
        if (raw == null || !AIRPORT.matcher(raw).matches()) {
            throw new ToolInputException("airport must match [A-Z]{4}");
        }
        return raw;
    }

    public static String optionalAirport(String raw) {
        return raw == null ? null : airport(raw);
    }

    public static String query(String raw) {
        if (raw == null || raw.length() < MIN_QUERY || raw.length() > MAX_QUERY) {
            throw new ToolInputException(
                    "q must be " + MIN_QUERY + " to " + MAX_QUERY + " characters");
        }
        return raw;
    }

    public static int windowMin(Integer raw) {
        if (raw == null || raw < MIN_WINDOW_MIN || raw > MAX_WINDOW_MIN) {
            throw new ToolInputException(
                    "window_min must be between " + MIN_WINDOW_MIN + " and " + MAX_WINDOW_MIN);
        }
        return raw;
    }

    public static TimeRange timeRange(Long fromMs, Long toMs) {
        if (fromMs == null || fromMs < 0) {
            throw new ToolInputException("from_ms must be a non-negative integer");
        }
        if (toMs == null || toMs < 0) {
            throw new ToolInputException("to_ms must be a non-negative integer");
        }
        if (fromMs > toMs) {
            throw new ToolInputException("from_ms must not be greater than to_ms");
        }
        if (toMs - fromMs > MAX_RANGE_MS) {
            throw new ToolInputException("time range must not exceed 24 hours");
        }
        return new TimeRange(fromMs, toMs);
    }

    public static Bbox bbox(Double minLat, Double maxLat, Double minLon, Double maxLon) {
        double south = coordinate("min_lat", minLat);
        double north = coordinate("max_lat", maxLat);
        double west = coordinate("min_lon", minLon);
        double east = coordinate("max_lon", maxLon);
        try {
            return new Bbox(south, west, north, east);
        } catch (IllegalArgumentException e) {
            throw new ToolInputException(e.getMessage());
        }
    }

    public static String optionalEventType(String raw) {
        if (raw == null) {
            return null;
        }
        for (EventType type : EventType.values()) {
            if (type.name().equals(raw)) {
                return raw;
            }
        }
        throw new ToolInputException("type must be an event type");
    }

    private static double coordinate(String name, Double raw) {
        if (raw == null || raw.isNaN() || raw.isInfinite()) {
            throw new ToolInputException(name + " must be a finite number");
        }
        return raw;
    }
}
