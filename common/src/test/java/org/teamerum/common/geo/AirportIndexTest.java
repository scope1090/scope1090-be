package org.teamerum.common.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.StringReader;
import org.junit.jupiter.api.Test;

class AirportIndexTest {

    private static final String HEADER =
            "id,ident,type,name,latitude_deg,longitude_deg,elevation_ft,continent,iso_country,"
                    + "iso_region,municipality,scheduled_service,gps_code,icao_code,iata_code,"
                    + "local_code,home_link,wikipedia_link,keywords";

    private static final String INCHEON =
            row(
                    "RKSI",
                    "large_airport",
                    "Incheon International Airport",
                    "37.4691",
                    "126.451",
                    "23",
                    "yes",
                    "ICN");

    private static final String GIMPO =
            row("RKSS", "large_airport", "Gimpo", "37.5583", "126.7906", "58", "yes", "GMP");

    private static final String JEJU =
            row("RKPC", "medium_airport", "Jeju", "33.5113", "126.4930", "118", "yes", "CJU");

    @Test
    void 정기편_있는_large_medium만_인덱싱한다() {
        AirportIndex index =
                index(
                        INCHEON,
                        row(
                                "RKSS",
                                "large_airport",
                                "Gimpo",
                                "37.5583",
                                "126.7906",
                                "58",
                                "yes",
                                "GMP"),
                        row(
                                "RKPC",
                                "medium_airport",
                                "Jeju",
                                "33.5113",
                                "126.4930",
                                "118",
                                "yes",
                                "CJU"),
                        row("RKXX", "small_airport", "Small", "37.0", "127.0", "10", "yes", ""),
                        row("RKHH", "heliport", "Heli", "37.1", "127.1", "10", "yes", ""),
                        row("RKNN", "large_airport", "NoService", "37.2", "127.2", "10", "no", ""),
                        row("RKCC", "closed_airport", "Closed", "37.3", "127.3", "10", "yes", ""));

        assertThat(index.size()).isEqualTo(3);
        assertThat(index.byIcao("RKSI")).isPresent();
        assertThat(index.byIcao("RKSS")).isPresent();
        assertThat(index.byIcao("RKPC")).isPresent();
        assertThat(index.byIcao("RKXX")).isEmpty();
        assertThat(index.byIcao("RKNN")).isEmpty();
    }

    @Test
    void byIcao는_대소문자를_구분하지_않는다() {
        AirportIndex index = index(INCHEON);

        Airport airport = index.byIcao("rksi").orElseThrow();

        assertThat(airport.ident()).isEqualTo("RKSI");
        assertThat(airport.name()).isEqualTo("Incheon International Airport");
        assertThat(airport.lat()).isEqualTo(37.4691);
        assertThat(airport.lon()).isEqualTo(126.451);
        assertThat(airport.elevationFt()).isEqualTo(23);
        assertThat(airport.isoCountry()).isEqualTo("KR");
        assertThat(airport.iataCode()).isEqualTo("ICN");
        assertThat(index.byIcao("ZZZZ")).isEmpty();
    }

    @Test
    void 따옴표_안의_쉼표와_이스케이프를_처리한다() {
        AirportIndex index =
                index(
                        row(
                                "RKSS",
                                "large_airport",
                                "\"Gimpo, Seoul\"",
                                "37.5583",
                                "126.7906",
                                "58",
                                "yes",
                                "GMP"),
                        row(
                                "RKPC",
                                "medium_airport",
                                "\"A \"\"Quoted\"\" Airport\"",
                                "33.5",
                                "126.5",
                                "118",
                                "yes",
                                "CJU"));

        assertThat(index.byIcao("RKSS").orElseThrow().name()).isEqualTo("Gimpo, Seoul");
        assertThat(index.byIcao("RKPC").orElseThrow().name()).isEqualTo("A \"Quoted\" Airport");
    }

    @Test
    void 좌표가_없거나_잘못된_행은_건너뛴다() {
        AirportIndex index =
                index(
                        INCHEON,
                        row("AAAA", "large_airport", "NoLat", "", "127.0", "1", "yes", ""),
                        row("BBBB", "large_airport", "BadLat", "abc", "127.0", "1", "yes", ""),
                        row("CCCC", "large_airport", "LatRange", "91", "127.0", "1", "yes", ""),
                        row("DDDD", "large_airport", "LonRange", "37.0", "181", "1", "yes", ""));

        assertThat(index.size()).isEqualTo(1);
        assertThat(index.byIcao("RKSI")).isPresent();
    }

