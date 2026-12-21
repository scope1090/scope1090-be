package org.teamerum.api.auth.service;

import org.springframework.stereotype.Service;
import org.teamerum.api.auth.repository.UserRepository;
import org.teamerum.api.auth.repository.UserRow;

@Service
public class RefreshService {

    private final RefreshTokenService refreshTokens;
    private final UserRepository users;
    private final JwtTokenService tokens;

    public RefreshService(
            RefreshTokenService refreshTokens, UserRepository users, JwtTokenService tokens) {
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.tokens = tokens;
    }

    public AuthTokens refresh(String refreshToken) {
        RefreshRotation rotation = refreshTokens.rotate(refreshToken);
        UserRow user =
                users.findById(rotation.userId()).orElseThrow(InvalidRefreshTokenException::new);
        AccessToken access = tokens.issue(user.id(), user.role());
        return new AuthTokens(access.value(), access.expiresInSec(), rotation.refreshToken());
    }

    public void logout(String refreshToken) {
        refreshTokens.revoke(refreshToken);
    }
}
