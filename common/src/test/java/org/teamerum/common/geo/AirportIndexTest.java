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
