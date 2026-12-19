package org.teamerum.api.live;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;

/** WebSocket 구독 하나의 영역, 보이는 항공기, 아직 보내지 않은 변경 */
public final class Subscription {

    private final Bbox bbox;
    private final Integer minAltFt;
    private final int maxResults;
    private final Set<String> visible = new HashSet<>();
    private final Map<String, AircraftState> pending = new LinkedHashMap<>();

    public Subscription(Bbox bbox, Integer minAltFt, int maxResults) {
        this.bbox = bbox;
        this.minAltFt = minAltFt;
        this.maxResults = maxResults;
    }

    public Bbox bbox() {
        return bbox;
    }

    public record Snapshot(List<AircraftState> aircraft, boolean truncated) {}

    public record Delta(List<AircraftState> upsert, List<String> remove) {
        public boolean isEmpty() {
            return upsert.isEmpty() && remove.isEmpty();
        }
    }

    synchronized Snapshot open(List<AircraftState> candidates) {
        List<AircraftState> matched =
                candidates.stream()
                        .filter(this::matches)
                        .sorted(Comparator.comparing(AircraftState::icao24))
                        .toList();
        List<AircraftState> selected = matched.stream().limit(maxResults).toList();
        visible.clear();
        pending.clear();
        selected.forEach(state -> visible.add(state.icao24()));
        return new Snapshot(selected, matched.size() > maxResults);
    }

    synchronized void onUpsert(AircraftState state) {
        if (matches(state)) {
            if (visible.contains(state.icao24()) || visible.size() < maxResults) {
                visible.add(state.icao24());
                pending.put(state.icao24(), state);
            }
        } else if (visible.remove(state.icao24())) {
            pending.put(state.icao24(), null);
        }
    }

    synchronized void onRemove(String icao24) {
        if (visible.remove(icao24)) {
            pending.put(icao24, null);
        }
    }

    public synchronized Delta drain() {
        List<AircraftState> upsert = new ArrayList<>();
        List<String> remove = new ArrayList<>();
        pending.forEach((icao24, state) -> {
            if (state == null) {
                remove.add(icao24);
            } else {
                upsert.add(state);
            }
        });
        pending.clear();
        return new Delta(upsert, remove);
    }

    private boolean matches(AircraftState state) {
        return bbox.contains(state.lat(), state.lon()) && AircraftList.highEnough(state, minAltFt);
    }
}
