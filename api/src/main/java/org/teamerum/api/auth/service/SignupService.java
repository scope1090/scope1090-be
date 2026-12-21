package org.teamerum.api.auth.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.teamerum.api.auth.repository.DuplicateEmailException;
import org.teamerum.api.auth.repository.UserRepository;
import org.teamerum.api.auth.repository.UserRow;

@Service
public class SignupService {

    static final int MIN_PASSWORD_LENGTH = 10;
    static final int MAX_PASSWORD_BYTES = 72;
    static final int MAX_EMAIL_LENGTH = 254;
    static final int MAX_DISPLAY_NAME_LENGTH = 50;
    private static final String ROLE_USER = "USER";
    private static final Pattern EMAIL =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}$");

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final Clock clock;

    public SignupService(UserRepository users, PasswordEncoder encoder, Clock clock) {
        this.users = users;
        this.encoder = encoder;
        this.clock = clock;
    }

    public UserInfo signup(String email, String password, String displayName) {
        String normalizedEmail = normalizeEmail(email);
        validatePassword(password);
        String name = normalizeDisplayName(displayName);
        try {
            UserRow saved =
                    users.insert(
                            normalizedEmail,
                            encoder.encode(password),
                            name,
                            ROLE_USER,
                            clock.millis());
            return new UserInfo(saved.id(), saved.email(), saved.displayName(), saved.role());
        } catch (DuplicateEmailException e) {
            throw new EmailAlreadyExistsException();
        }
    }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new InvalidRequestException("email", "email is required");
        }
        String normalized = email.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > MAX_EMAIL_LENGTH || !EMAIL.matcher(normalized).matches()) {
            throw new InvalidRequestException("email", "email format is invalid");
        }
        return normalized;
    }

    private static void validatePassword(String password) {
        if (password == null) {
            throw new InvalidRequestException("password", "password is required");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new InvalidRequestException(
                    "password", "password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new InvalidRequestException(
                    "password", "password must be at most " + MAX_PASSWORD_BYTES + " bytes");
        }
    }

    private static String normalizeDisplayName(String displayName) {
        if (displayName == null || displayName.isBlank()) {
            throw new InvalidRequestException("display_name", "display_name is required");
        }
        String name = displayName.strip();
        if (name.length() > MAX_DISPLAY_NAME_LENGTH) {
            throw new InvalidRequestException(
                    "display_name",
                    "display_name must be at most " + MAX_DISPLAY_NAME_LENGTH + " characters");
        }
        return name;
    }
}
