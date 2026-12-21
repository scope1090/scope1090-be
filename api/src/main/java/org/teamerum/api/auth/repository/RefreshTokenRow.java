package org.teamerum.api.auth.repository;

public record RefreshTokenRow(
        long id,
        long userId,
        String tokenHash,
        String familyId,
        long createdMs,
        long expiresMs,
        Long usedMs,
        Long revokedMs) {}
