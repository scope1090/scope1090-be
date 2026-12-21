package org.teamerum.api.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class JwtTokenServiceTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-1234";
    private static final Instant T0 = Instant.parse("2026-12-21T00:00:00Z");
    private static final long TTL_MS = 900_000;

    @Test
    void 발급한_토큰을_검증하면_사용자와_역할이_나온다() {
        var token = service(SECRET, "scope1090", T0).issue(42, "USER");

        var verified = service(SECRET, "scope1090", T0).verify(token.value());

        assertThat(verified.userId()).isEqualTo(42);
        assertThat(verified.role()).isEqualTo("USER");
        assertThat(token.expiresInSec()).isEqualTo(900);
    }

    @Test
    void 만료_시각까지는_유효하고_지나면_거부한다() {
        var token = service(SECRET, "scope1090", T0).issue(1, "USER").value();

        var atExpiry = service(SECRET, "scope1090", T0.plusMillis(TTL_MS));
        var afterExpiry = service(SECRET, "scope1090", T0.plusMillis(TTL_MS + 1000));

        assertThat(atExpiry.verify(token).userId()).isEqualTo(1);
        assertThatThrownBy(() -> afterExpiry.verify(token))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void 본문을_바꾼_토큰은_거부한다() {
        var token = service(SECRET, "scope1090", T0).issue(1, "USER").value();
        String[] parts = token.split("\\.");
        String payload =
                new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String forged =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                                payload.replace("USER", "ADMIN").getBytes(StandardCharsets.UTF_8));

        var service = service(SECRET, "scope1090", T0);

        assertThat(payload).contains("USER");
        assertThatThrownBy(() -> service.verify(parts[0] + "." + forged + "." + parts[2]))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void 서명을_바꾼_토큰은_거부한다() {
        var token = service(SECRET, "scope1090", T0).issue(1, "USER").value();
        int signatureStart = token.lastIndexOf('.') + 1;
        String broken =
                token.substring(0, signatureStart)
                        + (token.charAt(signatureStart) == 'A' ? 'B' : 'A')
                        + token.substring(signatureStart + 1);

        assertThatThrownBy(() -> service(SECRET, "scope1090", T0).verify(broken))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void 다른_비밀키로_서명한_토큰은_거부한다() {
        var token =
                service("other-secret-other-secret-other-secret-99", "scope1090", T0)
                        .issue(1, "USER")
                        .value();

        assertThatThrownBy(() -> service(SECRET, "scope1090", T0).verify(token))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void 발급자가_다른_토큰은_거부한다() {
        var token = service(SECRET, "someone-else", T0).issue(1, "USER").value();

        assertThatThrownBy(() -> service(SECRET, "scope1090", T0).verify(token))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void 토큰_형식이_아닌_값은_거부한다() {
        var service = service(SECRET, "scope1090", T0);

        assertThatThrownBy(() -> service.verify("garbage"))
                .isInstanceOf(InvalidTokenException.class);
        assertThatThrownBy(() -> service.verify("")).isInstanceOf(InvalidTokenException.class);
        assertThatThrownBy(() -> service.verify(null)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void 비밀키가_비어_있거나_짧으면_생성_시점에_실패한다() {
        assertThatThrownBy(() -> service("", "scope1090", T0))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service(null, "scope1090", T0))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service("short", "scope1090", T0))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 비밀키_오류_메시지에_비밀키_값이_들어가지_않는다() {
        assertThatThrownBy(() -> service("short", "scope1090", T0))
                .hasMessageNotContaining("short");
    }

    private static JwtTokenService service(String secret, String issuer, Instant now) {
        return new JwtTokenService(secret, issuer, TTL_MS, Clock.fixed(now, ZoneOffset.UTC));
    }
}
