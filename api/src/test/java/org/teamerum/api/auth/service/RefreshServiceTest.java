package org.teamerum.api.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.teamerum.api.auth.repository.UserRepository;
import org.teamerum.api.auth.repository.UserRow;

class RefreshServiceTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-1234";

    private final JwtTokenService tokens =
            new JwtTokenService(
                    SECRET,
                    "scope1090",
                    900_000,
                    Clock.fixed(Instant.parse("2026-12-21T00:00:00Z"), ZoneOffset.UTC));
    private RefreshTokenService refreshTokens;
    private UserRepository users;
    private RefreshService service;

    @BeforeEach
    void setUp() {
        refreshTokens = mock(RefreshTokenService.class);
        users = mock(UserRepository.class);
        service = new RefreshService(refreshTokens, users, tokens);
    }

    @Test
    void 갱신하면_저장소의_현재_역할로_새_액세스_토큰과_회전된_리프레시_토큰을_돌려준다() {
        when(refreshTokens.rotate("old")).thenReturn(new RefreshRotation(7, "new"));
        when(users.findById(7))
                .thenReturn(
                        Optional.of(new UserRow(7, "a@example.com", "hash", "이름", "ADMIN", 1L)));

        var result = service.refresh("old");

        var verified = tokens.verify(result.accessToken());
        assertThat(verified.userId()).isEqualTo(7);
        assertThat(verified.role()).isEqualTo("ADMIN");
        assertThat(result.refreshToken()).isEqualTo("new");
        assertThat(result.expiresInSec()).isEqualTo(900);
    }

    @Test
    void 리프레시_토큰이_거부되면_그대로_전달한다() {
        when(refreshTokens.rotate("bad")).thenThrow(new InvalidRefreshTokenException());

        assertThatThrownBy(() -> service.refresh("bad"))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void 사용자가_없으면_거부한다() {
        when(refreshTokens.rotate("old")).thenReturn(new RefreshRotation(7, "new"));
        when(users.findById(7)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.refresh("old"))
                .isInstanceOf(InvalidRefreshTokenException.class);
    }

    @Test
    void 로그아웃은_리프레시_토큰_서비스에_위임한다() {
        service.logout("token");

        verify(refreshTokens).revoke("token");
    }
}
