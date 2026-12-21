package org.teamerum.api.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.teamerum.api.auth.repository.UserRepository;
import org.teamerum.api.auth.repository.UserRow;

class UserServiceTest {

    private static final String PASSWORD = "correct-horse-1";

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private UserRepository users;
    private UserService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        service = new UserService(users, encoder);
        var row = new UserRow(7, "a@example.com", encoder.encode(PASSWORD), "정소현", "USER", 1_000L);
        when(users.findById(7)).thenReturn(Optional.of(row));
        when(users.updateDisplayName(anyLong(), anyString())).thenReturn(true);
        when(users.deleteById(7)).thenReturn(true);
    }

    @Test
    void 표시_이름은_앞뒤_공백을_제거해_저장한다() {
        var info = service.updateDisplayName(7, "  새 이름  ");

        verify(users).updateDisplayName(7, "새 이름");
        assertThat(info.id()).isEqualTo(7);
        assertThat(info.email()).isEqualTo("a@example.com");
        assertThat(info.role()).isEqualTo("USER");
    }

    @Test
    void 표시_이름은_50자까지_허용한다() {
        service.updateDisplayName(7, "a".repeat(50));

        verify(users).updateDisplayName(7, "a".repeat(50));
    }

    @Test
    void 표시_이름이_비어_있거나_공백만이거나_51자면_거부한다() {
        for (String bad : new String[] {null, "", "   ", "a".repeat(51)}) {
            assertThatThrownBy(() -> service.updateDisplayName(7, bad))
                    .isInstanceOf(InvalidRequestException.class)
                    .extracting(e -> ((InvalidRequestException) e).param())
                    .isEqualTo("display_name");
        }
        verify(users, never()).updateDisplayName(anyLong(), anyString());
    }

    @Test
    void 이미_없는_사용자의_수정은_인증_실패다() {
        when(users.updateDisplayName(7, "새 이름")).thenReturn(false);

        assertThatThrownBy(() -> service.updateDisplayName(7, "새 이름"))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void 비밀번호가_맞으면_사용자를_삭제한다() {
        service.withdraw(7, PASSWORD);

        verify(users).deleteById(7);
    }

    @Test
    void 비밀번호가_틀리거나_없으면_삭제하지_않고_INVALID_CREDENTIALS다() {
        for (String bad : new String[] {"wrong-password-1", "", null}) {
            assertThatThrownBy(() -> service.withdraw(7, bad))
                    .isInstanceOf(InvalidCredentialsException.class);
        }
        verify(users, never()).deleteById(anyLong());
    }

    @Test
    void 이미_없는_사용자의_탈퇴는_인증_실패다() {
        when(users.findById(8)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.withdraw(8, PASSWORD))
                .isInstanceOf(InvalidTokenException.class);
        verify(users, never()).deleteById(anyLong());
    }
}
