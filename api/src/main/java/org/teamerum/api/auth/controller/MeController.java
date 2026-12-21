package org.teamerum.api.auth.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.auth.service.UserInfo;
import org.teamerum.api.auth.service.UserService;
import org.teamerum.api.auth.service.VerifiedToken;

@RestController
class MeController {

    private final UserService userService;

    MeController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/api/v1/me")
    UserInfo me(@AuthenticationPrincipal VerifiedToken principal) {
        return userService.info(principal.userId());
    }
}
