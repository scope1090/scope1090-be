package org.teamerum.api.live;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.teamerum.common.model.AircraftState;

@Component
public class LiveIndex {

    private final Clock clock;
    private final Map<String, AircraftState> aircraft = new ConcurrentHashMap<>();
    private volatile Long streamNowMs;
    private volatile Long lastStateAtMs;
    private volatile boolean ready;

    public LiveIndex(Clock clock) {
        this.clock = clock;
    }

    public void apply(AircraftState state) {
        aircraft.put(state.icao24(), state);
        if (streamNowMs == null || state.tsIngestMs() > streamNowMs) {
            streamNowMs = state.tsIngestMs();
        }
        lastStateAtMs = clock.millis();
    }

    public void remove(String icao24) {
        aircraft.remove(icao24);
        lastStateAtMs = clock.millis();
    }

    public void markReady() {
        ready = true;
    }

    public boolean ready() {
        return ready;
    }

    public int count() {
        return aircraft.size();
    }

    public Long streamNowMs() {
        return streamNowMs;
    }

    public Long lastStateElapsedMs() {
        Long last = lastStateAtMs;
        return last == null ? null : clock.millis() - last;
    }
}
