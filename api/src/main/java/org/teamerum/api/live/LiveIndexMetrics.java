package org.teamerum.api.live;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class LiveIndexMetrics {

    public LiveIndexMetrics(MeterRegistry meters, LiveIndex index) {
        Gauge.builder("api.aircraft.tracked", index, LiveIndex::count).register(meters);
    }
}
