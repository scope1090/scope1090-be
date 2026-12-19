package org.teamerum.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.teamerum.api.TestStates;

class LiveIndexMetricsTest {

    @Test
    void 추적_항공기_수_gauge는_인덱스의_항공기_수를_따른다() {
        LiveIndex index = new LiveIndex(Clock.systemUTC());
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        new LiveIndexMetrics(meters, index);

        index.apply(TestStates.at("71be01", 1_000, 37.5, 126.5, 30_000));
        index.apply(TestStates.at("71be02", 1_000, 37.6, 126.6, 30_000));
        assertThat(meters.get("api.aircraft.tracked").gauge().value()).isEqualTo(2);

        index.remove("71be01");
        assertThat(meters.get("api.aircraft.tracked").gauge().value()).isEqualTo(1);
    }
}
