package org.teamerum.api.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.teamerum.api.auth.repository.UserRepository;
import org.teamerum.api.auth.repository.UserRow;

class LoginServiceTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-1234";
    private static final String PASSWORD = "correct-horse-1";

    private final BCryptPasswordEncoder encoder = spy(new BCryptPasswordEncoder(4));
    private final JwtTokenService tokens =
            new JwtTokenService(
                    SECRET,
                    "scope1090",
                    900_000,
                    Clock.fixed(Instant.parse("2026-12-21T00:00:00Z"), ZoneOffset.UTC));
    private final RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
    private UserRepository users;
    private LoginService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        String hash = encoder.encode(PASSWORD);
        when(users.findByEmail("a@example.com"))
                .thenReturn(Optional.of(new UserRow(7, "a@example.com", hash, "이름", "USER", 1L)));
        when(users.findByEmail("none@example.com")).thenReturn(Optional.empty());
        when(refreshTokens.issueForLogin(7)).thenReturn("refresh-7");
        service = new LoginService(users, encoder, tokens, refreshTokens);
    }

    @Test
    void 올바른_자격_증명이면_액세스_토큰을_발급한다() {
        var token = service.login("a@example.com", PASSWORD);

        var verified = tokens.verify(token.accessToken());
        assertThat(verified.userId()).isEqualTo(7);
        assertThat(verified.role()).isEqualTo("USER");
        assertThat(token.expiresInSec()).isEqualTo(900);
        assertThat(token.refreshToken()).isEqualTo("refresh-7");
    }

    @Test
    void 이메일은_공백과_대소문자를_정규화해서_찾는다() {
        assertThat(service.login("  A@Example.COM ", PASSWORD).accessToken()).isNotBlank();
    }

    @Test
    void 비밀번호가_틀리면_거부한다() {
        assertThatThrownBy(() -> service.login("a@example.com", "wrong-password-1"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void 없는_계정도_같은_예외와_같은_메시지로_거부한다() {
        Throwable wrongPassword = catchLogin("a@example.com", "wrong-password-1");
        Throwable unknownAccount = catchLogin("none@example.com", PASSWORD);

        assertThat(unknownAccount).isInstanceOf(InvalidCredentialsException.class);
        assertThat(unknownAccount.getClass()).isEqualTo(wrongPassword.getClass());
        assertThat(unknownAccount.getMessage()).isEqualTo(wrongPassword.getMessage());
    }

    @Test
    void 없는_계정도_비밀번호_비교를_한_번_수행한다() {
        catchLogin("none@example.com", PASSWORD);

        verify(encoder, times(1)).matches(anyString(), anyString());
    }

    @Test
    void 로그인에_실패하면_리프레시_토큰을_발급하지_않는다() {
        catchLogin("a@example.com", "wrong-password-1");
        catchLogin("none@example.com", PASSWORD);

        verify(refreshTokens, never()).issueForLogin(anyLong());
    }

    @Test
    void 빈_입력은_거부한다() {
        for (String[] input :
                new String[][] {
                    {null, PASSWORD},
                    {"", PASSWORD},
                    {"  ", PASSWORD},
                    {"a@example.com", null},
                    {"a@example.com", ""}
                }) {
            assertThatThrownBy(() -> service.login(input[0], input[1]))
                    .isInstanceOf(InvalidCredentialsException.class);
        }
    }

    private Throwable catchLogin(String email, String password) {
        try {
            service.login(email, password);
        } catch (RuntimeException e) {
            return e;
        }
        throw new AssertionError("예외가 나야 합니다");
    }
}
