package org.teamerum.api.agent.run;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class AgentMetricsTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final AgentMetrics metrics = new AgentMetrics(meters);

    @Test
    void 조사_결과는_상태별로_센다() {
        metrics.investigation("ok");
        metrics.investigation("ok");
        metrics.investigation("rejected");

        assertThat(meters.get("agent.investigations").tag("status", "ok").counter().count())
                .isEqualTo(2.0);
        assertThat(meters.get("agent.investigations").tag("status", "rejected").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void 건너뛴_이벤트는_사유별로_센다() {
        metrics.investigationSkipped("cooldown");
        metrics.investigationSkipped("stale");
        metrics.investigationSkipped("cooldown");

        assertThat(
                        meters.get("agent.investigations.skipped")
                                .tag("reason", "cooldown")
                                .counter()
                                .count())
                .isEqualTo(2.0);
        assertThat(
                        meters.get("agent.investigations.skipped")
                                .tag("reason", "stale")
                                .counter()
                                .count())
                .isEqualTo(1.0);
    }

    @Test
    void 조사_카운터는_질의_카운터와_이름이_겹치지_않는다() {
        metrics.query("completed");
        metrics.investigation("ok");

        assertThat(meters.find("agent.queries").counters()).hasSize(1);
        assertThat(meters.find("agent.investigations").counters()).hasSize(1);
    }
}
