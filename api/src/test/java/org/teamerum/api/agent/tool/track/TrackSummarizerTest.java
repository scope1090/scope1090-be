package org.teamerum.api.agent.tool.track;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.track.TrackPoint;

class TrackSummarizerTest {

    @Test
    void 점이_없으면_요약이_없다() {
        assertThat(TrackSummarizer.summarize(List.of())).isEmpty();
    }

    @Test
    void 점이_하나면_거리와_시간이_0이고_구간은_1개이다() {
        var summary =
                TrackSummarizer.summarize(List.of(point(5_000, 37.0, 126.0, 1_000, 200.0, 90.0)))
                        .orElseThrow();

        assertThat(summary.pointCount()).isEqualTo(1);
        assertThat(summary.firstTsMs()).isEqualTo(5_000L);
        assertThat(summary.lastTsMs()).isEqualTo(5_000L);
        assertThat(summary.durationSec()).isZero();
        assertThat(summary.distanceNm()).isZero();
        assertThat(summary.segmentCount()).isEqualTo(1);
        assertThat(summary.gapCount()).isZero();
        assertThat(summary.turnCount()).isZero();
    }

    @Test
    void 거리는_이웃_점_사이를_합해_해리로_낸다() {
        var summary =
                TrackSummarizer.summarize(
                                List.of(
                                        point(0, 37.0, 126.0, null, null, null),
                                        point(10_000, 38.0, 126.0, null, null, null),
                                        point(20_000, 39.0, 126.0, null, null, null)))
                        .orElseThrow();

        assertThat(summary.distanceNm()).isCloseTo(120.1, within(0.2));
        assertThat(summary.durationSec()).isEqualTo(20L);
    }

    @Test
    void 입력_순서와_상관없이_시간순으로_계산한다() {
        var summary =
                TrackSummarizer.summarize(
                                List.of(
                                        point(20_000, 39.0, 126.0, null, null, null),
                                        point(0, 37.0, 126.0, null, null, null),
                                        point(10_000, 38.0, 126.0, null, null, null)))
                        .orElseThrow();

        assertThat(summary.firstTsMs()).isEqualTo(0L);
        assertThat(summary.lastTsMs()).isEqualTo(20_000L);
        assertThat(summary.distanceNm()).isCloseTo(120.1, within(0.2));
    }

    @Test
    void 고도와_속도는_값이_있는_점만으로_최대와_평균을_낸다() {
        var summary =
                TrackSummarizer.summarize(
                                List.of(
                                        point(0, 37.0, 126.0, 1_000, 100.0, null),
                                        point(10_000, 37.0, 126.0, null, null, null),
                                        point(20_000, 37.0, 126.0, 2_000, 201.0, null)))
                        .orElseThrow();

        assertThat(summary.maxAltitudeFt()).isEqualTo(2_000);
        assertThat(summary.avgAltitudeFt()).isEqualTo(1_500.0);
        assertThat(summary.maxSpeedKt()).isEqualTo(201.0);
        assertThat(summary.avgSpeedKt()).isEqualTo(150.5);
    }

    @Test
    void 고도와_속도가_모두_없으면_null이다() {
        var summary =
                TrackSummarizer.summarize(List.of(point(0, 37.0, 126.0, null, null, null)))
                        .orElseThrow();

        assertThat(summary.maxAltitudeFt()).isNull();
        assertThat(summary.avgAltitudeFt()).isNull();
        assertThat(summary.maxSpeedKt()).isNull();
        assertThat(summary.avgSpeedKt()).isNull();
    }

    @Test
    void 이웃_점_간격이_60초를_넘으면_공백이고_구간이_나뉜다() {
        var summary =
                TrackSummarizer.summarize(
                                List.of(
                                        point(0, 37.0, 126.0, null, null, null),
                                        point(10_000, 37.0, 126.0, null, null, null),
                                        point(20_000, 37.0, 126.0, null, null, null),
                                        point(200_000, 37.0, 126.0, null, null, null),
                                        point(210_000, 37.0, 126.0, null, null, null)))
                        .orElseThrow();

        assertThat(summary.gapCount()).isEqualTo(1);
        assertThat(summary.segmentCount()).isEqualTo(2);
        assertThat(summary.gaps()).containsExactly(new TrackGap(20_000L, 200_000L, 180L));
    }

    @Test
    void 간격이_정확히_60초면_공백이_아니다() {
        var summary =
                TrackSummarizer.summarize(
                                List.of(
                                        point(0, 37.0, 126.0, null, null, null),
                                        point(60_000, 37.0, 126.0, null, null, null)))
                        .orElseThrow();

        assertThat(summary.gapCount()).isZero();
        assertThat(summary.segmentCount()).isEqualTo(1);
    }

    @Test
    void 공백_목록은_50건까지만_담고_건수는_실제_값이다() {
        List<TrackPoint> points = new ArrayList<>();
        for (int i = 0; i < 61; i++) {
            points.add(point(i * 200_000L, 37.0, 126.0, null, null, null));
        }

        var summary = TrackSummarizer.summarize(points).orElseThrow();

        assertThat(summary.gapCount()).isEqualTo(60);
        assertThat(summary.gaps()).hasSize(50);
        assertThat(summary.segmentCount()).isEqualTo(61);
    }

    @Test
    void 직진이면_선회가_없다() {
        assertThat(turns(90, 90, 90, 90)).isZero();
    }

    @Test
    void 같은_방향으로_누적_90도_이상_바뀌면_선회_1회이다() {
        assertThat(turns(0, 45, 90, 135)).isEqualTo(1);
    }

    @Test
    void 누적이_90도_미만이면_선회가_아니다() {
        assertThat(turns(0, 30, 60, 85)).isZero();
    }

    @Test
    void 방향이_바뀌면_선회를_따로_센다() {
        assertThat(turns(0, 50, 100, 50, 0)).isEqualTo(2);
    }

    @Test
    void 방위_변화가_3도_미만이면_무시한다() {
        assertThat(turns(0, 2, 1, 3, 2)).isZero();
        assertThat(turns(0, 50, 51, 100)).isEqualTo(1);
    }

    @Test
    void 북쪽을_지나는_방위_변화도_작은_각으로_계산한다() {
        assertThat(turns(350, 10, 30, 50, 70, 90)).isEqualTo(1);
    }

    @Test
    void 방위가_없는_점에서는_선회_계산이_끊긴다() {
        List<TrackPoint> points =
                List.of(
                        point(0, 37.0, 126.0, null, null, 0.0),
                        point(10_000, 37.0, 126.0, null, null, 60.0),
                        point(20_000, 37.0, 126.0, null, null, null),
                        point(30_000, 37.0, 126.0, null, null, 120.0),
                        point(40_000, 37.0, 126.0, null, null, 180.0));

        assertThat(TrackSummarizer.summarize(points).orElseThrow().turnCount()).isZero();
    }

    private static int turns(double... headings) {
        List<TrackPoint> points = new ArrayList<>();
        for (int i = 0; i < headings.length; i++) {
            points.add(point(i * 10_000L, 37.0, 126.0, null, null, headings[i]));
        }
        return TrackSummarizer.summarize(points).orElseThrow().turnCount();
    }

    private static TrackPoint point(
            long tsEventMs,
            double lat,
            double lon,
            Integer altBaroFt,
            Double gsKt,
            Double trackDeg) {
        return new TrackPoint(tsEventMs, lat, lon, altBaroFt, gsKt, trackDeg);
    }
}
