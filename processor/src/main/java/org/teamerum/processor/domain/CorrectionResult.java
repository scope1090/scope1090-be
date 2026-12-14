package org.teamerum.processor.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.StateFlag;

public record CorrectionResult(AircraftReport report, Set<StateFlag> flags) {

    public CorrectionResult {
        EnumSet<StateFlag> copy = EnumSet.noneOf(StateFlag.class);
        copy.addAll(flags);
        flags = Collections.unmodifiableSet(copy);
    }
}
