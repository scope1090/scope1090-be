package org.teamerum.collector.source;

import java.util.List;
import java.util.Map;
import org.teamerum.common.model.AircraftReport;

public record ParseResult(List<AircraftReport> reports, Map<DropReason, Integer> dropped) {
    public ParseResult {
        reports = List.copyOf(reports);
        dropped = Map.copyOf(dropped);
    }

    public int droppedCount(DropReason reason) {
        return dropped.getOrDefault(reason, 0);
    }
}
