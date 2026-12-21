package org.teamerum.api.auth.service;

public record AuthTokens(String accessToken, long expiresInSec, String refreshToken) {}
