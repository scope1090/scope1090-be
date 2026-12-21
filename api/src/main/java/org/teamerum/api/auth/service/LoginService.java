package org.teamerum.api.auth.service;

import java.util.Locale;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.teamerum.api.auth.repository.UserRepository;
import org.teamerum.api.auth.repository.UserRow;

@Service
public class LoginService {

    private static final String DUMMY_PASSWORD = "dummy-password-for-timing";

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtTokenService tokens;
    private final RefreshTokenService refreshTokens;
    private volatile String dummyHash;

    public LoginService(
            UserRepository users,
            PasswordEncoder encoder,
            JwtTokenService tokens,
            RefreshTokenService refreshTokens) {
        this.users = users;
        this.encoder = encoder;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
    }

    public AuthTokens login(String email, String password) {
        if (email == null || email.isBlank() || password == null || password.isEmpty()) {
            throw new InvalidCredentialsException();
        }
        Optional<UserRow> user = users.findByEmail(email.strip().toLowerCase(Locale.ROOT));
        if (user.isEmpty()) {
            encoder.matches(password, dummyHash());
            throw new InvalidCredentialsException();
        }
        if (!encoder.matches(password, user.get().passwordHash())) {
            throw new InvalidCredentialsException();
        }
        AccessToken access = tokens.issue(user.get().id(), user.get().role());
        return new AuthTokens(
                access.value(),
                access.expiresInSec(),
                refreshTokens.issueForLogin(user.get().id()));
    }

    private String dummyHash() {
        String hash = dummyHash;
        if (hash == null) {
            hash = encoder.encode(DUMMY_PASSWORD);
            dummyHash = hash;
        }
        return hash;
    }
}
