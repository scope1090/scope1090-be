package org.teamerum.api.agent.tool;

import java.util.List;
import java.util.function.Supplier;
import org.teamerum.api.live.AircraftList;
import org.teamerum.api.live.AircraftSearchResult;
import org.teamerum.api.live.AircraftView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.AircraftReader;
import org.teamerum.api.port.AircraftStoreUnavailableException;
import org.teamerum.api.port.CorruptAircraftStateException;
import org.teamerum.common.geo.Bbox;

public class AircraftTools {

    private final LiveIndex index;
    private final AircraftReader reader;

    public AircraftTools(LiveIndex index, AircraftReader reader) {
        this.index = index;
        this.reader = reader;
    }

    public ToolResult<AircraftList> getAircraftInArea(
            String callId,
            Double minLat,
            Double maxLat,
            Double minLon,
            Double maxLon,
            Integer minAltFt) {
        return run(
                callId,
                () -> {
                    Bbox bbox = ToolInputs.bbox(minLat, maxLat, minLon, maxLon);
                    long streamNowMs = readyStreamNowMs();
                    AircraftList list =
                            AircraftList.of(
                                    reader.findIn(bbox),
                                    bbox,
                                    minAltFt,
                                    ToolInputs.MAX_ROWS,
                                    streamNowMs);
                    if (list.count() == 0) {
                        return ToolResult.noData(callId, "no aircraft in area");
                    }
                    return ToolResult.ok(callId, list);
                });
    }

    public ToolResult<AircraftSearchResult> searchAircraft(String callId, String q) {
        return run(
                callId,
                () -> {
                    String query = ToolInputs.query(q);
                    long streamNowMs = readyStreamNowMs();
                    List<AircraftView> views =
                            index.search(query, ToolInputs.MAX_SEARCH_ROWS).stream()
                                    .map(state -> AircraftView.of(state, streamNowMs))
                                    .toList();
                    if (views.isEmpty()) {
                        return ToolResult.noData(callId, "no matching aircraft");
                    }
                    return ToolResult.ok(
                            callId, new AircraftSearchResult(streamNowMs, views.size(), views));
                });
    }

    public ToolResult<AircraftView> getAircraftDetail(String callId, String icao24) {
        return run(
                callId,
                () -> {
                    String id = ToolInputs.icao24(icao24);
                    long streamNowMs = readyStreamNowMs();
                    return reader.find(id)
                            .map(state ->
                                    ToolResult.ok(callId, AircraftView.of(state, streamNowMs)))
                            .orElseGet(() -> ToolResult.noData(callId, "aircraft not found"));
                });
    }

    private long readyStreamNowMs() {
        Long streamNowMs = index.streamNowMs();
        if (!index.ready() || streamNowMs == null) {
            throw new ToolUnavailableException("index warming up");
        }
        return streamNowMs;
    }

    private <T> ToolResult<T> run(String callId, Supplier<ToolResult<T>> action) {
        try {
            return action.get();
        } catch (ToolInputException e) {
            return ToolResult.invalidInput(callId, e.getMessage());
        } catch (ToolUnavailableException e) {
            return ToolResult.unavailable(callId, e.getMessage());
        } catch (AircraftStoreUnavailableException | CorruptAircraftStateException e) {
            return ToolResult.unavailable(callId, "aircraft store unavailable");
        }
    }
}
