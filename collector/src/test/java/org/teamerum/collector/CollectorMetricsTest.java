package org.teamerum.collector;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.teamerum.collector.config.CollectorProperties;
import org.teamerum.collector.source.DropReason;
import org.teamerum.collector.source.PollResult;
import org.teamerum.common.geo.Bbox;

class CollectorMetricsTest {

    private SimpleMeterRegistry registry;
    private CollectorMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new CollectorMetrics(registry, properties("adsb_fi"));
    }

    @Test
    void 시작하면_제외_사유_카운터가_0으로_등록된다() {
        assertThat(registry.find("collector.dropped").counters())
                .hasSize(DropReason.values().length);
    }

    @Test
    void 제외_사유별_개수를_소문자_라벨로_센다() {
        PollResult result =
                new PollResult(
                        List.of(),
                        Map.of(DropReason.OUT_OF_BBOX, 3, DropReason.NO_POSITION, 1),
                        2,
                        0,
                        0);

        metrics.record(result, 0, 100);

        assertThat(dropped("out_of_bbox")).isEqualTo(3.0);
        assertThat(dropped("no_position")).isEqualTo(1.0);
        assertThat(dropped("invalid_icao24")).isEqualTo(0.0);
    }

    @Test
    void 발행_요청_건수를_센다() {
        metrics.record(result(2, 0, 0), 5, 100);
        metrics.record(result(2, 0, 0), 7, 100);

        assertThat(counter("collector.reports.emitted")).isEqualTo(12.0);
    }

    @Test
    void 실패한_원의_수를_센다() {
        metrics.record(result(0, 2, 0), 0, 100);

        assertThat(counter("collector.poll.errors")).isEqualTo(2.0);
    }

    @Test
    void 실패가_없으면_오류_카운터는_늘지_않는다() {
        metrics.record(result(2, 0, 0), 5, 100);

        assertThat(registry.find("collector.poll.errors").counter()).isNull();
    }

    @Test
    void http429를_받은_주기만_센다() {
        metrics.record(result(1, 0, 10000), 0, 100);
        metrics.record(result(2, 0, 0), 5, 100);

        assertThat(counter("collector.rate.limited")).isEqualTo(1.0);
    }

    @Test
    void 한_주기에_걸린_시간을_기록한다() {
        metrics.record(result(2, 0, 0), 5, 2500);

        var timer = registry.get("collector.poll.duration").timer();
        assertThat(timer.count()).isEqualTo(1);
        assertThat(timer.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(2500.0);
    }

    @Test
    void source_라벨은_설정값을_쓴다() {
        CollectorMetrics replay = new CollectorMetrics(registry, properties("replay"));

        replay.record(new PollResult(List.of(), Map.of(), 1, 1, 10000), 4, 100);

        assertThat(sourceCounter("collector.reports.emitted", "replay")).isEqualTo(4.0);
        assertThat(sourceCounter("collector.poll.errors", "replay")).isEqualTo(1.0);
        assertThat(sourceCounter("collector.rate.limited", "replay")).isEqualTo(1.0);
        assertThat(registry.find("collector.reports.emitted").tag("source", "adsb_fi").counter())
                .isNull();
    }

    private double sourceCounter(String name, String source) {
        return registry.get(name).tag("source", source).counter().count();
    }

    private static CollectorProperties properties(String source) {
        return new CollectorProperties(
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
                        List.of(new CollectorProperties.Circle(36.0, 125.0, 250))));
    }

    private double dropped(String reason) {
        return registry.get("collector.dropped").tag("reason", reason).counter().count();
    }

    private double counter(String name) {
        return registry.get(name).counter().count();
    }

    private static PollResult result(int succeeded, int failed, long rateLimitWaitMs) {
        return new PollResult(List.of(), Map.of(), succeeded, failed, rateLimitWaitMs);
    }
}
