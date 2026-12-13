package org.teamerum.common.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

class AircraftReportTest {
    private static final String SPEC_EXAMPLE =
            """
            {"schema_version":1,"icao24":"71be12","callsign":"KAL123","lat":37.4602,"lon":126.4407,
             "alt_baro_ft":12000,"gs_kt":280.5,"track_deg":91.2,"vrate_fpm":-800,"on_ground":false,
             "squawk":"1200","ts_event_ms":1765595000000,"ts_ingest_ms":1765595003000,
             "source":"adsb_fi"}
            """;

    private static AircraftReport specSample() {
        return AircraftReport.builder()
                .icao24("71be12")
                .callsign("KAL123")
                .lat(37.4602)
                .lon(126.4407)
                .altBaroFt(12000)
                .gsKt(280.5)
                .trackDeg(91.2)
                .vrateFpm(-800)
                .onGround(false)
                .squawk("1200")
                .tsEventMs(1765595000000L)
                .tsIngestMs(1765595003000L)
                .source(AircraftReport.SOURCE_ADSB_FI)
                .build();
    }

    private static AircraftReport requiredOnly() {
        return AircraftReport.builder()
                .icao24("71be12")
                .lat(37.4602)
                .lon(126.4407)
                .tsEventMs(1765595000000L)
                .tsIngestMs(1765595003000L)
                .source(AircraftReport.SOURCE_REPLAY)
                .build();
    }

    @Test
    void 직렬화하면_SPEC_예시_JSON과_같다() {
        JsonNode actual = Json.mapper().readTree(Json.toJson(specSample()));
        JsonNode expected = Json.mapper().readTree(SPEC_EXAMPLE);
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void 직렬화했다_읽으면_같은_값이다() {
        AircraftReport original = specSample();
        AircraftReport copy = Json.fromJson(Json.toJson(original), AircraftReport.class);
        assertThat(copy).isEqualTo(original);
    }

    @Test
    void 선택_필드가_null이면_JSON에_키가_없다() {
        JsonNode tree = Json.mapper().readTree(Json.toJson(requiredOnly()));
        assertThat(tree.has("alt_baro_ft")).isFalse();
        assertThat(tree.has("on_ground")).isFalse();
        assertThat(tree.has("sig_type")).isFalse();
        assertThat(tree.has("icao24")).isTrue();
    }

    @Test
    void on_ground가_false이면_키가_남는다() {
        JsonNode tree = Json.mapper().readTree(Json.toJson(specSample()));
        assertThat(tree.get("on_ground").asBoolean(true)).isFalse();
    }

    @Test
    void 알_수_없는_필드가_있어도_읽을_수_있다() {
        String json = Json.toJson(requiredOnly()).replace("{", "{\"future_field\":1,");
        AircraftReport read = Json.fromJson(json, AircraftReport.class);
        assertThat(read.icao24()).isEqualTo("71be12");
    }

    @Test
    void 필수_필드가_없으면_Builder가_예외를_던진다() {
        assertThatThrownBy(() -> AircraftReport.builder().icao24("71be12").build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("lat");
    }

    @Test
    void schema_version은_1이다() {
        assertThat(requiredOnly().schemaVersion()).isEqualTo(1);
    }
}
