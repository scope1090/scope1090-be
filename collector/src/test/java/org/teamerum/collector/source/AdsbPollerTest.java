package org.teamerum.collector.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.teamerum.collector.config.CollectorProperties;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftReport;

class AdsbPollerTest {

    private static final long INGEST = 1797164809000L;
    private static final CollectorProperties.Circle C0 =
            new CollectorProperties.Circle(36.0, 125.0, 250);
    private static final CollectorProperties.Circle C1 =
            new CollectorProperties.Circle(36.0, 130.0, 250);

    private AdsbAdapter adapter;
    private final List<Long> sleeps = new ArrayList<>();
    private AdsbPoller poller;

    @BeforeEach
    void setUp() {
        adapter = mock(AdsbAdapter.class);
        poller = pollerFor("adsb_fi");
    }

    private AdsbPoller pollerFor(String source) {
        CollectorProperties props =
                new CollectorProperties(
                        source,
                        new Bbox(33, 124, 39, 132),
                        new CollectorProperties.Adsb(
                                "https://example.test",
                                5000,
                                1200,
                                10000,
                                60000,
                                3000,
                                5000,
                                List.of(C0, C1)));
        Clock clock = Clock.fixed(Instant.ofEpochMilli(INGEST), ZoneOffset.UTC);
        return new AdsbPoller(props, adapter, clock, sleeps::add);
    }

    @Test
    void 두_원이_모두_성공하면_병합한_결과와_집계를_돌려준다() {
        when(adapter.fetch(C0)).thenReturn(ok("adsb_fi_circle0.json"));
        when(adapter.fetch(C1)).thenReturn(ok("adsb_fi_circle1.json"));

        PollResult result = poller.pollOnce();

        assertThat(result.reports()).hasSize(7);
        assertThat(result.succeeded()).isEqualTo(2);
        assertThat(result.failed()).isEqualTo(0);
        assertThat(result.rateLimited()).isFalse();
        assertThat(result.dropped().get(DropReason.OUT_OF_BBOX)).isEqualTo(1);
        assertThat(result.reports()).allMatch(r -> r.tsIngestMs() == INGEST);
        assertThat(result.reports())
                .allMatch(r -> AircraftReport.SOURCE_ADSB_FI.equals(r.source()));
    }

    @Test
    void 발행하는_source는_설정값을_따른다() {
        when(adapter.fetch(C0)).thenReturn(ok("adsb_fi_circle0.json"));
        when(adapter.fetch(C1)).thenReturn(ok("adsb_fi_circle1.json"));

        assertThat(pollerFor("replay").pollOnce().reports())
                .isNotEmpty()
                .allMatch(r -> AircraftReport.SOURCE_REPLAY.equals(r.source()));
        assertThat(pollerFor("adsb_lol").pollOnce().reports())
                .isNotEmpty()
                .allMatch(r -> AircraftReport.SOURCE_ADSB_LOL.equals(r.source()));
    }

    @Test
    void replay면_ts_ingest는_수신_시각이_아니라_응답의_now다() {
        when(adapter.fetch(C0)).thenReturn(ok("adsb_fi_circle0.json"));
        when(adapter.fetch(C1)).thenReturn(ok("adsb_fi_circle1.json"));

        PollResult result = pollerFor("replay").pollOnce();

        assertThat(result.reports())
                .isNotEmpty()
                .allMatch(r -> r.tsIngestMs() != INGEST)
                .allMatch(r -> r.tsEventMs() <= r.tsIngestMs());
    }

    @Test
    void 겹치는_항공기는_ts_event가_큰_원_1의_값이_남는다() {
        when(adapter.fetch(C0)).thenReturn(ok("adsb_fi_circle0.json"));
        when(adapter.fetch(C1)).thenReturn(ok("adsb_fi_circle1.json"));

        AircraftReport r781 =
                poller.pollOnce().reports().stream()
                        .filter(r -> r.icao24().equals("781bf7"))
                        .findFirst()
                        .orElseThrow();

        assertThat(r781.tsEventMs()).isEqualTo(1797164809636L);
        assertThat(r781.altBaroFt()).isEqualTo(17425);
    }

