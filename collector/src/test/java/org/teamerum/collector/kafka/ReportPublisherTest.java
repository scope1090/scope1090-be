package org.teamerum.collector.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.Topics;

class ReportPublisherTest {

    private KafkaTemplate<String, String> kafka;
    private ReportPublisher publisher;
    private static final long NOW_MS = 1797164810000L;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafka = mock(KafkaTemplate.class);
        Clock clock = Clock.fixed(Instant.ofEpochMilli(NOW_MS), ZoneOffset.UTC);
        publisher = new ReportPublisher(kafka, clock);
    }

    @SuppressWarnings("unchecked")
    private List<ProducerRecord<String, String>> sentRecords(int times) {
        ArgumentCaptor<ProducerRecord<String, String>> sent =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, times(times)).send(sent.capture());
        return sent.getAllValues();
    }

    private static String headerValue(ProducerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        assertThat(header).as("헤더 %s", name).isNotNull();
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 보고마다_raw_토픽에_icao24를_키로_계약_JSON을_값으로_보낸다() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        AircraftReport report = report("781bf7");

        int requested = publisher.publish(List.of(report));

        ArgumentCaptor<ProducerRecord<String, String>> sent =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(sent.capture());
        ProducerRecord<String, String> record = sent.getValue();
        assertThat(record.topic()).isEqualTo(Topics.RAW);
        assertThat(record.key()).isEqualTo("781bf7");
        assertThat(Json.fromJson(record.value(), AircraftReport.class)).isEqualTo(report);
        assertThat(requested).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 빈_목록이면_보내지_않는다() {
        int requested = publisher.publish(List.of());

        verify(kafka, never()).send(any(ProducerRecord.class));
        assertThat(requested).isEqualTo(0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 전송_요청이_예외로_실패해도_나머지는_계속_보낸다() {
        when(kafka.send(
                        argThat((ProducerRecord<String, String> r) ->
                                r != null && "aaaaaa".equals(r.key()))))
                .thenThrow(new IllegalStateException("buffer full"));
        when(kafka.send(
                        argThat((ProducerRecord<String, String> r) ->
                                r != null && "bbbbbb".equals(r.key()))))
                .thenReturn(CompletableFuture.completedFuture(null));

        int requested = publisher.publish(List.of(report("aaaaaa"), report("bbbbbb")));

        verify(kafka, times(2)).send(any(ProducerRecord.class));
        assertThat(requested).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 브로커_응답이_실패여도_예외를_던지지_않는다() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("timeout")));

        int requested = publisher.publish(List.of(report("781bf7")));

        assertThat(requested).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 모든_레코드에_emit_wall_ms_헤더를_발행_시점의_벽시계로_붙인다() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.publish(List.of(report("aaaaaa"), report("bbbbbb")));

        for (ProducerRecord<String, String> record : sentRecords(2)) {
            assertThat(headerValue(record, "emit_wall_ms")).isEqualTo(String.valueOf(NOW_MS));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void 모든_레코드에_schema_version_헤더를_붙인다() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.publish(List.of(report("aaaaaa"), report("bbbbbb")));

        for (ProducerRecord<String, String> record : sentRecords(2)) {
            assertThat(headerValue(record, "schema_version"))
                    .isEqualTo(String.valueOf(AircraftReport.SCHEMA_VERSION));
        }
    }

    private static AircraftReport report(String icao24) {
        return AircraftReport.builder()
                .icao24(icao24)
                .lat(37.18)
                .lon(125.33)
                .altBaroFt(17475)
                .tsEventMs(1797164807654L)
                .tsIngestMs(1797164809000L)
                .source(AircraftReport.SOURCE_ADSB_FI)
                .build();
    }
}
