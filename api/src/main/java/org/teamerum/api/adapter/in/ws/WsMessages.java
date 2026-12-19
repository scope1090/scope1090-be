package org.teamerum.api.adapter.in.ws;

import java.util.List;
import org.teamerum.api.live.AircraftView;

final class WsMessages {

    private WsMessages() {}

    record Snapshot(
            String type,
            long seq,
            long streamNowMs,
            boolean truncated,
            List<AircraftView> aircraft) {}

    record Delta(
            String type,
            long seq,
            long streamNowMs,
            List<AircraftView> upsert,
            List<String> remove) {}

    record Error(String type, String code, String message) {
        Error(String code, String message) {
            this("error", code, message);
        }
    }

    record Pong(String type) {
        Pong() {
            this("pong");
        }
    }
}
