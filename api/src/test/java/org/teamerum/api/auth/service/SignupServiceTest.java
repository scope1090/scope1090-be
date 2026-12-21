package org.teamerum.api.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.teamerum.api.auth.repository.DuplicateEmailException;
import org.teamerum.api.auth.repository.UserRepository;
import org.teamerum.api.auth.repository.UserRow;

class SignupServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-21T00:00:00Z");
    private static final String PASSWORD = "correct-horse-1";

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private UserRepository users;
    private SignupService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        when(users.insert(anyString(), anyString(), anyString(), anyString(), anyLong()))
                .thenAnswer(invocation ->
                        new UserRow(
                                7,
                                invocation.getArgument(0),
                                invocation.getArgument(1),
                                invocation.getArgument(2),
                                invocation.getArgument(3),
                                invocation.getArgument(4)));
        service = new SignupService(users, encoder, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void 이메일을_소문자로_정규화하고_USER로_저장한다() {
        var info = service.signup("  Jeong@Example.COM ", PASSWORD, " 정소현 ");

        assertThat(info).isEqualTo(new UserInfo(7, "jeong@example.com", "정소현", "USER"));
        verify(users)
                .insert(
                        eq("jeong@example.com"),
                        anyString(),
                        eq("정소현"),
                        eq("USER"),
                        eq(NOW.toEpochMilli()));
    }

    @Test
    void 비밀번호는_원문이_아니라_BCrypt_해시로_저장한다() {
        service.signup("a@example.com", PASSWORD, "이름");

        var hash = ArgumentCaptor.forClass(String.class);
        verify(users).insert(anyString(), hash.capture(), anyString(), anyString(), anyLong());
        assertThat(hash.getValue()).isNotEqualTo(PASSWORD).startsWith("$2");
        assertThat(encoder.matches(PASSWORD, hash.getValue())).isTrue();
    }

    @Test
    void 비밀번호는_10자_이상이어야_한다() {
        assertThatThrownBy(() -> service.signup("a@example.com", "123456789", "이름"))
                .isInstanceOfSatisfying(
                        InvalidRequestException.class,
                        e -> assertThat(e.param()).isEqualTo("password"));
        assertThat(service.signup("a@example.com", "1234567890", "이름").id()).isEqualTo(7);
    }

    @Test
    void 비밀번호가_72바이트를_넘으면_거부한다() {
        String tooLong = "a".repeat(73);

        assertThatThrownBy(() -> service.signup("a@example.com", tooLong, "이름"))
                .isInstanceOfSatisfying(
                        InvalidRequestException.class,
                        e -> assertThat(e.param()).isEqualTo("password"));
        assertThat(service.signup("a@example.com", "a".repeat(72), "이름").id()).isEqualTo(7);
    }

    @Test
    void 잘못된_이메일은_거부한다() {
        for (String email :
                new String[] {
                    null,
                    "",
                    "  ",
                    "plain",
                    "a@b",
                    "a b@example.com",
                    "@example.com",
                    "한글@example.com",
                    "a@example.com ".repeat(2),
                    "a".repeat(250) + "@example.com"
                }) {
            assertThatThrownBy(() -> service.signup(email, PASSWORD, "이름"))
                    .as("email=%s", email)
                    .isInstanceOfSatisfying(
                            InvalidRequestException.class,
                            e -> assertThat(e.param()).isEqualTo("email"));
        }
        verify(users, never()).insert(any(), any(), any(), any(), anyLong());
    }

    @Test
    void 표시_이름은_비어_있거나_50자를_넘으면_거부한다() {
        for (String name : new String[] {null, "", "   ", "가".repeat(51)}) {
            assertThatThrownBy(() -> service.signup("a@example.com", PASSWORD, name))
                    .isInstanceOfSatisfying(
                            InvalidRequestException.class,
                            e -> assertThat(e.param()).isEqualTo("display_name"));
        }
        assertThat(service.signup("a@example.com", PASSWORD, "가".repeat(50)).id()).isEqualTo(7);
    }

    @Test
    void 비밀번호가_없으면_거부한다() {
        assertThatThrownBy(() -> service.signup("a@example.com", null, "이름"))
                .isInstanceOfSatisfying(
                        InvalidRequestException.class,
                        e -> assertThat(e.param()).isEqualTo("password"));
    }

    @Test
    void 이미_있는_이메일이면_중복_예외로_바꿔_던진다() {
        when(users.insert(anyString(), anyString(), anyString(), anyString(), anyLong()))
                .thenThrow(new DuplicateEmailException());

        assertThatThrownBy(() -> service.signup("a@example.com", PASSWORD, "이름"))
                .isInstanceOf(EmailAlreadyExistsException.class);
    }
}
