package org.teamerum.api.adapter.out.redis;

import java.util.List;
import org.teamerum.common.geo.Bbox;

record SearchBox(double lon, double lat, double widthKm, double heightKm) {

    private static final double KM_PER_DEGREE = Math.toRadians(1) * 6371.0088;
    private static final double MAX_LAT = 85.05112878;
    private static final double MARGIN_RATIO = 1.01;
    private static final double MARGIN_KM = 1;

    /** bbox를 모두 덮는 GEOSEARCH BYBOX 영역 목록. 날짜변경선을 넘으면 2개, Redis 위도 한계 밖이면 0개 */
    static List<SearchBox> covering(Bbox bbox) {
        double south = Math.max(bbox.minLat(), -MAX_LAT);
        double north = Math.min(bbox.maxLat(), MAX_LAT);
        if (south > north) {
            return List.of();
        }
        if (bbox.crossesDateLine()) {
            return List.of(
                    of(south, north, bbox.minLon(), 180), of(south, north, -180, bbox.maxLon()));
        }
        return List.of(of(south, north, bbox.minLon(), bbox.maxLon()));
    }

    private static SearchBox of(double south, double north, double west, double east) {
        // 경도 1도의 길이는 적도에 가까울수록 길어서, 가장 넓은 변 기준
        double widestLat = 0;
        if (south > 0 || north < 0) {
            widestLat = Math.min(Math.abs(south), Math.abs(north));
        }
        double width = (east - west) * KM_PER_DEGREE * Math.cos(Math.toRadians(widestLat));
        double height = (north - south) * KM_PER_DEGREE;
        return new SearchBox(
                (west + east) / 2,
                (south + north) / 2,
                width * MARGIN_RATIO + MARGIN_KM,
                height * MARGIN_RATIO + MARGIN_KM);
    }
}
