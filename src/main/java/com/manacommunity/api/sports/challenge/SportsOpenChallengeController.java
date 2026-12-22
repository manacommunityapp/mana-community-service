package com.manacommunity.api.sports.challenge;

import com.manacommunity.api.sports.challenge.SportsOpenChallengeService.ChallengeView;
import com.manacommunity.api.sports.challenge.SportsOpenChallengeService.CreateRequest;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/sports/challenges")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class SportsOpenChallengeController {

    private final SportsOpenChallengeService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public List<ChallengeView> list(@RequestParam(required = false) String sport, @AuthenticationPrincipal UserPrincipal principal) {
        return service.list(loggedInUserService.resolve(principal), sport);
    }

    @PostMapping
    public ResponseEntity<ChallengeView> create(@RequestBody CreateRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(loggedInUserService.resolve(principal), request));
    }

    @PostMapping("/{id}/accept")
    public ChallengeView accept(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.accept(loggedInUserService.resolve(principal), id);
    }

    @PostMapping("/{id}/cancel")
    public ChallengeView cancel(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.cancel(loggedInUserService.resolve(principal), id);
    }
}