    @Test
    void 필수_컬럼이_없으면_예외() {
        String csv =
                "ident,type,name,longitude_deg,scheduled_service\nRKSI,large_airport,X,126.4,yes";

        assertThatThrownBy(() -> AirportIndex.fromCsv(new StringReader(csv)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("latitude_deg");
    }

    @Test
    void 컬럼_순서가_달라도_헤더_이름으로_읽는다() {
        String csv =
                "scheduled_service,longitude_deg,name,latitude_deg,type,ident\n"
                        + "yes,126.451,Incheon,37.4691,large_airport,RKSI";

        Airport airport = AirportIndex.fromCsv(new StringReader(csv)).byIcao("RKSI").orElseThrow();

        assertThat(airport.name()).isEqualTo("Incheon");
        assertThat(airport.lat()).isEqualTo(37.4691);
        assertThat(airport.lon()).isEqualTo(126.451);
        assertThat(airport.elevationFt()).isNull();
        assertThat(airport.iataCode()).isNull();
    }

    @Test
    void 선택값이_비면_null이다() {
        AirportIndex index =
                index(row("RKSI", "large_airport", "Incheon", "37.4691", "126.451", "", "yes", ""));

        Airport airport = index.byIcao("RKSI").orElseThrow();

        assertThat(airport.elevationFt()).isNull();
        assertThat(airport.iataCode()).isNull();
    }

    @Test
    void CRLF와_빈_줄을_처리한다() {
        String csv = (HEADER + "\n" + INCHEON + "\n\n").replace("\n", "\r\n");

        AirportIndex index = AirportIndex.fromCsv(new StringReader(csv));

        assertThat(index.size()).isEqualTo(1);
        assertThat(index.byIcao("RKSI")).isPresent();
    }

    @Test
    void nearest는_가장_가까운_공항을_거리와_함께_돌려준다() {
        AirportIndex index = index(INCHEON, GIMPO, JEJU);

        AirportMatch match = index.nearest(37.56, 126.80, 10).orElseThrow();

        assertThat(match.airport().ident()).isEqualTo("RKSS");
        assertThat(match.distanceKm())
                .isEqualTo(GeoUtil.haversineKm(37.56, 126.80, 37.5583, 126.7906));
    }

    @Test
    void nearest는_범위_밖이면_empty다() {
        AirportIndex index = index(INCHEON, GIMPO, JEJU);

        // 서울시청에서 김포공항까지 약 16km
        assertThat(index.nearest(37.5665, 126.9780, 10)).isEmpty();
        assertThat(index.nearest(37.5665, 126.9780, 20)).isPresent();
    }

    @Test
    void nearest는_경계_거리를_포함한다() {
        AirportIndex index = index(GIMPO);
        double exact = GeoUtil.haversineKm(37.60, 126.85, 37.5583, 126.7906);

        assertThat(index.nearest(37.60, 126.85, exact)).isPresent();
        assertThat(index.nearest(37.60, 126.85, exact - 1e-6)).isEmpty();
    }

    @Test
    void nearest는_격자_경계를_넘어서도_찾는다() {
        // 공항은 위도 36 경도 126 칸, 검색 위치는 위도 37 경도 127 칸에 있다(약 0.14km 차이)
        AirportIndex index =
                index(row("RKXX", "large_airport", "Edge", "36.9995", "126.9995", "1", "yes", ""));

        AirportMatch match = index.nearest(37.0005, 127.0005, 1).orElseThrow();

        assertThat(match.airport().ident()).isEqualTo("RKXX");
    }

    @Test
    void nearest는_두_공항_중_더_가까운_쪽을_돌려준다() {
        AirportIndex index = index(INCHEON, GIMPO);

        assertThat(index.nearest(37.5, 126.5, 100).orElseThrow().airport().ident())
                .isEqualTo("RKSI");
        assertThat(index.nearest(37.5, 126.75, 100).orElseThrow().airport().ident())
                .isEqualTo("RKSS");
    }

    @Test
    void nearest는_공항이_없으면_empty다() {
        AirportIndex index = AirportIndex.fromCsv(new StringReader(HEADER));

        assertThat(index.size()).isEqualTo(0);
        assertThat(index.nearest(37.5, 127.0, 100)).isEmpty();
    }

    @Test
    void nearest는_maxKm가_0_이하면_empty다() {
        AirportIndex index = index(INCHEON);

        assertThat(index.nearest(37.4691, 126.451, 0)).isEmpty();
        assertThat(index.nearest(37.4691, 126.451, -5)).isEmpty();
    }

    @Test
    void nearest는_고위도에서_경도_범위를_넓혀_찾는다() {
        // 위도 60도에서 경도 1도는 약 55.6km다. 경도 범위를 보정하지 않으면 이 공항을 놓친다
        AirportIndex index =
                index(row("XXXX", "large_airport", "High", "60.0", "10.0", "1", "yes", ""));

        assertThat(index.nearest(60.0, 12.9, 165)).isPresent();
    }

    private static AirportIndex index(String... rows) {
        String csv = HEADER + "\n" + String.join("\n", rows);
        return AirportIndex.fromCsv(new StringReader(csv));
    }

    /** name은 CSV에 들어갈 모양 그대로(필요하면 따옴표 포함) 넘긴다. */
    private static String row(
            String ident,
            String type,
            String name,
            String lat,
            String lon,
            String elevation,
            String scheduled,
            String iata) {
        return String.join(
                ",", "1", ident, type, name, lat, lon, elevation, "AS", "KR", "KR-11", "Seoul",
                scheduled, ident, ident, iata, "", "", "", "");
    }
}
