package org.teamerum.common.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class Icao24Test {
    @Test
    void normalizesToLowerCase() {
        assertThat(Icao24.of(" 71BE12 ").value()).isEqualTo("71be12");
    }

    @Test
    void rejectsWrongLength() {
        assertThatThrownBy(() -> Icao24.of("71be1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonHex() {
        assertThatThrownBy(() -> Icao24.of("71beZZ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> Icao24.of(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
