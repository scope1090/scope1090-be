package org.teamerum.api.airport;

import java.util.Comparator;
import java.util.List;
import org.teamerum.common.geo.Airport;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.geo.GeoUtil;
import org.teamerum.common.model.AircraftState;

public final class AirportZone {

    private static final double KM_PER_DEGREE = 111.32;

    private AirportZone() {}

    /** 반경 radiusKm 원을 덮는 bbox. 날짜변경선을 넘으면 minLon이 maxLon보다 크다 */
    public static Bbox bbox(Airport airport, double radiusKm) {
        double latDelta = radiusKm / KM_PER_DEGREE;
        double minLat = Math.max(-90, airport.lat() - latDelta);
        double maxLat = Math.min(90, airport.lat() + latDelta);
        double lonDelta = radiusKm / (KM_PER_DEGREE * Math.cos(Math.toRadians(airport.lat())));
        if (!(lonDelta < 180)) {
            return new Bbox(minLat, -180, maxLat, 180);
        }
        double west = airport.lon() - lonDelta;
        double east = airport.lon() + lonDelta;
        if (west < -180) {
            west += 360;
        }
        if (east > 180) {
            east -= 360;
        }
        return new Bbox(minLat, west, maxLat, east);
    }

    /** 반경 안(경계 포함)의 항공기를 공항에서 가까운 순(동률은 icao24 순)으로 */
    public static List<AircraftState> within(
            Airport airport, double radiusKm, List<AircraftState> candidates) {
        return candidates.stream()
                .filter(state -> distanceKm(airport, state) <= radiusKm)
                .sorted(
                        Comparator.comparingDouble(
                                        (AircraftState state) -> distanceKm(airport, state))
                                .thenComparing(AircraftState::icao24))
                .toList();
    }

    private static double distanceKm(Airport airport, AircraftState state) {
        return GeoUtil.haversineKm(airport.lat(), airport.lon(), state.lat(), state.lon());
    }
}
