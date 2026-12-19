package org.teamerum.processor.topology;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftReport;

class IngestTimestampExtractorTest {

    private static final long KAFKA_TS = 1234L;
    private static final long INGEST_MS = 1_700_000_001_000L;

    private static final long MAX_JUMP_MS = 86_400_000L;

    private final IngestTimestampExtractor extractor = new IngestTimestampExtractor();
    private final IngestTimestampExtractor guarded = new IngestTimestampExtractor(MAX_JUMP_MS);

    private static ConsumerRecord<Object, Object> record(Object value) {
        return new ConsumerRecord<>(
                "aircraft.raw",
                0,
                0L,
                KAFKA_TS,
                TimestampType.CREATE_TIME,
                0,
                0,
                "abc123",
                value,
                new RecordHeaders(),
                Optional.empty());
    }

    private static String reportJson() {
        return Json.toJson(
                AircraftReport.builder()
                        .icao24("abc123")
                        .lat(37.5)
                        .lon(127.0)
                        .tsEventMs(1_700_000_000_000L)
                        .tsIngestMs(INGEST_MS)
                        .source(AircraftReport.SOURCE_ADSB_FI)
                        .build());
    }

    @Test
    void 값의_ts_ingest_ms를_타임스탬프로_쓴다() {
        assertThat(extractor.extract(record(reportJson()), 99L)).isEqualTo(INGEST_MS);
    }

    @Test
    void 값이_바이트여도_읽는다() {
        byte[] bytes = reportJson().getBytes(StandardCharsets.UTF_8);

        assertThat(extractor.extract(record(bytes), 99L)).isEqualTo(INGEST_MS);
    }

    @Test
    void 파티션_시각은_쓰지_않는다() {
        assertThat(extractor.extract(record(reportJson()), 1L))
                .isEqualTo(extractor.extract(record(reportJson()), 9_999_999_999_999L));
    }

    @Test
    void 읽을_수_없는_값이면_kafka_레코드_시각을_쓴다() {
        assertThat(extractor.extract(record("not json"), 99L)).isEqualTo(KAFKA_TS);
        assertThat(extractor.extract(record(""), 99L)).isEqualTo(KAFKA_TS);
    }

    @Test
    void 값이_없거나_문자열도_바이트도_아니면_kafka_레코드_시각을_쓴다() {
        assertThat(extractor.extract(record(null), 99L)).isEqualTo(KAFKA_TS);
        assertThat(extractor.extract(record(42), 99L)).isEqualTo(KAFKA_TS);
    }

    @Test
    void ts_ingest_ms가_없으면_kafka_레코드_시각을_쓴다() {
        assertThat(extractor.extract(record("{\"icao24\":\"abc123\"}"), 99L)).isEqualTo(KAFKA_TS);
    }

    @Test
    void ts_ingest_ms가_양의_정수가_아니면_kafka_레코드_시각을_쓴다() {
        assertThat(extractor.extract(record("{\"ts_ingest_ms\":0}"), 99L)).isEqualTo(KAFKA_TS);
        assertThat(extractor.extract(record("{\"ts_ingest_ms\":-5}"), 99L)).isEqualTo(KAFKA_TS);
        assertThat(extractor.extract(record("{\"ts_ingest_ms\":\"abc\"}"), 99L))
                .isEqualTo(KAFKA_TS);
        assertThat(extractor.extract(record("{\"ts_ingest_ms\":12.5}"), 99L)).isEqualTo(KAFKA_TS);
        assertThat(extractor.extract(record("{\"ts_ingest_ms\":null}"), 99L)).isEqualTo(KAFKA_TS);
    }

    @Test
    void 가드가_있어도_파티션_시각이_아직_없으면_값을_그대로_쓴다() {
        assertThat(guarded.extract(record(reportJson()), -1L)).isEqualTo(INGEST_MS);
    }

    @Test
    void 파티션_시각보다_기준_이내로_앞선_값은_그대로_쓴다() {
        assertThat(guarded.extract(record(reportJson()), INGEST_MS - 1_000L)).isEqualTo(INGEST_MS);
    }

    @Test
    void 파티션_시각보다_정확히_기준만큼_앞선_값은_그대로_쓴다() {
        assertThat(guarded.extract(record(reportJson()), INGEST_MS - MAX_JUMP_MS))
                .isEqualTo(INGEST_MS);
    }

    @Test
    void 파티션_시각보다_기준을_넘게_앞선_값은_파티션_시각을_쓴다() {
        long partitionTime = INGEST_MS - MAX_JUMP_MS - 1L;

        assertThat(guarded.extract(record(reportJson()), partitionTime)).isEqualTo(partitionTime);
    }

    @Test
    void 파티션_시각보다_과거인_값은_그대로_쓴다() {
        assertThat(guarded.extract(record(reportJson()), INGEST_MS + 5_000L)).isEqualTo(INGEST_MS);
    }

    @Test
    void 가드가_있어도_읽을_수_없는_값이면_kafka_레코드_시각을_쓴다() {
        assertThat(guarded.extract(record("not json"), INGEST_MS)).isEqualTo(KAFKA_TS);
    }

    @Test
    void 기본_생성자는_가드가_없다() {
        assertThat(extractor.extract(record(reportJson()), 1L)).isEqualTo(INGEST_MS);
    }

    @Test
    void 기준이_0_이하이면_생성할_수_없다() {
        assertThatThrownBy(() -> new IngestTimestampExtractor(0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IngestTimestampExtractor(-1L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 파티션_시각으로_대체하면_콜백을_한_번_부른다() {
        AtomicInteger clamped = new AtomicInteger();
        IngestTimestampExtractor counting =
                new IngestTimestampExtractor(MAX_JUMP_MS, clamped::incrementAndGet);

        long result = counting.extract(record(reportJson()), INGEST_MS - MAX_JUMP_MS - 1L);

        assertThat(result).isEqualTo(INGEST_MS - MAX_JUMP_MS - 1L);
        assertThat(clamped.get()).isEqualTo(1);
    }

    @Test
    void 대체하지_않으면_콜백을_부르지_않는다() {
        AtomicInteger clamped = new AtomicInteger();
        IngestTimestampExtractor counting =
                new IngestTimestampExtractor(MAX_JUMP_MS, clamped::incrementAndGet);

        counting.extract(record(reportJson()), -1L);
        counting.extract(record(reportJson()), INGEST_MS - MAX_JUMP_MS);
        counting.extract(record(reportJson()), INGEST_MS + 5_000L);
        counting.extract(record("not json"), INGEST_MS);

        assertThat(clamped.get()).isZero();
    }
}
