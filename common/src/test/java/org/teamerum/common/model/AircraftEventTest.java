package org.teamerum.common.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

class AircraftEventTest {
    private static final long TS = 1765595000000L;

    private static AircraftEvent takeoff() {
        return AircraftEvent.of(
                EventType.TAKEOFF,
                "71be12",
                "KAL123",
                TS,
                37.4602,
                126.4407,
                "RKSI",
                Map.of("airport_match_km", 3.2));
    }

    @Test
    void eventId는_type_icao24_tsEventMs로_정해진다() {
        assertThat(AircraftEvent.eventId(EventType.TAKEOFF, "71be12", TS))
                .isEqualTo("TAKEOFF:71be12:1765595000000");
        assertThat(takeoff().eventId()).isEqualTo("TAKEOFF:71be12:1765595000000");
    }

    @Test
    void 같은_입력이면_eventId가_같고_type이나_시각이_다르면_달라진다() {
        String base = AircraftEvent.eventId(EventType.LANDING, "71be12", TS);
        assertThat(AircraftEvent.eventId(EventType.LANDING, "71be12", TS)).isEqualTo(base);
        assertThat(AircraftEvent.eventId(EventType.TAKEOFF, "71be12", TS)).isNotEqualTo(base);
        assertThat(AircraftEvent.eventId(EventType.LANDING, "71be12", TS + 1)).isNotEqualTo(base);
        assertThat(AircraftEvent.eventId(EventType.LANDING, "71be13", TS)).isNotEqualTo(base);
    }

    @Test
    void of는_schemaVersion_1을_채운다() {
        assertThat(takeoff().schemaVersion()).isEqualTo(1);
        assertThat(AircraftEvent.SCHEMA_VERSION).isEqualTo(1);
    }

    @Test
    void JSON은_SPEC_6_3의_필드_이름과_값을_따른다() {
        String expected =
                """
                {"schema_version":1,"event_id":"TAKEOFF:71be12:1765595000000",\
                "type":"TAKEOFF","icao24":"71be12","callsign":"KAL123",\
                "ts_event_ms":1765595000000,"lat":37.4602,"lon":126.4407,\
                "airport_icao":"RKSI","details":{"airport_match_km":3.2}}\
                """;
        assertThat(Json.mapper().readTree(Json.toJson(takeoff())))
                .isEqualTo(Json.mapper().readTree(expected));
    }

    @Test
    void callsign_airportIcao_details가_null이면_JSON에_키가_없다() {
        AircraftEvent event =
                AircraftEvent.of(
                        EventType.SIGNAL_LOST, "71be12", null, TS, 36.0, 127.0, null, null);
        JsonNode tree = Json.mapper().readTree(Json.toJson(event));
        assertThat(tree.has("callsign")).isFalse();
        assertThat(tree.has("airport_icao")).isFalse();
        assertThat(tree.has("details")).isFalse();
        assertThat(tree.get("type").textValue()).isEqualTo("SIGNAL_LOST");
    }

    @Test
    void 유형별_details를_담아_직렬화했다_읽으면_같은_값이다() {
        AircraftEvent squawk =
                AircraftEvent.of(
                        EventType.EMERGENCY_SQUAWK,
                        "71be12",
                        "KAL123",
                        TS,
                        36.5,
                        127.5,
                        null,
                        Map.of("squawk", "7700"));
        AircraftEvent rapid =
                AircraftEvent.of(
                        EventType.RAPID_DESCENT,
                        "71be12",
                        "KAL123",
                        TS,
                        36.5,
                        127.5,
                        null,
                        Map.of("vrate_fpm", -6400));
        AircraftEvent lost =
                AircraftEvent.of(
                        EventType.SIGNAL_LOST,
                        "71be12",
                        null,
                        TS,
                        36.5,
                        127.5,
                        null,
                        Map.of("last_seen_ms", 1765594700000L));
        for (AircraftEvent original : new AircraftEvent[] {takeoff(), squawk, rapid, lost}) {
            AircraftEvent copy = Json.fromJson(Json.toJson(original), AircraftEvent.class);
            assertThat(copy).isEqualTo(original);
        }
    }

    @Test
    void 알_수_없는_필드는_무시하고_읽는다() {
        String json =
                """
                {"schema_version":1,"event_id":"LANDING:71be12:1765595000000",\
                "type":"LANDING","icao24":"71be12","ts_event_ms":1765595000000,\
                "lat":37.5,"lon":126.9,"future_field":"x"}\
                """;
        AircraftEvent event = Json.fromJson(json, AircraftEvent.class);
        assertThat(event.type()).isEqualTo(EventType.LANDING);
        assertThat(event.callsign()).isNull();
        assertThat(event.details()).isNull();
    }

    @Test
    void details는_복사되어_원본을_바꿔도_영향이_없다() {
        Map<String, Object> source = new HashMap<>();
        source.put("distance_km", 12.4);
        AircraftEvent event =
                AircraftEvent.of(
                        EventType.AIRPORT_ENTER,
                        "71be12",
                        "KAL123",
                        TS,
                        37.4,
                        126.4,
                        "RKSI",
                        source);
        source.put("extra", 1);
        assertThat(event.details()).containsOnlyKeys("distance_km");
        assertThatThrownBy(() -> event.details().put("x", 1))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void type과_icao24가_null이면_거부한다() {
        assertThatThrownBy(() -> AircraftEvent.of(null, "71be12", null, TS, 0.0, 0.0, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        AircraftEvent.of(EventType.LANDING, null, null, TS, 0.0, 0.0, null, null))
                .isInstanceOf(NullPointerException.class);
    }
}
