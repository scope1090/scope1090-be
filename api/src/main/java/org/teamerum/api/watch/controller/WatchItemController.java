package org.teamerum.api.watch.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.teamerum.api.auth.service.VerifiedToken;
import org.teamerum.api.watch.service.WatchItem;
import org.teamerum.api.watch.service.WatchItemPage;
import org.teamerum.api.watch.service.WatchItemService;

@RestController
class WatchItemController {

    private final WatchItemService service;

    WatchItemController(WatchItemService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/watch-items")
    @ResponseStatus(HttpStatus.CREATED)
    WatchItem add(
            @AuthenticationPrincipal VerifiedToken principal, @RequestBody AddRequest request) {
        return service.add(principal.userId(), request.icao24(), request.memo());
    }

    @GetMapping("/api/v1/watch-items")
    WatchItemPage list(
            @AuthenticationPrincipal VerifiedToken principal,
            @RequestParam(name = "mine", defaultValue = "false") boolean mine,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "offset", required = false) Integer offset) {
        return service.list(principal.userId(), mine, limit, offset);
    }

    @GetMapping("/api/v1/watch-items/{id}")
    WatchItem get(@AuthenticationPrincipal VerifiedToken principal, @PathVariable("id") long id) {
        return service.get(principal.userId(), id);
    }

    @PatchMapping("/api/v1/watch-items/{id}")
    WatchItem update(
            @AuthenticationPrincipal VerifiedToken principal,
            @PathVariable("id") long id,
            @RequestBody UpdateRequest request) {
        return service.updateMemo(principal.userId(), id, request.memo());
    }

    @DeleteMapping("/api/v1/watch-items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal VerifiedToken principal, @PathVariable("id") long id) {
        service.delete(principal.userId(), id);
    }

    record AddRequest(String icao24, String memo) {}

    record UpdateRequest(String memo) {}
}
