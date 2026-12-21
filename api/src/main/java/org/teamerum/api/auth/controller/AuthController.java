package org.teamerum.api.auth.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.auth.service.SignupService;
import org.teamerum.api.auth.service.UserInfo;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final SignupService signupService;

    AuthController(SignupService signupService) {
        this.signupService = signupService;
    }

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    UserInfo signup(@RequestBody SignupRequest request) {
        return signupService.signup(request.email(), request.password(), request.displayName());
    }

    record SignupRequest(String email, String password, String displayName) {}
}
