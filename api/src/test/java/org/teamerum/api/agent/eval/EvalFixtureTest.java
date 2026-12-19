package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.teamerum.api.agent.prompt.ToolResultFormatter;
import org.teamerum.api.agent.tool.ToolResult;

class EvalFixtureTest {

    @TempDir Path dir;

    private EvalFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = EvalFixture.create(dir);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> data(ToolResult<?> result) {
        var tree = (Map<String, Object>) ToolResultFormatter.tree(result);
        return (Map<String, Object>) tree.get("data");
    }

    private ToolResult<?> run(String tool, Map<String, Object> input) {
        return fixture.registry().execute("call_1", tool, input);
    }

    @Test
    void 기준_시각과_준비_상태는_고정이다() {
        assertThat(fixture.index().streamNowMs()).isEqualTo(EvalFixture.STREAM_NOW_MS);
        assertThat(fixture.index().ready()).isTrue();
        assertThat(fixture.index().count()).isEqualTo(7);
    }

    @Test
    void 영역_조회는_고정된_항공기만_돌려준다() {
        var result =
                run(
                        "get_aircraft_in_area",
                        Map.of(
                                "min_lat", 37.0, "max_lat", 38.0, "min_lon", 126.0, "max_lon",
                                127.0));

        var data = data(result);
        assertThat(((Number) data.get("count")).intValue()).isEqualTo(3);
    }

    @Test
    void 검색은_콜사인_접두어로_찾는다() {
        var data = data(run("search_aircraft", Map.of("q", "KAL")));

        assertThat(((Number) data.get("count")).intValue()).isEqualTo(1);
    }

    @Test
    void 상세_조회의_age_sec은_기준_시각에서_계산된다() {
        var data = data(run("get_aircraft_detail", Map.of("icao24", "71be05")));

        assertThat(((Number) data.get("age_sec")).intValue()).isEqualTo(180);
        assertThat(data.get("stale")).isEqualTo(true);
    }

    @Test
    void 항적_요약은_끊김_한_번과_선회_한_번을_가진다() {
        var data =
                data(
                        run(
                                "get_track_summary",
                                Map.of(
                                        "icao24",
                                        "71be01",
                                        "from_ms",
                                        EvalFixture.STREAM_NOW_MS - 1_800_000L,
                                        "to_ms",
                                        EvalFixture.STREAM_NOW_MS)));

        assertThat(((Number) data.get("point_count")).intValue()).isEqualTo(16);
        assertThat(((Number) data.get("gap_count")).intValue()).isEqualTo(1);
        assertThat(((Number) data.get("segment_count")).intValue()).isEqualTo(2);
        assertThat(((Number) data.get("turn_count")).intValue()).isEqualTo(1);
    }

    @Test
    void 항적이_없는_항공기는_no_data다() {
        var result =
                run(
                        "get_track_summary",
                        Map.of(
                                "icao24",
                                "71be02",
                                "from_ms",
                                EvalFixture.STREAM_NOW_MS - 1_800_000L,
                                "to_ms",
                                EvalFixture.STREAM_NOW_MS));

        assertThat(result.status().value()).isEqualTo("no_data");
    }

    @SuppressWarnings("unchecked")
    @Test
    void 공항_통행량은_RKSI_기준_60분_창의_고정값이다() {
        var data = data(run("get_airport_traffic", Map.of("icao", "RKSI", "window_min", 60)));

        var counts = (Map<String, Object>) data.get("counts");
        assertThat(((Number) counts.get("aircraft")).intValue()).isEqualTo(2);
        assertThat(((Number) counts.get("takeoff")).intValue()).isEqualTo(2);
        assertThat(((Number) counts.get("landing")).intValue()).isEqualTo(1);
    }

    @Test
    void 이벤트는_조건으로_좁혀서_최신순으로_돌려준다() {
        var data =
                data(
                        run(
                                "get_events",
                                Map.of(
                                        "type",
                                        "LANDING",
                                        "airport",
                                        "RKSI",
                                        "from_ms",
                                        EvalFixture.STREAM_NOW_MS - 86_400_000L,
                                        "to_ms",
                                        EvalFixture.STREAM_NOW_MS)));

        assertThat(((Number) data.get("count")).intValue()).isEqualTo(2);
        @SuppressWarnings("unchecked")
        var events = (List<Map<String, Object>>) data.get("events");
        assertThat(events.get(0).get("event_id")).isEqualTo("e3");
        assertThat(events.get(1).get("event_id")).isEqualTo("e4");
    }
}
