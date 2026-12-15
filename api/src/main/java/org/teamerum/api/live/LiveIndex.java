package org.teamerum.api.live;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.teamerum.common.model.AircraftState;

@Component
public class LiveIndex {

    private final Map<String, AircraftState> aircraft = new ConcurrentHashMap<>();
    private volatile Long streamNowMs;

    public void apply(AircraftState state) {
        aircraft.put(state.icao24(), state);
        if (streamNowMs == null || state.tsIngestMs() > streamNowMs) {
            streamNowMs = state.tsIngestMs();
        }
    }

    public void remove(String icao24) {
        aircraft.remove(icao24);
    }

    public int count() {
        return aircraft.size();
    }

    public Long streamNowMs() {
        return streamNowMs;
    }
}
