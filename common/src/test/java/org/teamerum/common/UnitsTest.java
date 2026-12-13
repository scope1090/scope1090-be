package org.teamerum.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UnitsTest {
    @Test
    void metersToFeet() {
        assertThat(Units.metersToFeet(10000)).isEqualTo(32808);
    }

    @Test
    void mpsToKnots() {
        assertThat(Units.mpsToKnots(100))
                .isCloseTo(194.3844, org.assertj.core.data.Offset.offset(1e-6));
    }

    @Test
    void mpsToFpm() {
        assertThat(Units.mpsToFpm(-5)).isEqualTo(-984);
    }
}
