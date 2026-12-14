package org.teamerum.processor.domain;

public final class CtxLifecycle {

    public enum Action {
        KEEP,
        TOMBSTONE,
        TOMBSTONE_AND_DELETE,
        DELETE
    }

    private final long tombstoneMs;
    private final long retentionMs;

    public CtxLifecycle(long tombstoneMs, long retentionMs) {
        if (tombstoneMs <= 0) {
            throw new IllegalArgumentException("tombstoneMs must be > 0: " + tombstoneMs);
        }
        if (retentionMs <= tombstoneMs) {
            throw new IllegalArgumentException(
                    "retentionMs must be > tombstoneMs: " + retentionMs + " <= " + tombstoneMs);
        }
        this.tombstoneMs = tombstoneMs;
        this.retentionMs = retentionMs;
    }

    public Action decide(TrackContext ctx, long streamTimeMs) {
        long idleMs = streamTimeMs - ctx.lastSeenStreamMs();
        if (idleMs >= retentionMs) {
            return ctx.tombstoneEmitted() ? Action.DELETE : Action.TOMBSTONE_AND_DELETE;
        }
        if (idleMs >= tombstoneMs && !ctx.tombstoneEmitted()) {
            return Action.TOMBSTONE;
        }
        return Action.KEEP;
    }
}
