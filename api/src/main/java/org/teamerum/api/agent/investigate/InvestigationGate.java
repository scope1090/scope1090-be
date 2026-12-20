package org.teamerum.api.agent.investigate;

import java.time.Clock;

public class InvestigationGate {

    public enum Decision {
        PROCEED,
        UNSUPPORTED,
        STALE,
        COOLDOWN
    }

    private final Clock clock;
    private final long maxAgeMs;
    private final InvestigationCooldown cooldown;

    public InvestigationGate(Clock clock, long maxAgeMs, InvestigationCooldown cooldown) {
        if (maxAgeMs <= 0) {
            throw new IllegalArgumentException("maxAgeMs must be positive");
        }
        this.clock = clock;
        this.maxAgeMs = maxAgeMs;
        this.cooldown = cooldown;
    }

    public Decision check(String type, String icao24, long emitWallMs) {
        if (!InvestigationRequest.SUPPORTED_TYPES.contains(type)) {
            return Decision.UNSUPPORTED;
        }
        if (clock.millis() - emitWallMs > maxAgeMs) {
            return Decision.STALE;
        }
        return cooldown.tryStart(icao24) ? Decision.PROCEED : Decision.COOLDOWN;
    }
}
