package org.teamerum.api.auth.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.teamerum.api.auth.service.JwtTokenService;
import org.teamerum.api.auth.service.VerifiedToken;

class JwtAuthenticationFilterTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-1234";
    private final JwtTokenService tokens =
            new JwtTokenService(
                    SECRET,
                    "scope1090",
                    900_000,
                    Clock.fixed(Instant.parse("2026-12-21T00:00:00Z"), ZoneOffset.UTC));
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(tokens);

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 유효한_토큰이면_사용자와_권한을_인증_정보에_넣는다() throws Exception {
        var chain = run("Bearer " + tokens.issue(7, "ADMIN").value());

        var auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth).isNotNull();
        assertThat(auth.getPrincipal()).isEqualTo(new VerifiedToken(7, "ADMIN"));
        assertThat(auth.getAuthorities())
                .extracting(Object::toString)
                .containsExactly("ROLE_ADMIN");
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void Bearer_접두사는_대소문자를_구분하지_않는다() throws Exception {
        run("bearer " + tokens.issue(7, "USER").value());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
    }

    @Test
    void 헤더가_없으면_인증_정보를_넣지_않고_통과시킨다() throws Exception {
        var chain = run(null);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void 잘못된_토큰이면_인증_정보를_넣지_않고_통과시킨다() throws Exception {
        var chain = run("Bearer not-a-token");

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void Bearer가_아닌_방식은_무시한다() throws Exception {
        run("Basic dXNlcjpwYXNz");

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private MockFilterChain run(String authorization) throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/v1/me");
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        var chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        return chain;
    }
}
