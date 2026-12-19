package org.teamerum.api.adapter.in.rest;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.live.AircraftList;
import org.teamerum.api.live.AircraftSearchResult;
import org.teamerum.api.live.AircraftView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.AircraftReader;
import org.teamerum.common.geo.Bbox;

@RestController
class AircraftController {

    private static final int MIN_QUERY = 2;
    private static final int MAX_QUERY = 8;
    private static final int SEARCH_LIMIT = 20;
    private static final Pattern ICAO24 = Pattern.compile("[0-9a-f]{6}");
    private static final int DEFAULT_LIMIT = 1000;
    private static final int MAX_LIMIT = 5000;

    private final LiveIndex index;
    private final AircraftReader reader;

    AircraftController(LiveIndex index, AircraftReader reader) {
        this.index = index;
        this.reader = reader;
    }

    @GetMapping("/api/v1/aircraft/{icao24}")
    AircraftView detail(@PathVariable("icao24") String icao24) {
        if (!ICAO24.matcher(icao24).matches()) {
            throw ApiException.invalidParameter("icao24", "icao24 must match ^[0-9a-f]{6}$");
        }
        long streamNowMs = readyStreamNowMs();
        return reader.find(icao24)
                .map(state -> AircraftView.of(state, streamNowMs))
                .orElseThrow(() -> ApiException.notFound("aircraft not found"));
    }

    @GetMapping("/api/v1/aircraft/search")
    AircraftSearchResult search(@RequestParam(name = "q", required = false) String q) {
        if (q == null || q.length() < MIN_QUERY || q.length() > MAX_QUERY) {
            throw ApiException.invalidParameter(
                    "q", "q must be " + MIN_QUERY + " to " + MAX_QUERY + " characters");
        }
        long streamNowMs = readyStreamNowMs();
        List<AircraftView> views =
                index.search(q, SEARCH_LIMIT).stream()
                        .map(state -> AircraftView.of(state, streamNowMs))
                        .toList();
        return new AircraftSearchResult(streamNowMs, views.size(), views);
    }

    @GetMapping("/api/v1/aircraft")
    AircraftList list(
            @RequestParam(name = "min_lat", required = false) String minLat,
            @RequestParam(name = "min_lon", required = false) String minLon,
            @RequestParam(name = "max_lat", required = false) String maxLat,
            @RequestParam(name = "max_lon", required = false) String maxLon,
            @RequestParam(name = "min_alt_ft", required = false) String minAltFt,
            @RequestParam(name = "limit", required = false) String limit) {
        Bbox bbox = bbox(minLat, minLon, maxLat, maxLon);
        Integer minAlt = null;
        if (minAltFt != null) {
            minAlt = integer("min_alt_ft", minAltFt);
        }
        int max = DEFAULT_LIMIT;
        if (limit != null) {
            max = integer("limit", limit);
        }
        if (max < 1 || max > MAX_LIMIT) {
            throw ApiException.invalidParameter(
                    "limit", "limit must be between 1 and " + MAX_LIMIT);
        }
        long streamNowMs = readyStreamNowMs();
        return AircraftList.of(reader.findIn(bbox), bbox, minAlt, max, streamNowMs);
    }

    private static Bbox bbox(String minLat, String minLon, String maxLat, String maxLon) {
        double south = coordinate("min_lat", minLat, 90);
        double west = coordinate("min_lon", minLon, 180);
        double north = coordinate("max_lat", maxLat, 90);
        double east = coordinate("max_lon", maxLon, 180);
        if (south > north) {
            throw ApiException.invalidBbox("min_lat must not be greater than max_lat");
        }
        return new Bbox(south, west, north, east);
    }

    private static double coordinate(String param, String raw, int limit) {
        if (raw == null) {
            throw ApiException.invalidParameter(param, param + " is required");
        }
        double value;
        try {
            value = Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalidParameter(param, param + " must be a number");
        }
        if (!(value >= -limit && value <= limit)) {
            throw ApiException.invalidParameter(
                    param, param + " must be between -" + limit + " and " + limit);
        }
        return value;
    }

    private static int integer(String param, String raw) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalidParameter(param, param + " must be an integer");
        }
    }

    private long readyStreamNowMs() {
        Long streamNowMs = index.streamNowMs();
        if (!index.ready() || streamNowMs == null) {
            throw ApiException.notReady();
        }
        return streamNowMs;
    }
}
