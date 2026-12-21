package org.teamerum.api.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class JwtSecretStartupTest {

    private static final String VALID_SECRET = "startup-test-secret-startup-test-secret-12";

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withBean(Clock.class, Clock::systemUTC)
                    .withUserConfiguration(JwtTokenService.class);

    @Test
    void 비밀키가_비어_있으면_기동에_실패한다() {
        runner.withPropertyValues("auth.jwt-secret=")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void 비밀키가_32바이트_미만이면_기동에_실패하고_메시지에_비밀키가_없다() {
        runner.withPropertyValues("auth.jwt-secret=short-secret")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasMessageNotContaining("short-secret")
                            .rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageNotContaining("short-secret");
                });
    }

    @Test
    void 비밀키가_32바이트_이상이면_기동한다() {
        runner.withPropertyValues("auth.jwt-secret=" + VALID_SECRET)
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void 테스트_설정의_비밀키로_기동한다() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> assertThat(context).hasNotFailed());
    }
}
