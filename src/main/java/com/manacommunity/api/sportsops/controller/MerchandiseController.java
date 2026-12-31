package com.manacommunity.api.sportsops.controller;

import com.manacommunity.api.sportsops.entity.MerchandiseOrder;
import com.manacommunity.api.sportsops.entity.TournamentMerchandise;
import com.manacommunity.api.sportsops.service.MerchandiseService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/sports-ops/merchandise")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class MerchandiseController {
    private final MerchandiseService service;

    @GetMapping
    public List<TournamentMerchandise> getItems(@RequestParam(required = false) Long tournamentId,
                                                @AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        if (tournamentId == null) {
            return service.getAvailableForCommunity(actor.getCommunityId());
        }
        return service.getItems(actor.getCommunityId(), tournamentId);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','STAFF','FACILITY_MANAGER','SPORTS_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<TournamentMerchandise> addItem(
            @RequestBody TournamentMerchandise item,
            @AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        item.setCommunityId(actor.getCommunityId());
        return ResponseEntity.status(201).body(service.addItem(item));
    }

    @PostMapping("/{id}/order")
    public ResponseEntity<MerchandiseOrder> placeOrder(
            @PathVariable Long id,
            @RequestBody Map<String, Integer> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        int qty = body.getOrDefault("quantity", 1);
        return ResponseEntity.status(201).body(
            service.placeOrder(id, actor.getUserId(), actor.getCommunityId(), qty));
    }

    @GetMapping("/my-orders")
    public List<MerchandiseOrder> myOrders(@AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        return service.getOrdersForUser(actor.getUserId());
    }

    private UserPrincipal requirePrincipal(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required");
        }
        return principal;
    }
}
