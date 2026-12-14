package org.teamerum.processor.domain;

import java.util.EnumSet;
import java.util.Set;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.StateFlag;

public final class CorrectionRule {

    // on_ground 추정 기준
    private static final int GROUND_ALT_MAX_FT = 100;
    private static final double GROUND_SPEED_MAX_KT = 40.0;

    private final int altMinFt;
    private final int altMaxFt;
    private final double speedMaxKt;

    public CorrectionRule(int altMinFt, int altMaxFt, double speedMaxKt) {
        if (altMinFt >= altMaxFt) {
            throw new IllegalArgumentException(
                    "altMinFt must be < altMaxFt: " + altMinFt + ", " + altMaxFt);
        }
        this.altMinFt = altMinFt;
        this.altMaxFt = altMaxFt;
        this.speedMaxKt = speedMaxKt;
    }

    public CorrectionResult apply(AircraftReport report) {
        Set<StateFlag> flags = EnumSet.noneOf(StateFlag.class);

        Integer altBaroFt = report.altBaroFt();
        if (altBaroFt != null && (altBaroFt < altMinFt || altBaroFt > altMaxFt)) {
            altBaroFt = null;
            flags.add(StateFlag.ALT_SUSPECT);
        }

        Double gsKt = report.gsKt();
        if (gsKt != null && gsKt > speedMaxKt) {
            gsKt = null;
            flags.add(StateFlag.SPEED_SUSPECT);
        }

        Boolean onGround = report.onGround();
        if (onGround == null && isGroundCondition(altBaroFt, gsKt)) {
            onGround = true;
            flags.add(StateFlag.ON_GROUND_INFERRED);
        }

        AircraftReport corrected =
                new AircraftReport(
                        report.schemaVersion(),
                        report.icao24(),
                        report.callsign(),
                        report.registration(),
                        report.lat(),
                        report.lon(),
                        altBaroFt,
                        report.altGeomFt(),
                        gsKt,
                        report.trackDeg(),
                        report.vrateFpm(),
                        onGround,
                        report.squawk(),
                        report.tsEventMs(),
                        report.tsIngestMs(),
                        report.source(),
                        report.sigType());
        return new CorrectionResult(corrected, flags);
    }

    // 고도와 속도가 둘 다 있고 지상 조건일 때만 true
    private static boolean isGroundCondition(Integer altBaroFt, Double gsKt) {
        return altBaroFt != null
                && gsKt != null
                && altBaroFt <= GROUND_ALT_MAX_FT
                && gsKt < GROUND_SPEED_MAX_KT;
    }
}
