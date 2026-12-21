package org.teamerum.api.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.teamerum.api.auth.repository.RefreshTokenRepository;
import org.teamerum.api.auth.repository.RefreshTokenRow;

@Service
public class RefreshTokenService {

    private static final int TOKEN_BYTES = 32;

    private final RefreshTokenRepository tokens;
    private final Clock clock;
    private final long ttlMs;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(
            RefreshTokenRepository tokens,
            Clock clock,
            @Value("${auth.refresh-ttl-ms:604800000}") long ttlMs) {
        this.tokens = tokens;
        this.clock = clock;
        this.ttlMs = ttlMs;
    }

    public String issueForLogin(long userId) {
        String raw = newToken();
        long now = clock.millis();
        tokens.insert(userId, hash(raw), UUID.randomUUID().toString(), now, now + ttlMs);
        return raw;
    }

    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public RefreshRotation rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidRefreshTokenException();
        }
        long now = clock.millis();
        String hash = hash(rawToken.strip());
        RefreshTokenRow row =
                tokens.findByHashForUpdate(hash).orElseThrow(InvalidRefreshTokenException::new);
        if (row.revokedMs() != null || row.expiresMs() <= now) {
            throw new InvalidRefreshTokenException();
        }
        if (row.usedMs() != null || !tokens.consume(hash, now)) {
            tokens.revokeFamily(row.familyId(), now);
            throw new InvalidRefreshTokenException();
        }
        String next = newToken();
        tokens.insert(row.userId(), hash(next), row.familyId(), now, now + ttlMs);
        return new RefreshRotation(row.userId(), next);
    }

    public void revoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        Optional<RefreshTokenRow> row = tokens.findByHash(hash(rawToken.strip()));
        row.ifPresent(r -> tokens.revokeFamily(r.familyId(), clock.millis()));
    }

    static String hash(String raw) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
