package org.teamerum.processor.domain;

import java.util.Optional;
import java.util.Set;

public final class EmergencySquawk {

    private static final Set<String> EMERGENCY_CODES = Set.of("7500", "7600", "7700");

    private EmergencySquawk() {}

    public static Optional<String> detect(String before, String now) {
        if (isBlank(now) || !EMERGENCY_CODES.contains(now)) {
            return Optional.empty();
        }
        if (now.equals(before)) {
            return Optional.empty();
        }
        return Optional.of(now);
    }

    public static String carry(String before, String now) {
        return isBlank(now) ? before : now;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
