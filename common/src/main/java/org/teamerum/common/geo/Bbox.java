package org.teamerum.common.geo;

/** 위경도 사각형. minLon > maxLon 이면 날짜변경선을 넘는 영역 */
public record Bbox(double minLat, double minLon, double maxLat, double maxLon) {
    public Bbox {
        if (minLat < -90 || maxLat > 90 || minLat > maxLat) {
            throw new IllegalArgumentException("invalid latitude range: " + minLat + ".." + maxLat);
        }
        if (minLon < -180 || minLon > 180 || maxLon < -180 || maxLon > 180) {
            throw new IllegalArgumentException(
                    "invalid longitude range: " + minLon + ".." + maxLon);
        }
    }

    public boolean crossesDateLine() {
        return minLon > maxLon;
    }

    public boolean contains(double lat, double lon) {
        if (lat < minLat || lat > maxLat) {
            return false;
        }
        return crossesDateLine()
                ? (lon >= minLon || lon <= maxLon)
                : (lon >= minLon && lon <= maxLon);
    }
}
