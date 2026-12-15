package org.teamerum.api.adapter.in.rest;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;
import org.teamerum.api.live.LiveIndex;

@Component
class LiveIndexHealthIndicator implements HealthIndicator {

    private final LiveIndex index;

    LiveIndexHealthIndicator(LiveIndex index) {
        this.index = index;
    }

    @Override
    public Health health() {
        return index.ready() ? Health.up().build() : Health.down().build();
    }
}
