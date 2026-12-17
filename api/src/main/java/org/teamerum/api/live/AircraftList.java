package org.teamerum.api.live;

import java.util.Comparator;
import java.util.List;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.geo.GeoUtil;
import org.teamerum.common.model.AircraftState;

public record AircraftList(
        long streamNowMs, int count, boolean truncated, List<AircraftView> aircraft) {

    /** 후보를 bbox와 고도로 거른 뒤 bbox 중심에서 가까운 순(동률은 icao24 순)으로 limit건 선택 */
    public static AircraftList of(
            List<AircraftState> candidates,
            Bbox bbox,
            Integer minAltFt,
            int limit,
            long streamNowMs) {
        double centerLat = (bbox.minLat() + bbox.maxLat()) / 2;
        double centerLon = centerLon(bbox);
        List<AircraftState> matched =
                candidates.stream()
                        .filter(state -> bbox.contains(state.lat(), state.lon()))
                        .filter(state -> highEnough(state, minAltFt))
                        .sorted(
                                Comparator.comparingDouble((AircraftState state) ->
                                                GeoUtil.haversineKm(
                                                        centerLat,
                                                        centerLon,
                                                        state.lat(),
                                                        state.lon()))
                                        .thenComparing(AircraftState::icao24))
                        .toList();
        List<AircraftView> views =
                matched.stream()
                        .limit(limit)
                        .map(state -> AircraftView.of(state, streamNowMs))
                        .toList();
        return new AircraftList(streamNowMs, views.size(), matched.size() > limit, views);
    }

    private static boolean highEnough(AircraftState state, Integer minAltFt) {
        return minAltFt == null || (state.altBaroFt() != null && state.altBaroFt() >= minAltFt);
    }

    private static double centerLon(Bbox bbox) {
        if (!bbox.crossesDateLine()) {
            return (bbox.minLon() + bbox.maxLon()) / 2;
        }
        double center = (bbox.minLon() + bbox.maxLon() + 360) / 2;
        if (center > 180) {
            return center - 360;
        }
        return center;
    }
}
