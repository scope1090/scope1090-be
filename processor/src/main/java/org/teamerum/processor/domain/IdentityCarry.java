package org.teamerum.processor.domain;

public final class IdentityCarry {

    public record Result(
            String callsign,
            String registration,
            String lastCallsign,
            Long lastCallsignTsMs,
            String lastRegistration) {}

    private final long carryMs;

    public IdentityCarry(long carryMs) {
        if (carryMs <= 0) {
            throw new IllegalArgumentException("carryMs must be > 0: " + carryMs);
        }
        this.carryMs = carryMs;
    }

    public Result apply(
            TrackContext previous, String callsign, String registration, long tsEventMs) {
        String prevCallsign = previous == null ? null : previous.lastCallsign();
        Long prevCallsignTsMs = previous == null ? null : previous.lastCallsignTsMs();
        String prevRegistration = previous == null ? null : previous.lastRegistration();

        String outCallsign;
        String storedCallsign;
        Long storedCallsignTsMs;
        if (present(callsign)) {
            outCallsign = callsign;
            storedCallsign = callsign;
            storedCallsignTsMs = tsEventMs;
        } else {
            boolean carriable =
                    prevCallsign != null
                            && prevCallsignTsMs != null
                            && tsEventMs - prevCallsignTsMs <= carryMs;
            outCallsign = carriable ? prevCallsign : null;
            storedCallsign = prevCallsign;
            storedCallsignTsMs = prevCallsignTsMs;
        }

        String outRegistration = present(registration) ? registration : prevRegistration;

        return new Result(
                outCallsign, outRegistration, storedCallsign, storedCallsignTsMs, outRegistration);
    }

    public String carriedCallsign(TrackContext ctx) {
        if (ctx.lastCallsign() == null || ctx.lastCallsignTsMs() == null) {
            return null;
        }
        boolean carriable = ctx.lastTsEventMs() - ctx.lastCallsignTsMs() <= carryMs;
        return carriable ? ctx.lastCallsign() : null;
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
