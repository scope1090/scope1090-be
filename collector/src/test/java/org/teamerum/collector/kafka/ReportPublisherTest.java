package org.teamerum.collector.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CompletableFuture;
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

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafka = mock(KafkaTemplate.class);
        publisher = new ReportPublisher(kafka);
    }

    @Test
    void 보고마다_raw_토픽에_icao24를_키로_계약_JSON을_값으로_보낸다() {
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        AircraftReport report = report("781bf7");

        int requested = publisher.publish(List.of(report));

        ArgumentCaptor<String> value = ArgumentCaptor.forClass(String.class);
        verify(kafka).send(eq(Topics.RAW), eq("781bf7"), value.capture());
        assertThat(Json.fromJson(value.getValue(), AircraftReport.class)).isEqualTo(report);
        assertThat(requested).isEqualTo(1);
    }

    @Test
    void 빈_목록이면_보내지_않는다() {
        int requested = publisher.publish(List.of());

        verify(kafka, never()).send(anyString(), anyString(), anyString());
        assertThat(requested).isEqualTo(0);
    }

    @Test
    void 전송_요청이_예외로_실패해도_나머지는_계속_보낸다() {
        when(kafka.send(anyString(), eq("aaaaaa"), anyString()))
                .thenThrow(new IllegalStateException("buffer full"));
        when(kafka.send(anyString(), eq("bbbbbb"), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        int requested = publisher.publish(List.of(report("aaaaaa"), report("bbbbbb")));

        verify(kafka, times(2)).send(anyString(), anyString(), anyString());
        assertThat(requested).isEqualTo(1);
    }

    @Test
    void 브로커_응답이_실패여도_예외를_던지지_않는다() {
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("timeout")));

        int requested = publisher.publish(List.of(report("781bf7")));

        assertThat(requested).isEqualTo(1);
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
