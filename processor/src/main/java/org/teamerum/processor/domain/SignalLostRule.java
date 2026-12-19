package org.teamerum.processor.domain;

public final class SignalLostRule {

    private final long signalLostMs;

    public SignalLostRule(long signalLostMs) {
        if (signalLostMs <= 0) {
            throw new IllegalArgumentException("signalLostMs must be > 0: " + signalLostMs);
        }
        this.signalLostMs = signalLostMs;
    }

    public boolean shouldEmit(TrackContext ctx, long streamTimeMs) {
        if (ctx.signalLostEmitted() || !Boolean.FALSE.equals(ctx.lastOnGround())) {
            return false;
        }
        return streamTimeMs - ctx.lastSeenStreamMs() >= signalLostMs;
    }
}
