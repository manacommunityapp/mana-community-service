package com.manacommunity.api.controller;

import com.manacommunity.api.dto.FeedTickerResponse;
import com.manacommunity.api.service.FeedTickerService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/posts", "/api/feed"})
@RequiredArgsConstructor
public class FeedTickerController {

    private final LoggedInUserService loggedInUserService;
    private final FeedTickerService feedTickerService;

    @GetMapping("/ticker")
    public ResponseEntity<FeedTickerResponse> getTicker(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "true") boolean includeEvents,
            @RequestParam(defaultValue = "true") boolean includeSports,
            @RequestParam(defaultValue = "true") boolean includeNotices) {
        AppUser currentUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(
                feedTickerService.getTicker(currentUser, includeEvents, includeSports, includeNotices)
        );
    }
}
