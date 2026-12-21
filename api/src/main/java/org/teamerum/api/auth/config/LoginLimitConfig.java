package org.teamerum.api.auth.config;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.teamerum.api.auth.service.LoginAttemptLimiter;

@Configuration
class LoginLimitConfig {

    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_KEYS = 10_000;

    @Bean
    LoginAttemptLimiter loginAttemptLimiter(
            Clock clock, @Value("${auth.login-limit-per-minute:5}") int limitPerMinute) {
        return new LoginAttemptLimiter(clock, limitPerMinute, WINDOW_MS, MAX_KEYS);
    }
}
