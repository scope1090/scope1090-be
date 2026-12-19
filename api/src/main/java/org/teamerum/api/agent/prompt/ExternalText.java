package org.teamerum.api.agent.prompt;

import java.util.Locale;

public final class ExternalText {

    private static final int CALLSIGN_MAX = 8;
    private static final int REGISTRATION_MAX = 10;

    private ExternalText() {}

    public static String callsign(String raw) {
        return clean(raw, CALLSIGN_MAX, true);
    }

    public static String registration(String raw) {
        return clean(raw, REGISTRATION_MAX, false);
    }

    private static String clean(String raw, int max, boolean allowSpace) {
        if (raw == null) {
            return null;
        }
        StringBuilder cleaned = new StringBuilder();
        for (char c : raw.toUpperCase(Locale.ROOT).toCharArray()) {
            boolean allowed =
                    (c >= 'A' && c <= 'Z')
                            || (c >= '0' && c <= '9')
                            || (allowSpace && c == ' ')
                            || (!allowSpace && c == '-');
            if (allowed) {
                cleaned.append(c);
            }
        }
        return cleaned.length() > max ? cleaned.substring(0, max) : cleaned.toString();
    }
}
