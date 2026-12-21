package org.teamerum.api.auth.repository;

public record UserRow(
        long id,
        String email,
        String passwordHash,
        String displayName,
        String role,
        long createdMs) {}
