package org.teamerum.common.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.teamerum.common.Json;

class DlqEnvelopeTest {
    private static DlqEnvelope sample(String original) {
        return DlqEnvelope.of(
                DlqReason.LAT_LON_RANGE,
                "lat=123.4",
                "aircraft.raw",
                3,
                1048L,
                original,
                1765595000000L);
    }

    @Test
    void 정적_팩토리는_schema_version을_1로_고정한다() {
        assertThat(sample("x").schemaVersion()).isEqualTo(1);
    }

    @Test
    void original_value는_4096자까지만_보관한다() {
        assertThat(sample("a".repeat(4096)).originalValue()).hasSize(4096);
        assertThat(sample("a".repeat(4097)).originalValue()).hasSize(4096);
    }

    @Test
    void 서로게이트_쌍_중간에서_자르지_않는다() {
        String value = "a".repeat(4095) + "😀"; // 이모티콘 char 2개
        String result = sample(value).originalValue();

        assertThat(result).hasSize(4095);
    }

    @Test
    void SPEC_예시_JSON을_읽을_수_있다() {
        String json =
                "{\"schema_version\":1,\"reason\":\"LAT_LON_RANGE\",\"detail\":\"lat=123.4\","
                        + "\"source_topic\":\"aircraft.raw\",\"source_partition\":3,\"source_offset\":1048,"
                        + "\"original_value\":\"raw\",\"failed_at_stream_ms\":1765595000000}";

        DlqEnvelope envelope = Json.fromJson(json, DlqEnvelope.class);

        assertThat(envelope.reason()).isEqualTo(DlqReason.LAT_LON_RANGE);
        assertThat(envelope.sourceTopic()).isEqualTo("aircraft.raw");
        assertThat(envelope.sourceOffset()).isEqualTo(1048L);
        assertThat(envelope.failedAtStreamMs()).isEqualTo(1765595000000L);
    }

    @Test
    void 직렬화_키_이름이_SPEC과_같고_null은_생략된다() {
        String json =
                Json.toJson(
                        DlqEnvelope.of(
                                DlqReason.PARSE_ERROR, null, "aircraft.raw", 0, 1L, null, 1L));

        assertThat(json)
                .contains("\"schema_version\":1")
                .contains("\"source_topic\"")
                .contains("\"failed_at_stream_ms\"")
                .doesNotContain("detail")
                .doesNotContain("original_value");
    }

    @Test
    void reason이_null이면_예외가_난다() {
        assertThatThrownBy(() -> DlqEnvelope.of(null, "d", "aircraft.raw", 0, 1L, "x", 1L))
                .isInstanceOf(NullPointerException.class);
    }
}
