package org.teamerum.api.agent.tool;

import java.util.List;
import org.teamerum.api.event.EventList;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.EventStoreUnavailableException;

public class EventTools {

    private final LiveIndex index;
    private final EventReader reader;

    public EventTools(LiveIndex index, EventReader reader) {
        this.index = index;
        this.reader = reader;
    }

    public ToolResult<EventList> getEvents(
            String callId, String type, String icao24, String airport, Long fromMs, Long toMs) {
        try {
            String eventType = ToolInputs.optionalEventType(type);
            String aircraftId = ToolInputs.optionalIcao24(icao24);
            String airportIcao = ToolInputs.optionalAirport(airport);
            TimeRange range = ToolInputs.timeRange(fromMs, toMs);
            long streamNowMs = readyStreamNowMs();
            List<EventView> events =
                    reader.find(
                            new EventQuery(
                                    eventType,
                                    aircraftId,
                                    airportIcao,
                                    range.fromMs(),
                                    range.toMs(),
                                    ToolInputs.MAX_ROWS));
            if (events.isEmpty()) {
                return ToolResult.noData(callId, "no events");
            }
            return ToolResult.ok(callId, new EventList(streamNowMs, events.size(), events));
        } catch (ToolInputException e) {
            return ToolResult.invalidInput(callId, e.getMessage());
        } catch (ToolUnavailableException e) {
            return ToolResult.unavailable(callId, e.getMessage());
        } catch (EventStoreUnavailableException e) {
            return ToolResult.unavailable(callId, "event store unavailable");
        }
    }

    private long readyStreamNowMs() {
        Long streamNowMs = index.streamNowMs();
        if (!index.ready() || streamNowMs == null) {
            throw new ToolUnavailableException("index warming up");
        }
        return streamNowMs;
    }
}
