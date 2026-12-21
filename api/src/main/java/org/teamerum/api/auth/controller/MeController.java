package org.teamerum.api.auth.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.auth.service.LoginAttemptLimiter;
import org.teamerum.api.auth.service.LoginRateLimitedException;
import org.teamerum.api.auth.service.UserInfo;
import org.teamerum.api.auth.service.UserService;
import org.teamerum.api.auth.service.VerifiedToken;

@RestController
class MeController {

    private final UserService userService;
    private final LoginAttemptLimiter loginLimiter;

    MeController(UserService userService, LoginAttemptLimiter loginLimiter) {
        this.userService = userService;
        this.loginLimiter = loginLimiter;
    }

    @GetMapping("/api/v1/me")
    UserInfo me(@AuthenticationPrincipal VerifiedToken principal) {
        return userService.info(principal.userId());
    }

    @PatchMapping("/api/v1/me")
    UserInfo update(
            @AuthenticationPrincipal VerifiedToken principal,
            @RequestBody UpdateMeRequest request) {
        return userService.updateDisplayName(principal.userId(), request.displayName());
    }

    @DeleteMapping("/api/v1/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(
            @AuthenticationPrincipal VerifiedToken principal,
            @RequestBody WithdrawRequest request,
            HttpServletRequest http) {
        UserInfo user = userService.info(principal.userId());
        if (!loginLimiter.tryAttempt(http.getRemoteAddr(), user.email())) {
            throw new LoginRateLimitedException();
        }
        userService.withdraw(principal.userId(), request.password());
    }

    record UpdateMeRequest(String displayName) {}

    record WithdrawRequest(String password) {}
}
