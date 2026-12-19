package org.teamerum.api.adapter.in.rest;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.TrackReader;
import org.teamerum.api.track.TrackPoint;
import org.teamerum.api.track.TrackShaper;
import org.teamerum.api.track.TrackView;

@RestController
class TrackController {

    private static final Pattern ICAO24 = Pattern.compile("[0-9a-f]{6}");
    private static final long DEFAULT_RANGE_MS = 6 * 3_600_000L;
    private static final int DEFAULT_MAX_POINTS = 2000;
    private static final int MIN_MAX_POINTS = 2;
    private static final int MAX_MAX_POINTS = 10_000;

    private final LiveIndex index;
    private final TrackReader reader;
    private final long maxRangeMs;

    TrackController(
            LiveIndex index,
            TrackReader reader,
            @Value("${api.track.max-range-hours}") long maxRangeHours) {
        this.index = index;
        this.reader = reader;
        this.maxRangeMs = maxRangeHours * 3_600_000L;
    }

    @GetMapping("/api/v1/aircraft/{icao24}/track")
    TrackView track(
            @PathVariable("icao24") String icao24,
            @RequestParam(name = "from_ms", required = false) String fromMs,
            @RequestParam(name = "to_ms", required = false) String toMs,
            @RequestParam(name = "max_points", required = false) String maxPoints,
            @RequestParam(name = "simplify", required = false) String simplify) {
        if (!ICAO24.matcher(icao24).matches()) {
            throw ApiException.invalidParameter("icao24", "icao24 must match ^[0-9a-f]{6}$");
        }
        Long from = number("from_ms", fromMs);
        Long to = number("to_ms", toMs);
        int max = DEFAULT_MAX_POINTS;
        if (maxPoints != null) {
            max = maxPoints(maxPoints);
        }
        boolean reduce = simplify == null || bool(simplify);
        if (to == null) {
            to = streamNowMs();
        }
        if (from == null) {
            from = to - DEFAULT_RANGE_MS;
        }
        if (from > to) {
            throw ApiException.invalidParameter(
                    "from_ms", "from_ms must not be greater than to_ms");
        }
        if (to - from > maxRangeMs) {
            throw ApiException.invalidParameter(
                    "from_ms", "range must not exceed " + maxRangeMs / 3_600_000L + " hours");
        }
        List<TrackPoint> points = reader.find(icao24, from, to);
        TrackShaper.Shape shape = TrackShaper.shape(points, reduce, max);
        return new TrackView(
                icao24, from, to, shape.originalCount(), shape.simplified(), shape.segments());
    }

    private long streamNowMs() {
        Long streamNowMs = index.streamNowMs();
        if (!index.ready() || streamNowMs == null) {
            throw ApiException.notReady();
        }
        return streamNowMs;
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

    private static int maxPoints(String raw) {
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalidParameter("max_points", "max_points must be an integer");
        }
        if (value < MIN_MAX_POINTS || value > MAX_MAX_POINTS) {
            throw ApiException.invalidParameter(
                    "max_points",
                    "max_points must be between " + MIN_MAX_POINTS + " and " + MAX_MAX_POINTS);
        }
        return value;
    }

    private static boolean bool(String raw) {
        if (raw.equals("true")) {
            return true;
        }
        if (raw.equals("false")) {
            return false;
        }
        throw ApiException.invalidParameter("simplify", "simplify must be true or false");
    }
}
