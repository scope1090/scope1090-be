package org.teamerum.processor.domain;

public final class RapidDescentRule {

    public record Result(boolean active, boolean emit) {}

    private final int triggerFpm;
    private final int recoverFpm;
    private final int minAltFt;

    public RapidDescentRule(int triggerFpm, int recoverFpm, int minAltFt) {
        if (triggerFpm >= 0) {
            throw new IllegalArgumentException("triggerFpm must be < 0: " + triggerFpm);
        }
        if (recoverFpm <= triggerFpm) {
            throw new IllegalArgumentException(
                    "recoverFpm must be > triggerFpm: recover="
                            + recoverFpm
                            + " trigger="
                            + triggerFpm);
        }
        this.triggerFpm = triggerFpm;
        this.recoverFpm = recoverFpm;
        this.minAltFt = minAltFt;
    }

    public Result evaluate(boolean active, Integer vrateFpm, Integer altBaroFt) {
        if (vrateFpm == null) {
            return new Result(active, false);
        }
        if (active) {
            return new Result(vrateFpm <= recoverFpm, false);
        }
        boolean start = vrateFpm <= triggerFpm && altBaroFt != null && altBaroFt > minAltFt;
        return new Result(start, start);
    }
}
