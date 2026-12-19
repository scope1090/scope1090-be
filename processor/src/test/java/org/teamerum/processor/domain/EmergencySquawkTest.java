package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EmergencySquawkTest {

    @ParameterizedTest
    @ValueSource(strings = {"7500", "7600", "7700"})
    void 일반_코드에서_비상_코드로_바뀌면_그_코드가_나온다(String code) {
        assertThat(EmergencySquawk.detect("1200", code)).contains(code);
    }

    @Test
    void 직전_값이_없어도_비상_코드면_나온다() {
        assertThat(EmergencySquawk.detect(null, "7700")).contains("7700");
        assertThat(EmergencySquawk.detect("", "7700")).contains("7700");
    }

    @Test
    void 일반_코드는_나오지_않는다() {
        assertThat(EmergencySquawk.detect("1200", "2000")).isEqualTo(Optional.empty());
        assertThat(EmergencySquawk.detect(null, "1200")).isEqualTo(Optional.empty());
    }

    @Test
    void 같은_비상_코드가_이어지면_다시_나오지_않는다() {
        assertThat(EmergencySquawk.detect("7700", "7700")).isEqualTo(Optional.empty());
    }

    @Test
    void 다른_비상_코드로_바뀌면_새_코드가_나온다() {
        assertThat(EmergencySquawk.detect("7600", "7700")).contains("7700");
    }

    @Test
    void 비상_코드에서_일반_코드로_돌아오면_나오지_않는다() {
        assertThat(EmergencySquawk.detect("7700", "1200")).isEqualTo(Optional.empty());
    }

    @Test
    void 현재_값이_없으면_나오지_않는다() {
        assertThat(EmergencySquawk.detect("1200", null)).isEqualTo(Optional.empty());
        assertThat(EmergencySquawk.detect("7700", "")).isEqualTo(Optional.empty());
        assertThat(EmergencySquawk.detect("7700", "  ")).isEqualTo(Optional.empty());
    }

    @Test
    void 보관할_값은_현재_값이_있으면_현재_값이고_없으면_직전_값이다() {
        assertThat(EmergencySquawk.carry("1200", "7700")).isEqualTo("7700");
        assertThat(EmergencySquawk.carry("7700", null)).isEqualTo("7700");
        assertThat(EmergencySquawk.carry("7700", "")).isEqualTo("7700");
        assertThat(EmergencySquawk.carry("7700", " ")).isEqualTo("7700");
        assertThat(EmergencySquawk.carry(null, null)).isNull();
    }
}
