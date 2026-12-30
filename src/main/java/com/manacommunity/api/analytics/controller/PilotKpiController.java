package com.manacommunity.api.analytics.controller;

import com.manacommunity.api.analytics.dto.PilotKpisResponse;
import com.manacommunity.api.analytics.service.PilotKpiService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/admin/analytics")
@RequiredArgsConstructor
public class PilotKpiController {

    private final PilotKpiService pilotKpiService;

    @GetMapping("/pilot-kpis")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN') or hasAuthority('MANAGE_COMMUNITY_SETTINGS')")
    public ResponseEntity<PilotKpisResponse> getPilotKpis(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Double gatewayMdrRate,
            @RequestParam(required = false) Double perTxnFixedCost,
            @RequestParam(required = false) Double moduleHostingAllocation,
            @AuthenticationPrincipal UserPrincipal principal) {

        boolean isSuperAdmin = principal.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_SUPER_ADMIN"));

        Long targetCommunityId = communityId;
        if (targetCommunityId == null) {
            targetCommunityId = principal.getCommunityId();
        }
        if (targetCommunityId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a community to see its pilot figures");
        }

        if (!isSuperAdmin && !targetCommunityId.equals(principal.getCommunityId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Access denied: communityId does not match authenticated user's community");
        }

        LocalDate resolvedTo = to != null ? to : LocalDate.now();
        LocalDate resolvedFrom = from != null ? from : resolvedTo.minusDays(29);
        if (resolvedFrom.isAfter(resolvedTo)) {
            return ResponseEntity.badRequest().build();
        }

        return ResponseEntity.ok(pilotKpiService.getPilotKpis(
                targetCommunityId, resolvedFrom, resolvedTo, gatewayMdrRate, perTxnFixedCost, moduleHostingAllocation));
    }
}
