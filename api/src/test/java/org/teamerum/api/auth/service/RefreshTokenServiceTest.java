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
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.teamerum.api.auth.repository.RefreshTokenRepository;
import org.teamerum.api.auth.repository.RefreshTokenRow;

class RefreshTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-21T00:00:00Z");
    private static final long NOW_MS = NOW.toEpochMilli();
    private static final long TTL_MS = 604_800_000L;
    private static final String RAW = "raw-token-value";
    private static final String FAMILY = "11111111-1111-1111-1111-111111111111";

    private RefreshTokenRepository tokens;
    private RefreshTokenService service;

    @BeforeEach
    void setUp() {
        tokens = mock(RefreshTokenRepository.class);
        service = new RefreshTokenService(tokens, Clock.fixed(NOW, ZoneOffset.UTC), TTL_MS);
    }

    @Test
    void 해시는_SHA256_소문자_hex이다() {
        assertThat(RefreshTokenService.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void 로그인용_토큰은_해시만_저장하고_새_가족과_7일_만료를_쓴다() {
        String raw = service.issueForLogin(7);

        var hash = ArgumentCaptor.forClass(String.class);
        var family = ArgumentCaptor.forClass(String.class);
        verify(tokens)
                .insert(eq(7L), hash.capture(), family.capture(), eq(NOW_MS), eq(NOW_MS + TTL_MS));
        assertThat(raw).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(hash.getValue()).isEqualTo(RefreshTokenService.hash(raw)).isNotEqualTo(raw);
        assertThat(family.getValue()).hasSize(36);
    }

    @Test
    void 발급할_때마다_토큰과_가족이_다르다() {
        String first = service.issueForLogin(7);
        String second = service.issueForLogin(7);

        var family = ArgumentCaptor.forClass(String.class);
        verify(tokens, org.mockito.Mockito.times(2))
                .insert(anyLong(), anyString(), family.capture(), anyLong(), anyLong());
        assertThat(first).isNotEqualTo(second);
        assertThat(family.getAllValues().get(0)).isNotEqualTo(family.getAllValues().get(1));
    }

    @Test
    void 갱신하면_같은_가족으로_새_토큰을_저장하고_기존_토큰은_사용_처리한다() {
        stubRow(row(null, null, NOW_MS + 1000));
        when(tokens.consume(RefreshTokenService.hash(RAW), NOW_MS)).thenReturn(true);

        var rotation = service.rotate(RAW);

        var hash = ArgumentCaptor.forClass(String.class);
        verify(tokens).insert(eq(7L), hash.capture(), eq(FAMILY), eq(NOW_MS), eq(NOW_MS + TTL_MS));
        assertThat(rotation.userId()).isEqualTo(7);
        assertThat(rotation.refreshToken()).isNotEqualTo(RAW).hasSize(43);
        assertThat(hash.getValue()).isEqualTo(RefreshTokenService.hash(rotation.refreshToken()));
        verify(tokens, never()).revokeFamily(anyString(), anyLong());
    }

    @Test
    void 앞뒤_공백이_있어도_같은_토큰으로_본다() {
        stubRow(row(null, null, NOW_MS + 1000));
        when(tokens.consume(RefreshTokenService.hash(RAW), NOW_MS)).thenReturn(true);

        assertThat(service.rotate("  " + RAW + " \n").userId()).isEqualTo(7);
    }

    @Test
    void 없는_토큰은_아무것도_쓰지_않고_거부한다() {
        when(tokens.findByHashForUpdate(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.rotate(RAW))
                .isInstanceOf(InvalidRefreshTokenException.class);
        verifyNoWrites();
    }

    @Test
    void 만료된_토큰은_거부하고_쓰지_않는다() {
        stubRow(row(null, null, NOW_MS));

        assertThatThrownBy(() -> service.rotate(RAW))
                .isInstanceOf(InvalidRefreshTokenException.class);
        verifyNoWrites();
    }

    @Test
    void 이미_폐기된_토큰은_거부하고_쓰지_않는다() {
        stubRow(row(null, NOW_MS - 1, NOW_MS + 1000));

        assertThatThrownBy(() -> service.rotate(RAW))
                .isInstanceOf(InvalidRefreshTokenException.class);
        verifyNoWrites();
    }

    @Test
    void 이미_사용된_토큰을_다시_쓰면_가족_전체를_폐기하고_거부한다() {
        stubRow(row(NOW_MS - 5, null, NOW_MS + 1000));

        assertThatThrownBy(() -> service.rotate(RAW))
                .isInstanceOf(InvalidRefreshTokenException.class);
        verify(tokens).revokeFamily(FAMILY, NOW_MS);
        verify(tokens, never()).insert(anyLong(), anyString(), anyString(), anyLong(), anyLong());
        verify(tokens, never()).consume(anyString(), anyLong());
    }

    @Test
    void 동시에_먼저_사용되어_선점에_실패하면_가족_전체를_폐기하고_거부한다() {
        stubRow(row(null, null, NOW_MS + 1000));
        when(tokens.consume(anyString(), anyLong())).thenReturn(false);

        assertThatThrownBy(() -> service.rotate(RAW))
                .isInstanceOf(InvalidRefreshTokenException.class);
        verify(tokens).revokeFamily(FAMILY, NOW_MS);
        verify(tokens, never()).insert(anyLong(), anyString(), anyString(), anyLong(), anyLong());
    }

    @Test
    void 비어_있는_토큰은_저장소를_건드리지_않고_거부한다() {
        for (String raw : new String[] {null, "", "   "}) {
            assertThatThrownBy(() -> service.rotate(raw))
                    .isInstanceOf(InvalidRefreshTokenException.class);
        }
        verify(tokens, never()).findByHashForUpdate(any());
        verifyNoWrites();
    }

    @Test
    void 로그아웃하면_토큰이_속한_가족을_폐기한다() {
        stubRow(row(null, null, NOW_MS + 1000));

        service.revoke(RAW);

        verify(tokens).revokeFamily(FAMILY, NOW_MS);
    }

    @Test
    void 없거나_빈_토큰의_로그아웃은_조용히_끝난다() {
        when(tokens.findByHash(anyString())).thenReturn(Optional.empty());

        service.revoke("unknown");
        service.revoke(null);
        service.revoke("  ");

        verify(tokens, never()).revokeFamily(anyString(), anyLong());
    }

    private void stubRow(RefreshTokenRow row) {
        when(tokens.findByHash(RefreshTokenService.hash(RAW))).thenReturn(Optional.of(row));
        when(tokens.findByHashForUpdate(RefreshTokenService.hash(RAW)))
                .thenReturn(Optional.of(row));
    }

    private static RefreshTokenRow row(Long usedMs, Long revokedMs, long expiresMs) {
        return new RefreshTokenRow(
                1,
                7,
                RefreshTokenService.hash(RAW),
                FAMILY,
                NOW_MS - 100,
                expiresMs,
                usedMs,
                revokedMs);
    }

    private void verifyNoWrites() {
        verify(tokens, never()).insert(anyLong(), anyString(), anyString(), anyLong(), anyLong());
        verify(tokens, never()).consume(anyString(), anyLong());
        verify(tokens, never()).revokeFamily(anyString(), anyLong());
    }
}
