package org.teamerum.api.track;

import java.util.List;

public record TrackView(
        String icao24,
        long fromMs,
        long toMs,
        int originalCount,
        boolean simplified,
        List<List<TrackPoint>> segments) {}
