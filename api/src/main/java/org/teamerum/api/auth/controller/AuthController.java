package org.teamerum.api.auth.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.auth.service.AccessToken;
import org.teamerum.api.auth.service.LoginService;
import org.teamerum.api.auth.service.SignupService;
import org.teamerum.api.auth.service.UserInfo;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final SignupService signupService;
    private final LoginService loginService;

    AuthController(SignupService signupService, LoginService loginService) {
        this.signupService = signupService;
        this.loginService = loginService;
    }

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    UserInfo signup(@RequestBody SignupRequest request) {
        return signupService.signup(request.email(), request.password(), request.displayName());
    }

    @PostMapping("/login")
    LoginResponse login(@RequestBody LoginRequest request) {
        AccessToken token = loginService.login(request.email(), request.password());
        return new LoginResponse(token.value(), token.expiresInSec());
    }

    record LoginRequest(String email, String password) {}

    record LoginResponse(String accessToken, long expiresIn) {}

    record SignupRequest(String email, String password, String displayName) {}
}
