package org.teamerum.collector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.teamerum.collector.config.CollectorProperties;
import org.teamerum.collector.kafka.ReportPublisher;
import org.teamerum.collector.source.AdsbPoller;
import org.teamerum.collector.source.PollResult;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftReport;

class PollSchedulerTest {

    private AdsbPoller poller;
    private ReportPublisher publisher;
    private CollectorMetrics metrics;
    private Clock clock;
    private PollScheduler scheduler;

    @BeforeEach
    void setUp() {
        poller = mock(AdsbPoller.class);
        publisher = mock(ReportPublisher.class);
        metrics = mock(CollectorMetrics.class);
        clock = mock(Clock.class);
        CollectorProperties props =
                new CollectorProperties(
                        "adsb_fi",
                        new Bbox(33, 124, 39, 132),
                        new CollectorProperties.Adsb(
                                "https://example.test",
                                5000,
                                1200,
                                10000,
                                60000,
                                3000,
                                5000,
                                List.of(new CollectorProperties.Circle(36.0, 125.0, 250))));
        scheduler = new PollScheduler(poller, publisher, metrics, clock, props);
    }

    @Test
    void 걸린_시간만큼_빼고_쉰다() {
        assertThat(PollScheduler.nextDelayMs(result(0), 2300, 5000, 1200)).isEqualTo(2700);
    }

    @Test
    void 주기보다_오래_걸리면_호출_간격만큼만_쉰다() {
        assertThat(PollScheduler.nextDelayMs(result(0), 6000, 5000, 1200)).isEqualTo(1200);
    }

    @Test
    void http429면_대기_시간만큼_쉰다() {
        assertThat(PollScheduler.nextDelayMs(result(10000), 100, 5000, 1200)).isEqualTo(10000);
    }

    @Test
    void http429_대기가_남은_주기보다_짧으면_주기를_지킨다() {
        assertThat(PollScheduler.nextDelayMs(result(1000), 100, 5000, 1200)).isEqualTo(4900);
    }

    @Test
    void 한_주기는_수집한_보고를_발행하고_쉴_시간을_돌려준다() {
        AircraftReport report = report("781bf7");
        PollResult result = new PollResult(List.of(report), Map.of(), 2, 0, 0);
        when(clock.millis()).thenReturn(1000L, 3500L);
        when(poller.pollOnce()).thenReturn(result);
        when(publisher.publish(List.of(report))).thenReturn(1);

        long delayMs = scheduler.runCycle();

        verify(publisher).publish(List.of(report));
        assertThat(delayMs).isEqualTo(2500);
    }

    @Test
    void 한_주기가_끝나면_결과와_발행_건수와_걸린_시간을_지표로_기록한다() {
        AircraftReport report = report("781bf7");
        PollResult result = new PollResult(List.of(report), Map.of(), 2, 0, 0);
        when(clock.millis()).thenReturn(1000L, 3500L);
        when(poller.pollOnce()).thenReturn(result);
        when(publisher.publish(List.of(report))).thenReturn(1);

        scheduler.runCycle();

        verify(metrics).record(result, 1, 2500);
    }

    @Test
    void 발행할_보고가_없으면_발행을_호출하지_않는다() {
        when(clock.millis()).thenReturn(1000L, 1100L);
        when(poller.pollOnce()).thenReturn(new PollResult(List.of(), Map.of(), 0, 2, 0));

        scheduler.runCycle();

        verify(publisher, never()).publish(anyList());
    }

    private static PollResult result(long rateLimitWaitMs) {
        return new PollResult(List.of(), Map.of(), 0, 0, rateLimitWaitMs);
    }

    private static AircraftReport report(String icao24) {
        return AircraftReport.builder()
                .icao24(icao24)
                .lat(37.18)
                .lon(125.33)
                .tsEventMs(1797164807654L)
                .tsIngestMs(1797164809000L)
                .source(AircraftReport.SOURCE_ADSB_FI)
                .build();
    }
}
