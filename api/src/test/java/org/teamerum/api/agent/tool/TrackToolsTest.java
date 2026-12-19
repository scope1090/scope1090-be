package org.teamerum.api.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.port.TrackReader;
import org.teamerum.api.port.TrackStoreUnavailableException;
import org.teamerum.api.track.TrackPoint;

class TrackToolsTest {

    private final FakeReader reader = new FakeReader();
    private final TrackTools tools = new TrackTools(reader);

    @Test
    void 항적_요약을_돌려준다() {
        reader.points =
                List.of(
                        new TrackPoint(0, 37.0, 126.0, 1_000, 200.0, 90.0),
                        new TrackPoint(10_000, 38.0, 126.0, 3_000, 300.0, 90.0));

        var result = tools.getTrackSummary("call_1", "71be01", 0L, 10_000L);

        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(result.callId()).isEqualTo("call_1");
        assertThat(result.data().pointCount()).isEqualTo(2);
        assertThat(result.data().maxAltitudeFt()).isEqualTo(3_000);
        assertThat(result.data().avgSpeedKt()).isEqualTo(250.0);
    }

    @Test
    void 조회_조건을_저장소에_그대로_넘긴다() {
        reader.points = List.of(new TrackPoint(0, 37.0, 126.0, null, null, null));

        tools.getTrackSummary("call_1", "71be01", 1_000L, 5_000L);

        assertThat(reader.calls).containsExactly("71be01:1000:5000");
    }

    @Test
    void 점이_없으면_no_data이다() {
        var result = tools.getTrackSummary("call_1", "71be01", 0L, 10_000L);

        assertThat(result.status()).isEqualTo(ToolStatus.NO_DATA);
        assertThat(result.data()).isNull();
    }

    @Test
    void 입력이_잘못되면_invalid_input이고_조회하지_않는다() {
        assertThat(tools.getTrackSummary("call_1", "XYZ", 0L, 10_000L).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(tools.getTrackSummary("call_2", "71be01", 0L, 90_000_000L).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(tools.getTrackSummary("call_3", "71be01", 10_000L, 0L).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(tools.getTrackSummary("call_4", "71be01", null, 10_000L).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(reader.calls).isEmpty();
    }

    @Test
    void 저장소_장애면_unavailable이다() {
        reader.failing = true;

        var result = tools.getTrackSummary("call_1", "71be01", 0L, 10_000L);

        assertThat(result.status()).isEqualTo(ToolStatus.UNAVAILABLE);
    }

    private static final class FakeReader implements TrackReader {

        final List<String> calls = new ArrayList<>();
        List<TrackPoint> points = List.of();
        boolean failing;

        @Override
        public List<TrackPoint> find(String icao24, long fromMs, long toMs) {
            if (failing) {
                throw new TrackStoreUnavailableException(new RuntimeException("down"));
            }
            calls.add(icao24 + ":" + fromMs + ":" + toMs);
            return points;
        }
    }
}
