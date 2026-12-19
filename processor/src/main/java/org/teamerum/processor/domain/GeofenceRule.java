package org.teamerum.processor.domain;

import java.util.Objects;
import java.util.Optional;
import org.teamerum.common.geo.Airport;
import org.teamerum.common.geo.AirportIndex;
import org.teamerum.common.geo.AirportMatch;
import org.teamerum.common.geo.GeoUtil;

public final class GeofenceRule {

    public enum Kind {
        NONE,
        ENTER,
        EXIT
    }

    public record Decision(Kind kind, String airportIcao, Double distanceKm) {}

    private static final Decision NONE = new Decision(Kind.NONE, null, null);

    private final AirportIndex airports;
    private final double enterKm;
    private final double exitKm;
    private final int altMaxFt;

    public GeofenceRule(AirportIndex airports, double enterKm, double exitKm, int altMaxFt) {
        this.airports = Objects.requireNonNull(airports, "airports");
        if (Double.isNaN(enterKm) || enterKm <= 0) {
            throw new IllegalArgumentException("enterKm must be > 0: " + enterKm);
        }
        if (Double.isNaN(exitKm) || exitKm < enterKm) {
            throw new IllegalArgumentException(
                    "exitKm must be >= enterKm: exit=" + exitKm + " enter=" + enterKm);
        }
        this.enterKm = enterKm;
        this.exitKm = exitKm;
        this.altMaxFt = altMaxFt;
    }

    public Decision evaluate(
            String currentAirport, double lat, double lon, Integer altBaroFt, Boolean onGround) {
        if (currentAirport != null) {
            return evaluateInside(currentAirport, lat, lon);
        }
        return evaluateOutside(lat, lon, altBaroFt, onGround);
    }

    private Decision evaluateInside(String currentAirport, double lat, double lon) {
        Optional<Airport> airport = airports.byIcao(currentAirport);
        if (airport.isEmpty()) {
            return new Decision(Kind.EXIT, currentAirport, null);
        }
        double km = GeoUtil.haversineKm(lat, lon, airport.get().lat(), airport.get().lon());
        if (km > exitKm) {
            return new Decision(Kind.EXIT, currentAirport, km);
        }
        return NONE;
    }

    private Decision evaluateOutside(double lat, double lon, Integer altBaroFt, Boolean onGround) {
        if (!lowEnough(altBaroFt, onGround)) {
            return NONE;
        }
        Optional<AirportMatch> match = airports.nearest(lat, lon, enterKm);
        if (match.isEmpty()) {
            return NONE;
        }
        return new Decision(Kind.ENTER, match.get().airport().ident(), match.get().distanceKm());
    }

    private boolean lowEnough(Integer altBaroFt, Boolean onGround) {
        if (Boolean.TRUE.equals(onGround)) {
            return true;
        }
        return altBaroFt != null && altBaroFt <= altMaxFt;
    }
}
