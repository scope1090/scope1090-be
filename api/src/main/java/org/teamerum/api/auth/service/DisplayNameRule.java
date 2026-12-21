package org.teamerum.api.auth.service;

final class DisplayNameRule {

    static final int MAX_LENGTH = 50;

    private DisplayNameRule() {}

    static String normalize(String displayName) {
        if (displayName == null || displayName.isBlank()) {
            throw new InvalidRequestException("display_name", "display_name is required");
        }
        String name = displayName.strip();
        if (name.length() > MAX_LENGTH) {
            throw new InvalidRequestException(
                    "display_name", "display_name must be at most " + MAX_LENGTH + " characters");
        }
        return name;
    }
}
