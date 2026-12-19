package org.teamerum.api.agent.tool;

import org.teamerum.api.agent.tool.track.TrackSummarizer;
import org.teamerum.api.agent.tool.track.TrackSummary;

import java.util.List;
import org.teamerum.api.port.TrackReader;
import org.teamerum.api.port.TrackStoreUnavailableException;
import org.teamerum.api.track.TrackPoint;

public class TrackTools {

    private final TrackReader reader;

    public TrackTools(TrackReader reader) {
        this.reader = reader;
    }

    public ToolResult<TrackSummary> getTrackSummary(
            String callId, String icao24, Long fromMs, Long toMs) {
        try {
            String id = ToolInputs.icao24(icao24);
            TimeRange range = ToolInputs.timeRange(fromMs, toMs);
            List<TrackPoint> points = reader.find(id, range.fromMs(), range.toMs());
            return TrackSummarizer.summarize(points)
                    .map(summary -> ToolResult.ok(callId, summary))
                    .orElseGet(() -> ToolResult.noData(callId, "no track points in range"));
        } catch (ToolInputException e) {
            return ToolResult.invalidInput(callId, e.getMessage());
        } catch (TrackStoreUnavailableException e) {
            return ToolResult.unavailable(callId, "track store unavailable");
        }
    }
}
