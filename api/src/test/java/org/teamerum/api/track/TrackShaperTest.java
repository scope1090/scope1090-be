package org.teamerum.api.track;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrackShaperTest {

    private static TrackPoint point(long ts, double lat, double lon) {
        return new TrackPoint(ts, lat, lon, null, null, null);
    }

    private static List<TrackPoint> line(int count) {
        List<TrackPoint> points = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            points.add(point(i * 1000L, 35 + i * 0.001, 127 + i * 0.001));
        }
        return points;
    }

    private static int total(TrackShaper.Shape shape) {
        return shape.segments().stream().mapToInt(List::size).sum();
    }

    @Test
    void 점이_상한_이하면_줄이지_않는다() {
        var shape = TrackShaper.shape(line(10), true, 10);

        assertThat(shape.simplified()).isFalse();
        assertThat(shape.originalCount()).isEqualTo(10);
        assertThat(shape.segments()).hasSize(1);
        assertThat(total(shape)).isEqualTo(10);
    }

    @Test
    void simplify가_false면_상한을_넘어도_전부_돌려준다() {
        var shape = TrackShaper.shape(line(100), false, 10);

        assertThat(shape.simplified()).isFalse();
        assertThat(total(shape)).isEqualTo(100);
    }

    @Test
    void 점이_없으면_구간도_없다() {
        var shape = TrackShaper.shape(List.of(), true, 10);

        assertThat(shape.originalCount()).isZero();
        assertThat(shape.segments()).isEmpty();
    }

    @Test
    void 직선은_양_끝점만_남는다() {
        var shape = TrackShaper.shape(line(100), true, 10);

        assertThat(shape.simplified()).isTrue();
        assertThat(shape.segments().get(0)).hasSize(2);
        assertThat(shape.segments().get(0).get(0).tsEventMs()).isZero();
        assertThat(shape.segments().get(0).get(1).tsEventMs()).isEqualTo(99_000L);
    }

    @Test
    void 꺾이는_점은_남기고_상한을_넘지_않으며_시간순이다() {
        List<TrackPoint> points = new ArrayList<>();
        for (int i = 0; i <= 50; i++) {
            points.add(point(i * 1000L, 35, 127 + i * 0.01));
        }
        for (int i = 1; i <= 50; i++) {
            points.add(point((50 + i) * 1000L, 35 + i * 0.01, 127.5));
        }

        var shape = TrackShaper.shape(points, true, 3);

        assertThat(shape.simplified()).isTrue();
        assertThat(shape.segments()).hasSize(1);
        assertThat(shape.segments().get(0))
                .extracting(TrackPoint::tsEventMs)
                .containsExactly(0L, 50_000L, 100_000L);
    }

    @Test
    void 상한_안에서_가능한_많은_점을_남긴다() {
        List<TrackPoint> points = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            points.add(point(i * 1000L, 35 + Math.sin(i / 20.0), 127 + i * 0.001));
        }

        var shape = TrackShaper.shape(points, true, 50);

        assertThat(total(shape)).isBetween(40, 50);
    }

    @Test
    void 날짜변경선을_넘으면_구간을_나눈다() {
        var shape =
                TrackShaper.shape(
                        List.of(
                                point(1, 10, 179.5),
                                point(2, 10, 179.9),
                                point(3, 10, -179.9),
                                point(4, 10, -179.5)),
                        false,
                        100);

        assertThat(shape.segments()).hasSize(2);
        assertThat(shape.segments().get(0)).hasSize(2);
        assertThat(shape.segments().get(1)).hasSize(2);
    }

    @Test
    void 구간이_여럿이어도_전체_점_수가_상한을_넘지_않고_각_구간의_끝점을_남긴다() {
        List<TrackPoint> points = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            points.add(point(i, 10 + Math.sin(i / 5.0), 170 + i * 0.04));
        }
        for (int i = 0; i < 200; i++) {
            points.add(point(1000 + i, 10 + Math.sin(i / 5.0), -170 + i * 0.04));
        }

        var shape = TrackShaper.shape(points, true, 30);

        assertThat(shape.segments()).hasSize(2);
        assertThat(total(shape)).isLessThanOrEqualTo(30);
        assertThat(shape.segments().get(1).get(0).tsEventMs()).isEqualTo(1000L);
        assertThat(shape.segments().get(1).getLast().tsEventMs()).isEqualTo(1199L);
    }

    @Test
    void 상한이_구간_수의_최소_점_수보다_작아도_구간마다_양_끝점은_남긴다() {
        List<TrackPoint> points = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            points.add(point(i, 10 + i * 0.1, 179 + i * 0.05 - (i >= 5 ? 360 : 0)));
        }

        var shape = TrackShaper.shape(points, true, 2);

        assertThat(shape.segments()).hasSize(2);
        assertThat(total(shape)).isEqualTo(4);
    }
}
