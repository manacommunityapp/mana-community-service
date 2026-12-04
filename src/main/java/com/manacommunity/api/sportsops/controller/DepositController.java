package com.manacommunity.api.sportsops.controller;

import com.manacommunity.api.sportsops.entity.SportsNoShowDeposit;
import com.manacommunity.api.sportsops.service.DepositService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/sports-ops/deposits")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class DepositController {
    private final DepositService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','SPORTS_ADMIN','COMMUNITY_ADMIN','FINANCE_ADMIN')")
    public List<SportsNoShowDeposit> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listByCommunity(principal.getCommunityId());
    }

    @GetMapping("/my")
    public List<SportsNoShowDeposit> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listByUser(principal.getCommunityId(), principal.getUserId());
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','SPORTS_ADMIN','COMMUNITY_ADMIN','STAFF')")
    public SportsNoShowDeposit hold(@AuthenticationPrincipal UserPrincipal principal,
                                     @RequestBody SportsNoShowDeposit deposit) {
        deposit.setCommunityId(principal.getCommunityId());
        return service.hold(deposit);
    }

    @PutMapping("/{id}/release")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','SPORTS_ADMIN','COMMUNITY_ADMIN','FINANCE_ADMIN')")
    public SportsNoShowDeposit release(@AuthenticationPrincipal UserPrincipal principal,
                                        @PathVariable Long id,
                                        @RequestBody Map<String, String> body) {
        return service.release(principal.getCommunityId(), id, body.get("reason"));
    }

    @PutMapping("/{id}/forfeit")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','SPORTS_ADMIN','COMMUNITY_ADMIN','FINANCE_ADMIN')")
    public SportsNoShowDeposit forfeit(@AuthenticationPrincipal UserPrincipal principal,
                                        @PathVariable Long id,
                                        @RequestBody Map<String, String> body) {
        return service.forfeit(principal.getCommunityId(), id, body.get("reason"));
    }
}
