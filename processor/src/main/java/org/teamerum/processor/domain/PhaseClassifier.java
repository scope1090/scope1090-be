package org.teamerum.processor.domain;

import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.Phase;

public final class PhaseClassifier {

    private final int climbFpm;
    private final int descentFpm;
    private final int cruiseAltFt;

    /**
     * @param climbFpm 이 값을 초과하면 CLIMB
     * @param descentFpm 이 값 미만이면 DESCENT
     * @param cruiseAltFt 이 값 이상이면 CRUISE
     */
    public PhaseClassifier(int climbFpm, int descentFpm, int cruiseAltFt) {
        if (descentFpm >= climbFpm) {
            throw new IllegalArgumentException(
                    "descentFpm must be < climbFpm: " + descentFpm + ", " + climbFpm);
        }
        this.climbFpm = climbFpm;
        this.descentFpm = descentFpm;
        this.cruiseAltFt = cruiseAltFt;
    }

    public Phase classify(AircraftReport report) {
        if (Boolean.TRUE.equals(report.onGround())) {
            return Phase.GROUND;
        }
        Integer vrate = report.vrateFpm();
        if (vrate == null) {
            return Phase.UNKNOWN;
        }
        if (vrate > climbFpm) {
            return Phase.CLIMB;
        }
        if (vrate < descentFpm) {
            return Phase.DESCENT;
        }
        Integer alt = report.altBaroFt();
        if (alt == null) {
            return Phase.UNKNOWN;
        }
        return alt >= cruiseAltFt ? Phase.CRUISE : Phase.LEVEL;
    }
}
