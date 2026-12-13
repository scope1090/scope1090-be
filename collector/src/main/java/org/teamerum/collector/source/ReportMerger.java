package org.teamerum.collector.source;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.teamerum.common.model.AircraftReport;

/** 두 원의 결과를 합침 */
public final class ReportMerger {
    private ReportMerger() {}

    public static List<AircraftReport> latestPerAircraft(List<AircraftReport> reports) {
        Map<String, AircraftReport> byIcao24 = new LinkedHashMap<>();
        for (AircraftReport report : reports) {
            byIcao24.merge(
                    report.icao24(),
                    report,
                    (first, next) -> next.tsEventMs() > first.tsEventMs() ? next : first);
        }
        return List.copyOf(byIcao24.values());
    }
}
