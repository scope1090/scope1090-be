package org.teamerum.api.adapter.in.rest;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.live.LiveIndex;

@RestController
class StatusController {

    private final LiveIndex index;

    StatusController(LiveIndex index) {
        this.index = index;
    }

    @GetMapping("/api/v1/status")
    StatusResponse status() {
        return new StatusResponse(
                index.ready(), index.streamNowMs(), index.count(), index.lastStateElapsedMs());
    }

    record StatusResponse(boolean ready, Long streamNowMs, int count, Long lastStateElapsedMs) {}
}
