package org.teamerum.api.live;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.teamerum.common.model.AircraftState;

final class SubscriptionRegistry {

    private final Map<Long, Set<Subscription>> byCell = new ConcurrentHashMap<>();

    void register(Subscription subscription) {
        for (long cell : CellIndex.cellsOf(subscription.bbox())) {
            byCell.computeIfAbsent(cell, key -> ConcurrentHashMap.newKeySet()).add(subscription);
        }
    }

    void unregister(Subscription subscription) {
        for (long cell : CellIndex.cellsOf(subscription.bbox())) {
            Set<Subscription> members = byCell.get(cell);
            if (members != null) {
                members.remove(subscription);
            }
        }
    }

    void upsert(AircraftState previous, AircraftState current) {
        Set<Subscription> candidates = new HashSet<>(in(current));
        if (previous != null) {
            candidates.addAll(in(previous));
        }
        candidates.forEach(subscription -> subscription.onUpsert(current));
    }

    void remove(AircraftState previous) {
        in(previous).forEach(subscription -> subscription.onRemove(previous.icao24()));
    }

    private Set<Subscription> in(AircraftState state) {
        return byCell.getOrDefault(CellIndex.cellOf(state.lat(), state.lon()), Set.of());
    }
}
