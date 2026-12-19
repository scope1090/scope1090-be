package org.teamerum.api.track;

public record TrackPoint(
        long tsEventMs, double lat, double lon, Integer altBaroFt, Double gsKt, Double trackDeg) {}
