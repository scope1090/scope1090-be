package org.teamerum.api.auth.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.auth.service.AuthTokens;
import org.teamerum.api.auth.service.LoginAttemptLimiter;
import org.teamerum.api.auth.service.LoginRateLimitedException;
import org.teamerum.api.auth.service.LoginService;
import org.teamerum.api.auth.service.RefreshService;
import org.teamerum.api.auth.service.SignupService;
import org.teamerum.api.auth.service.UserInfo;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final SignupService signupService;
    private final LoginService loginService;
    private final RefreshService refreshService;
    private final LoginAttemptLimiter loginLimiter;

    AuthController(
            SignupService signupService,
            LoginService loginService,
            RefreshService refreshService,
            LoginAttemptLimiter loginLimiter) {
        this.signupService = signupService;
        this.loginService = loginService;
        this.refreshService = refreshService;
        this.loginLimiter = loginLimiter;
    }

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    UserInfo signup(@RequestBody SignupRequest request) {
        return signupService.signup(request.email(), request.password(), request.displayName());
    }

    @PostMapping("/login")
    TokenResponse login(@RequestBody LoginRequest request, HttpServletRequest http) {
        if (!loginLimiter.tryAttempt(http.getRemoteAddr(), request.email())) {
            throw new LoginRateLimitedException();
        }
        return TokenResponse.of(loginService.login(request.email(), request.password()));
    }

    @PostMapping("/refresh")
    TokenResponse refresh(@RequestBody RefreshRequest request) {
        return TokenResponse.of(refreshService.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@RequestBody RefreshRequest request) {
        refreshService.logout(request.refreshToken());
    }

    record LoginRequest(String email, String password) {}

    record RefreshRequest(String refreshToken) {}

    record TokenResponse(String accessToken, String refreshToken, long expiresIn) {

        static TokenResponse of(AuthTokens tokens) {
            return new TokenResponse(
                    tokens.accessToken(), tokens.refreshToken(), tokens.expiresInSec());
        }
    }

    record SignupRequest(String email, String password, String displayName) {}
}