    @Test
    void 원을_순서대로_호출하고_사이에_호출_간격만큼_쉰다() {
        when(adapter.fetch(C0)).thenReturn(ok("adsb_fi_circle0.json"));
        when(adapter.fetch(C1)).thenReturn(ok("adsb_fi_circle1.json"));

        poller.pollOnce();

        InOrder order = inOrder(adapter);
        order.verify(adapter).fetch(C0);
        order.verify(adapter).fetch(C1);
        assertThat(sleeps).containsExactly(1200L);
    }

    @Test
    void 원_1이_실패하면_원_0의_결과만_돌려준다() {
        when(adapter.fetch(C0)).thenReturn(ok("adsb_fi_circle0.json"));
        when(adapter.fetch(C1)).thenReturn(new FetchResult.Failed("http 500"));

        PollResult result = poller.pollOnce();

        assertThat(result.reports()).hasSize(5);
        assertThat(result.succeeded()).isEqualTo(1);
        assertThat(result.failed()).isEqualTo(1);
    }

    @Test
    void 원_0이_실패해도_원_1은_호출해서_그_결과를_돌려준다() {
        when(adapter.fetch(C0)).thenReturn(new FetchResult.Failed("timeout"));
        when(adapter.fetch(C1)).thenReturn(ok("adsb_fi_circle1.json"));

        PollResult result = poller.pollOnce();

        assertThat(result.reports()).hasSize(7);
        assertThat(result.succeeded()).isEqualTo(1);
        assertThat(result.failed()).isEqualTo(1);
    }

    @Test
    void 두_원이_모두_실패하면_발행할_것이_없다() {
        when(adapter.fetch(any())).thenReturn(new FetchResult.Failed("down"));

        PollResult result = poller.pollOnce();

        assertThat(result.reports()).isEmpty();
        assertThat(result.succeeded()).isEqualTo(0);
        assertThat(result.failed()).isEqualTo(2);
    }

    @Test
    void 원_0이_429면_원_1은_호출하지_않고_대기_시간을_돌려준다() {
        when(adapter.fetch(C0)).thenReturn(new FetchResult.RateLimited(10000));

        PollResult result = poller.pollOnce();

        verify(adapter, never()).fetch(C1);
        assertThat(result.rateLimited()).isTrue();
        assertThat(result.rateLimitWaitMs()).isEqualTo(10000);
        assertThat(result.reports()).isEmpty();
        assertThat(sleeps).isEmpty();
    }

    @Test
    void 원_1이_429면_원_0의_결과는_남기고_대기_시간을_돌려준다() {
        when(adapter.fetch(C0)).thenReturn(ok("adsb_fi_circle0.json"));
        when(adapter.fetch(C1)).thenReturn(new FetchResult.RateLimited(3000));

        PollResult result = poller.pollOnce();

        assertThat(result.reports()).hasSize(5);
        assertThat(result.rateLimitWaitMs()).isEqualTo(3000);
    }

    @Test
    void 응답_형식이_잘못된_원은_실패로_세고_나머지는_진행한다() {
        when(adapter.fetch(C0)).thenReturn(new FetchResult.Success("not json"));
        when(adapter.fetch(C1)).thenReturn(ok("adsb_fi_circle1.json"));

        PollResult result = poller.pollOnce();

        assertThat(result.failed()).isEqualTo(1);
        assertThat(result.succeeded()).isEqualTo(1);
        assertThat(result.reports()).hasSize(7);
    }

    private static FetchResult ok(String fixture) {
        try (InputStream in = AdsbPollerTest.class.getResourceAsStream("/fixtures/" + fixture)) {
            return new FetchResult.Success(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
