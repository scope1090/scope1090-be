package org.teamerum.processor.domain;

import java.util.Set;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.StateFlag;

public record CorrectionResult(AircraftReport report, Set<StateFlag> flags) {

    public CorrectionResult {
        flags = Set.copyOf(flags);
    }
}
