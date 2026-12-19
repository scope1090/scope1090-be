package org.teamerum.api.agent.tool.track;

import java.util.List;

public record TrackSummary(
        int pointCount,
        long firstTsMs,
        long lastTsMs,
        long durationSec,
        double distanceNm,
        Integer maxAltitudeFt,
        Double avgAltitudeFt,
        Double maxSpeedKt,
        Double avgSpeedKt,
        int turnCount,
        int segmentCount,
        int gapCount,
        List<TrackGap> gaps) {}
