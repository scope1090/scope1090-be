package org.teamerum.api.live;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;

@Component
public class LiveIndex {

    private final Clock clock;
    private final Map<String, AircraftState> aircraft = new ConcurrentHashMap<>();
    private final CellIndex cells = new CellIndex();
    private final SubscriptionRegistry subscriptions = new SubscriptionRegistry();
    private volatile Long streamNowMs;
    private volatile Long lastStateAtMs;
    private volatile boolean ready;

    public LiveIndex(Clock clock) {
        this.clock = clock;
    }

    public void apply(AircraftState state) {
        AircraftState previous = aircraft.put(state.icao24(), state);
        cells.put(previous, state);
        if (streamNowMs == null || state.tsIngestMs() > streamNowMs) {
            streamNowMs = state.tsIngestMs();
        }
        lastStateAtMs = clock.millis();
        subscriptions.upsert(previous, state);
    }

    public void remove(String icao24) {
        AircraftState previous = aircraft.remove(icao24);
        lastStateAtMs = clock.millis();
        if (previous != null) {
            cells.remove(previous);
            subscriptions.remove(previous);
        }
    }

    public List<AircraftState> candidatesIn(Bbox bbox) {
        return cells.idsIn(bbox).stream().map(aircraft::get).filter(Objects::nonNull).toList();
    }

    public Subscription.Snapshot subscribe(Subscription subscription) {
        synchronized (subscription) {
            subscriptions.register(subscription);
            return subscription.open(candidatesIn(subscription.bbox()));
        }
    }

    public void unsubscribe(Subscription subscription) {
        subscriptions.unregister(subscription);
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
