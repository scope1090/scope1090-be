package org.teamerum.api.agent.investigate;

import java.util.Set;
import java.util.regex.Pattern;
import org.teamerum.api.agent.prompt.ExternalText;
import org.teamerum.api.event.EventView;

public final class InvestigationRequest {

    public static final Set<String> SUPPORTED_TYPES =
            Set.of("EMERGENCY_SQUAWK", "RAPID_DESCENT", "SIGNAL_LOST");

    private static final Pattern ICAO24 = Pattern.compile("[0-9a-f]{6}");

    private InvestigationRequest() {}

    public static String text(EventView event) {
        if (!SUPPORTED_TYPES.contains(event.type())) {
            throw new IllegalArgumentException("unsupported event type: " + event.type());
        }
        if (event.icao24() == null || !ICAO24.matcher(event.icao24()).matches()) {
            throw new IllegalArgumentException("invalid icao24");
        }
        StringBuilder text = new StringBuilder("다음 이벤트를 조사해 주세요.\n<event>\n");
        text.append("type: ").append(event.type()).append('\n');
        text.append("icao24: ").append(event.icao24()).append('\n');
        String callsign = ExternalText.callsign(event.callsign());
        callsign = callsign == null ? null : callsign.strip();
        if (callsign != null && !callsign.isEmpty()) {
            text.append("callsign: ").append(callsign).append('\n');
        }
        text.append("event_ts_ms: ").append(event.tsEventMs()).append('\n');
        text.append("</event>");
        return text.toString();
    }
}
