package org.teamerum.collector.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftReport;

class AdsbParserTest {
    private static final Bbox KOREA = new Bbox(33, 124, 39, 132);
    private static final long INGEST = 1797164809000L;
    private static final String FI = AircraftReport.SOURCE_ADSB_FI;

    private final AdsbParser parser = new AdsbParser(KOREA);

    static String fixture(String name) {
        try (InputStream in = AdsbParserTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IllegalStateException("fixture not found: " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static AircraftReport find(ParseResult result, String icao24) {
        return result.reports().stream()
                .filter(r -> r.icao24().equals(icao24))
                .findFirst()
                .orElseThrow();
    }

    private static String body(long now, String... aircraft) {
        return "{\"now\":" + now + ",\"ac\":[" + String.join(",", aircraft) + "]}";
    }

    @Test
    void 일반_항공기는_필드가_변환된다() {
        ParseResult result = parser.parse(fixture("adsb_fi_circle0.json"), FI, INGEST);

        assertThat(result.reports()).hasSize(5);
        AircraftReport r = find(result, "781bf7");
        assertThat(r.callsign()).isEqualTo("CSN315");
        assertThat(r.registration()).isEqualTo("B-324S");
        assertThat(r.lat()).isEqualTo(37.188492);
        assertThat(r.lon()).isEqualTo(125.33133);
        assertThat(r.altBaroFt()).isEqualTo(17475);
        assertThat(r.altGeomFt()).isEqualTo(17700);
        assertThat(r.gsKt()).isEqualTo(422.2);
        assertThat(r.trackDeg()).isEqualTo(84.15);
        assertThat(r.vrateFpm()).isEqualTo(-1344);
        assertThat(r.onGround()).isFalse();
        assertThat(r.squawk()).isEqualTo("3052");
        assertThat(r.sigType()).isEqualTo("adsb_icao");
        assertThat(r.tsEventMs()).isEqualTo(1797164807654L);
        assertThat(r.tsIngestMs()).isEqualTo(INGEST);
        assertThat(r.source()).isEqualTo("adsb_fi");
    }

    @Test
    void replay면_ts_ingest는_응답의_now이고_그_외에는_수신_시각이다() {
        String json = fixture("adsb_fi_circle0.json");

        assertThat(parser.parse(json, AircraftReport.SOURCE_REPLAY, INGEST).reports())
                .isNotEmpty()
                .allMatch(r -> r.tsIngestMs() == 1797164808001L);
        assertThat(parser.parse(json, FI, INGEST).reports())
                .isNotEmpty()
                .allMatch(r -> r.tsIngestMs() == INGEST);
        assertThat(parser.parse(json, AircraftReport.SOURCE_ADSB_LOL, INGEST).reports())
                .isNotEmpty()
                .allMatch(r -> r.tsIngestMs() == INGEST);
    }

    @Test
    void replay에서는_ts_event가_ts_ingest를_넘지_않는다() {
        ParseResult result =
                parser.parse(fixture("adsb_fi_circle1.json"), AircraftReport.SOURCE_REPLAY, INGEST);

        assertThat(result.reports()).isNotEmpty().allMatch(r -> r.tsEventMs() <= r.tsIngestMs());
    }

    @Test
    void ground이면_고도를_생략하고_onGround가_true이다() {
        AircraftReport r =
                find(parser.parse(fixture("adsb_fi_circle0.json"), FI, INGEST), "71c063");

        assertThat(r.altBaroFt()).isNull();
        assertThat(r.onGround()).isTrue();
        assertThat(r.callsign()).isNull();
        assertThat(r.vrateFpm()).isNull();
        assertThat(r.squawk()).isNull();
        assertThat(r.gsKt()).isEqualTo(20.5);
    }

    @Test
    void 속도가_없으면_gs가_null이고_신호_종류가_남는다() {
        AircraftReport r =
                find(parser.parse(fixture("adsb_fi_circle0.json"), FI, INGEST), "71d707");

        assertThat(r.gsKt()).isNull();
        assertThat(r.sigType()).isEqualTo("adsb_icao_nt");
        assertThat(r.onGround()).isTrue();
    }

    @Test
    void 박스_밖_항공기는_폐기하고_사유를_센다() {
        ParseResult result = parser.parse(fixture("adsb_fi_circle1.json"), FI, INGEST);

        assertThat(result.reports()).hasSize(7);
        assertThat(result.droppedCount(DropReason.OUT_OF_BBOX)).isEqualTo(1);
        assertThat(result.reports()).noneMatch(r -> r.icao24().equals("78206e"));
    }

    @Test
    void 일부_필드가_없는_항목도_변환된다() {
        AircraftReport r =
                find(parser.parse(fixture("adsb_fi_circle1.json"), FI, INGEST), "71c277");

        assertThat(r.altGeomFt()).isNull();
        assertThat(r.gsKt()).isNull();
        assertThat(r.trackDeg()).isNull();
        assertThat(r.altBaroFt()).isEqualTo(18025);
    }

    @Test
    void alt_baro가_없으면_고도와_onGround가_모두_null이다() {
        ParseResult result =
                parser.parse(fixture("adsb_lol_edge.json"), AircraftReport.SOURCE_ADSB_LOL, INGEST);
        AircraftReport r = find(result, "71bf50");

        assertThat(r.altBaroFt()).isNull();
        assertThat(r.onGround()).isNull();
        assertThat(r.altGeomFt()).isEqualTo(12225);
        assertThat(r.source()).isEqualTo("adsb_lol");
    }

    @Test
    void seen_pos가_0이면_ts_event가_now와_같고_등록번호가_없으면_null이다() {
        ParseResult result =
                parser.parse(fixture("adsb_lol_edge.json"), AircraftReport.SOURCE_ADSB_LOL, INGEST);
        AircraftReport r = find(result, "78247a");

        assertThat(r.tsEventMs()).isEqualTo(1797164820503L);
        assertThat(r.registration()).isNull();
    }

    @Test
    void seen_pos가_없으면_now를_ts_event로_쓴다() {
        String json = body(5000, "{\"hex\":\"71be12\",\"lat\":37.5,\"lon\":126.5}");

        assertThat(parser.parse(json, FI, INGEST).reports().get(0).tsEventMs()).isEqualTo(5000);
    }

    @Test
    void 위치가_없으면_폐기한다() {
        String json =
                body(
                        5000,
                        "{\"hex\":\"71be12\"}",
                        "{\"hex\":\"71be13\",\"lat\":37.5}",
                        "{\"hex\":\"71be14\",\"lat\":\"x\",\"lon\":126.5}");

        ParseResult result = parser.parse(json, FI, INGEST);

        assertThat(result.reports()).isEmpty();
        assertThat(result.droppedCount(DropReason.NO_POSITION)).isEqualTo(3);
    }

    @Test
    void 비ICAO_주소와_잘못된_주소는_구분해서_폐기하고_대문자는_소문자로_바꾼다() {
        String json =
                body(
                        5000,
                        "{\"hex\":\"~ab12cd\",\"lat\":37.5,\"lon\":126.5}",
                        "{\"hex\":\"zzzzzz\",\"lat\":37.5,\"lon\":126.5}",
                        "{\"lat\":37.5,\"lon\":126.5}",
                        "{\"hex\":\"71BE12\",\"lat\":37.5,\"lon\":126.5}");

        ParseResult result = parser.parse(json, FI, INGEST);

        assertThat(result.droppedCount(DropReason.NON_ICAO_ADDRESS)).isEqualTo(1);
        assertThat(result.droppedCount(DropReason.INVALID_ICAO24)).isEqualTo(2);
        assertThat(result.reports()).extracting(AircraftReport::icao24).containsExactly("71be12");
    }

    @Test
    void 편명은_공백을_없애고_대문자로_바꾸며_빈_값은_null이다() {
        String json =
                body(
                        5000,
                        "{\"hex\":\"000001\",\"lat\":37.5,\"lon\":126.5,\"flight\":\"  kal1  \"}",
                        "{\"hex\":\"000002\",\"lat\":37.5,\"lon\":126.5,\"flight\":\"        \"}",
                        "{\"hex\":\"000003\",\"lat\":37.5,\"lon\":126.5,\"flight\":\"ABCDEFGHIJ\"}");

        List<AircraftReport> reports = parser.parse(json, FI, INGEST).reports();

        assertThat(reports.get(0).callsign()).isEqualTo("KAL1");
        assertThat(reports.get(1).callsign()).isNull();
        assertThat(reports.get(2).callsign()).isEqualTo("ABCDEFGH");
    }

    @Test
    void alt_baro가_예상_밖_문자열이면_없는_것으로_본다() {
        String json =
                body(5000, "{\"hex\":\"000001\",\"lat\":37.5,\"lon\":126.5,\"alt_baro\":\"abc\"}");

        AircraftReport r = parser.parse(json, FI, INGEST).reports().get(0);

        assertThat(r.altBaroFt()).isNull();
        assertThat(r.onGround()).isNull();
    }

    @Test
    void now가_없거나_JSON이_깨지면_예외를_던진다() {
        assertThatThrownBy(() -> parser.parse("{\"ac\":[]}", FI, INGEST))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("not json", FI, INGEST))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ac가_비어_있으면_빈_결과이다() {
        ParseResult result = parser.parse(body(5000), FI, INGEST);

        assertThat(result.reports()).isEmpty();
        assertThat(result.dropped()).isEmpty();
    }
}
