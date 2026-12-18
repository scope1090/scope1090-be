package org.teamerum.api.adapter.in.rest;

import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.live.AircraftView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.AircraftReader;

@RestController
class AircraftController {

    private static final Pattern ICAO24 = Pattern.compile("[0-9a-f]{6}");

    private final LiveIndex index;
    private final AircraftReader reader;

    AircraftController(LiveIndex index, AircraftReader reader) {
        this.index = index;
        this.reader = reader;
    }

    @GetMapping("/api/v1/aircraft/{icao24}")
    AircraftView detail(@PathVariable("icao24") String icao24) {
        if (!ICAO24.matcher(icao24).matches()) {
            throw ApiException.invalidParameter("icao24", "icao24 must match ^[0-9a-f]{6}$");
        }
        long streamNowMs = readyStreamNowMs();
        return reader.find(icao24)
                .map(state -> AircraftView.of(state, streamNowMs))
                .orElseThrow(() -> ApiException.notFound("aircraft not found"));
    }

    private long readyStreamNowMs() {
        Long streamNowMs = index.streamNowMs();
        if (!index.ready() || streamNowMs == null) {
            throw ApiException.notReady();
        }
        return streamNowMs;
    }
}
