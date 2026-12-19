package org.teamerum.api.agent.tool;

import org.teamerum.api.agent.tool.track.TrackSummary;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.llm.ToolDefinition;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.TrackReader;
import org.teamerum.api.track.TrackPoint;

class ToolRegistryTest {

    private final FakeTrackReader trackReader = new FakeTrackReader();
    private final ToolRegistry registry =
            new ToolRegistry(
                    new AircraftTools(new LiveIndex(Clock.systemUTC()), null),
                    new EventTools(new LiveIndex(Clock.systemUTC()), null),
                    new AirportTools(new LiveIndex(Clock.systemUTC()), null, null, 15),
                    new TrackTools(trackReader));

    @Test
    void 도구_정의는_여섯_개이고_이름_순서가_고정이다() {
        assertThat(registry.definitions())
                .extracting(ToolDefinition::name)
                .containsExactly(
                        "get_aircraft_in_area",
                        "search_aircraft",
                        "get_aircraft_detail",
                        "get_track_summary",
                        "get_airport_traffic",
                        "get_events");
    }

    @Test
    void 모든_정의에_설명과_객체_스키마가_있다() {
        for (ToolDefinition definition : registry.definitions()) {
            assertThat(definition.description()).as(definition.name()).isNotBlank();
            assertThat(definition.inputSchema())
                    .as(definition.name())
                    .containsEntry("type", "object");
            assertThat(definition.inputSchema()).as(definition.name()).containsKey("properties");
        }
    }

    @Test
    void 필수_입력이_정의에_표시된다() {
        assertThat(required("get_aircraft_in_area"))
                .containsExactly("min_lat", "max_lat", "min_lon", "max_lon");
        assertThat(required("search_aircraft")).containsExactly("q");
        assertThat(required("get_aircraft_detail")).containsExactly("icao24");
        assertThat(required("get_track_summary")).containsExactly("icao24", "from_ms", "to_ms");
        assertThat(required("get_airport_traffic")).containsExactly("icao", "window_min");
        assertThat(required("get_events")).containsExactly("from_ms", "to_ms");
    }

    @Test
    void 도구_이름에_맞는_도구로_연결된다() {
        assertThat(registry.execute("call_1", "get_aircraft_in_area", Map.of()).message())
                .contains("min_lat");
        assertThat(registry.execute("call_2", "search_aircraft", Map.of()).message())
                .contains("q must be");
        assertThat(registry.execute("call_3", "get_aircraft_detail", Map.of()).message())
                .contains("icao24");
        assertThat(registry.execute("call_4", "get_track_summary", Map.of()).message())
                .contains("icao24");
        assertThat(registry.execute("call_5", "get_airport_traffic", Map.of()).message())
                .contains("airport");
        assertThat(registry.execute("call_6", "get_events", Map.of()).message())
                .contains("from_ms");
    }

    @Test
    void 입력이_null이어도_빈_입력으로_본다() {
        var result = registry.execute("call_1", "search_aircraft", null);

        assertThat(result.status()).isEqualTo(ToolStatus.INVALID_INPUT);
    }

    @Test
    void 모르는_도구면_invalid_input이다() {
        var result = registry.execute("call_1", "delete_everything", Map.of());

        assertThat(result.status()).isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(result.callId()).isEqualTo("call_1");
        assertThat(result.message()).contains("unknown tool: delete_everything");
    }

    @Test
    void 입력_타입이_틀리면_invalid_input이다() {
        var wrongType =
                registry.execute(
                        "call_1",
                        "get_aircraft_in_area",
                        Map.of("min_lat", "abc", "max_lat", 38, "min_lon", 126, "max_lon", 127));
        var notInteger =
                registry.execute("call_2", "get_events", Map.of("from_ms", 1.5, "to_ms", 5_000));

        assertThat(wrongType.status()).isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(wrongType.message()).contains("min_lat");
        assertThat(notInteger.status()).isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(notInteger.message()).contains("from_ms");
    }

    @Test
    void 정상_입력이면_도구_결과를_돌려준다() {
        trackReader.points =
                List.of(
                        new TrackPoint(0, 37.0, 126.0, 1_000, 200.0, 90.0),
                        new TrackPoint(10_000, 38.0, 126.0, 3_000, 300.0, 90.0));

        var result =
                registry.execute(
                        "call_1",
                        "get_track_summary",
                        Map.of("icao24", "71be01", "from_ms", 0, "to_ms", 10_000L));

        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(result.callId()).isEqualTo("call_1");
        assertThat(((TrackSummary) result.data()).pointCount()).isEqualTo(2);
    }

    @SuppressWarnings("unchecked")
    private List<String> required(String tool) {
        return (List<String>)
                registry.definitions().stream()
                        .filter(definition -> definition.name().equals(tool))
                        .findFirst()
                        .orElseThrow()
                        .inputSchema()
                        .get("required");
    }

    private static final class FakeTrackReader implements TrackReader {

        List<TrackPoint> points = List.of();

        @Override
        public List<TrackPoint> find(String icao24, long fromMs, long toMs) {
            return points;
        }
    }
}
