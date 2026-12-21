package org.teamerum.api.auth.service;

public record AccessToken(String value, long expiresInSec) {}
