package org.teamerum.api.adapter.out.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;
import org.teamerum.common.geo.Bbox;

class SearchBoxTest {

    private static final double KM_PER_DEGREE = Math.toRadians(1) * 6371.0088;

    @Test
    void 북반구는_적도에_가까운_남쪽_변의_너비에_여유를_더한다() {
        var box = SearchBox.covering(new Bbox(33, 124, 39, 132)).getFirst();

        assertThat(box.lat()).isEqualTo(36);
        assertThat(box.lon()).isEqualTo(128);
        assertThat(box.widthKm())
                .isCloseTo(
                        8 * KM_PER_DEGREE * Math.cos(Math.toRadians(33)) * 1.01 + 1, within(0.1));
        assertThat(box.heightKm()).isCloseTo(6 * KM_PER_DEGREE * 1.01 + 1, within(0.1));
    }

    @Test
    void 남반구는_적도에_가까운_북쪽_변을_기준으로_한다() {
        var box = SearchBox.covering(new Bbox(-39, 124, -33, 132)).getFirst();

        assertThat(box.widthKm())
                .isCloseTo(
                        8 * KM_PER_DEGREE * Math.cos(Math.toRadians(33)) * 1.01 + 1, within(0.1));
    }

    @Test
    void 적도를_걸치면_적도의_너비를_쓴다() {
        var box = SearchBox.covering(new Bbox(-10, 0, 20, 10)).getFirst();

        assertThat(box.widthKm()).isCloseTo(10 * KM_PER_DEGREE * 1.01 + 1, within(0.1));
    }

    @Test
    void 날짜변경선을_넘으면_둘로_나눈다() {
        var boxes = SearchBox.covering(new Bbox(10, 170, 20, -160));

        assertThat(boxes).extracting(SearchBox::lon).containsExactly(175.0, -170.0);
    }

    @Test
    void Redis_위도_한계를_넘는_부분은_잘라낸다() {
        var box = SearchBox.covering(new Bbox(80, 0, 90, 10)).getFirst();

        assertThat(box.lat()).isCloseTo((80 + 85.05112878) / 2, within(1e-9));
    }

    @Test
    void Redis_위도_한계_밖에만_있으면_조회할_영역이_없다() {
        assertThat(SearchBox.covering(new Bbox(86, 0, 90, 10))).isEmpty();
        assertThat(SearchBox.covering(new Bbox(-90, 0, -86, 10))).isEmpty();
    }

    @Test
    void 크기가_0인_bbox에도_최소_크기가_있다() {
        var box = SearchBox.covering(new Bbox(37, 127, 37, 127)).getFirst();

        assertThat(box.widthKm()).isPositive();
        assertThat(box.heightKm()).isPositive();
    }
}
