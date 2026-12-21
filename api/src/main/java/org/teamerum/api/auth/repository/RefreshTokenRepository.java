package org.teamerum.api.auth.repository;

import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class RefreshTokenRepository {

    private final RefreshTokenMapper mapper;

    public RefreshTokenRepository(RefreshTokenMapper mapper) {
        this.mapper = mapper;
    }

    public void insert(
            long userId, String tokenHash, String familyId, long createdMs, long expiresMs) {
        mapper.insert(userId, tokenHash, familyId, createdMs, expiresMs);
    }

    public Optional<RefreshTokenRow> findByHash(String tokenHash) {
        return Optional.ofNullable(mapper.findByHash(tokenHash));
    }

    public Optional<RefreshTokenRow> findByHashForUpdate(String tokenHash) {
        return Optional.ofNullable(mapper.findByHashForUpdate(tokenHash));
    }

    public boolean consume(String tokenHash, long nowMs) {
        return mapper.markUsed(tokenHash, nowMs) == 1;
    }

    public int revokeFamily(String familyId, long nowMs) {
        return mapper.revokeFamily(familyId, nowMs);
    }
}
