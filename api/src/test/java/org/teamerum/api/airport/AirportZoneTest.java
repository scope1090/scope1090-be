package org.teamerum.api.airport;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.TestStates;
import org.teamerum.common.geo.Airport;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.geo.GeoUtil;
import org.teamerum.common.model.AircraftState;

class AirportZoneTest {

    private static final Airport RKSI =
            new Airport("RKSI", "Incheon", 37.4602, 126.4407, 23, "KR", "ICN");

    @Test
    void bbox는_반경_원을_덮는다() {
        Bbox bbox = AirportZone.bbox(RKSI, 15);

        for (double bearing = 0; bearing < 360; bearing += 30) {
            double[] point = destination(RKSI.lat(), RKSI.lon(), 14.9, bearing);
            assertThat(bbox.contains(point[0], point[1])).as("bearing " + bearing).isTrue();
        }
        assertThat(bbox.crossesDateLine()).isFalse();
    }

    @Test
    void 날짜변경선_근처_공항의_bbox는_변경선을_넘는다() {
        Airport fiji = new Airport("NFFN", "Nadi", -17.7554, 179.9, 59, "FJ", "NAN");

        Bbox bbox = AirportZone.bbox(fiji, 15);

        assertThat(bbox.crossesDateLine()).isTrue();
        assertThat(bbox.contains(-17.7554, 179.95)).isTrue();
        assertThat(bbox.contains(-17.7554, -179.97)).isTrue();
        assertThat(bbox.contains(-17.7554, 170)).isFalse();
    }

    @Test
    void 극지방은_경도_전체를_덮는다() {
        Airport pole = new Airport("ENXX", "Pole", 89.99, 10.0, 0, "NO", null);

        Bbox bbox = AirportZone.bbox(pole, 15);

        assertThat(bbox.minLon()).isEqualTo(-180);
        assertThat(bbox.maxLon()).isEqualTo(180);
        assertThat(bbox.maxLat()).isEqualTo(90);
    }

    @Test
    void 반경_안의_항공기만_가까운_순으로_고른다() {
        AircraftState near = TestStates.at("71be02", 1_000, 37.47, 126.45, null);
        AircraftState nearest = TestStates.at("71be01", 1_000, 37.4602, 126.4407, null);
        AircraftState far = TestStates.at("71be03", 1_000, 37.7, 126.4407, null);
        AircraftState sameDistance = TestStates.at("71be00", 1_000, 37.47, 126.45, null);

        List<AircraftState> result =
                AirportZone.within(RKSI, 15, List.of(near, far, nearest, sameDistance));

        assertThat(result)
                .extracting(AircraftState::icao24)
                .containsExactly("71be01", "71be00", "71be02");
    }

    @Test
    void 반경_경계는_포함한다() {
        double[] edge = destination(RKSI.lat(), RKSI.lon(), 15, 90);
        double radius = GeoUtil.haversineKm(RKSI.lat(), RKSI.lon(), edge[0], edge[1]);
        AircraftState onEdge = TestStates.at("71be01", 1_000, edge[0], edge[1], null);

        assertThat(AirportZone.within(RKSI, radius, List.of(onEdge))).hasSize(1);
        assertThat(AirportZone.within(RKSI, radius - 0.001, List.of(onEdge))).isEmpty();
    }

    private static double[] destination(double lat, double lon, double km, double bearingDeg) {
        double angular = km / 6371.0088;
        double bearing = Math.toRadians(bearingDeg);
        double lat1 = Math.toRadians(lat);
        double lon1 = Math.toRadians(lon);
        double lat2 =
                Math.asin(
                        Math.sin(lat1) * Math.cos(angular)
                                + Math.cos(lat1) * Math.sin(angular) * Math.cos(bearing));
        double lon2 =
                lon1
                        + Math.atan2(
                                Math.sin(bearing) * Math.sin(angular) * Math.cos(lat1),
                                Math.cos(angular) - Math.sin(lat1) * Math.sin(lat2));
        return new double[] {Math.toDegrees(lat2), ((Math.toDegrees(lon2) + 540) % 360) - 180};
    }
}
