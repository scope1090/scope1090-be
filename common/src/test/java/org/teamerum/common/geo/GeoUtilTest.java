package org.teamerum.common.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

class GeoUtilTest {
    @Test
    void zeroDistance() {
        assertThat(GeoUtil.haversineKm(37.5, 127.0, 37.5, 127.0)).isZero();
    }

    @Test
    void oneDegreeOfLongitudeAtEquator() {
        assertThat(GeoUtil.haversineKm(0, 0, 0, 1)).isCloseTo(111.195, Offset.offset(0.01));
    }

    @Test
    void incheonToGimpo() {
        assertThat(GeoUtil.haversineKm(37.4602, 126.4407, 37.5583, 126.7906))
                .isCloseTo(32.73, Offset.offset(0.1));
    }

    @Test
    void bboxContains() {
        Bbox korea = new Bbox(33, 124, 39, 132);
        assertThat(korea.contains(37.5, 127.0)).isTrue();
        assertThat(korea.contains(40.0, 127.0)).isFalse();
    }

    @Test
    void bboxDateLine() {
        Bbox pacific = new Bbox(-10, 170, 10, -170);
        assertThat(pacific.crossesDateLine()).isTrue();
        assertThat(pacific.contains(0, 175)).isTrue();
        assertThat(pacific.contains(0, -175)).isTrue();
        assertThat(pacific.contains(0, 0)).isFalse();
    }

    @Test
    void bboxRejectsInvalidLatitude() {
        assertThatThrownBy(() -> new Bbox(-100, 0, 10, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
