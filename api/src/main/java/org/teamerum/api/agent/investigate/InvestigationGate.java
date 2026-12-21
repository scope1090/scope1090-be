package org.teamerum.api.agent.investigate;

import java.time.Clock;
import org.teamerum.api.agent.run.SlidingWindowLimiter;

public class InvestigationGate {

    public enum Decision {
        PROCEED,
        UNSUPPORTED,
        STALE,
        COOLDOWN,
        CAPPED
    }

    private final Clock clock;
    private final long maxAgeMs;
    private final InvestigationCooldown cooldown;
    private final SlidingWindowLimiter cap;

    public InvestigationGate(
            Clock clock, long maxAgeMs, InvestigationCooldown cooldown, SlidingWindowLimiter cap) {
        if (maxAgeMs <= 0) {
            throw new IllegalArgumentException("maxAgeMs must be positive");
        }
        this.clock = clock;
        this.maxAgeMs = maxAgeMs;
        this.cooldown = cooldown;
        this.cap = cap;
    }

    public Decision check(String type, String icao24, long emitWallMs) {
        if (!InvestigationRequest.SUPPORTED_TYPES.contains(type)) {
            return Decision.UNSUPPORTED;
        }
        if (clock.millis() - emitWallMs > maxAgeMs) {
            return Decision.STALE;
        }
        if (!cooldown.tryStart(icao24)) {
            return Decision.COOLDOWN;
        }
        if (!cap.tryAcquire()) {
            cooldown.cancel(icao24);
            return Decision.CAPPED;
        }
        return Decision.PROCEED;
    }
}
