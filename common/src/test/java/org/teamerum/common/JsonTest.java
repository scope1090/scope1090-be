package org.teamerum.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class JsonTest {
    record Sample(String callsign, Integer altBaroFt, Double gsKt) {}

    @Test
    void camelCase는_snake_case로_직렬화된다() {
        String json = Json.toJson(new Sample("KAL123", 12000, 280.5));

        assertThat(json).contains("\"alt_baro_ft\":12000").contains("\"gs_kt\":280.5");
    }

    @Test
    void null_필드는_생략된다() {
        String json = Json.toJson(new Sample("KAL123", 12000, null));

        assertThat(json).doesNotContain("gs_kt");
    }

    @Test
    void 알_수_없는_필드는_무시한다() {
        Sample sample =
                Json.fromJson(
                        "{\"callsign\":\"KAL123\",\"alt_baro_ft\":12000,\"foo\":1}", Sample.class);

        assertThat(sample.callsign()).isEqualTo("KAL123");
        assertThat(sample.altBaroFt()).isEqualTo(12000);
    }

    @Test
    void 직렬화_후_역직렬화하면_같다() {
        Sample original = new Sample("KAL123", 12000, 280.5);

        assertThat(Json.fromJson(Json.toJson(original), Sample.class)).isEqualTo(original);
    }

    @Test
    void 깨진_JSON은_예외가_난다() {
        assertThatThrownBy(() -> Json.fromJson("{bad", Sample.class))
                .isInstanceOf(RuntimeException.class);
    }
}
