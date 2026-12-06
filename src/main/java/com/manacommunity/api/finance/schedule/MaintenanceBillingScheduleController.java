package com.manacommunity.api.finance.schedule;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/finance/maintenance/billing-schedule")
@RequiredArgsConstructor
public class MaintenanceBillingScheduleController {

    private final MaintenanceBillingScheduleService service;

    @GetMapping
    public ResponseEntity<MaintenanceBillingSchedule> get(@RequestParam(required = false) Long societyId,
                                                          @AuthenticationPrincipal UserPrincipal principal) {
        return service.find(community(principal, societyId))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping
    public MaintenanceBillingSchedule save(@RequestParam(required = false) Long societyId,
                                           @RequestBody MaintenanceBillingScheduleService.Settings settings,
                                           @AuthenticationPrincipal UserPrincipal principal) {
        return service.save(community(principal, societyId), principal.getId(), settings, LocalDate.now());
    }

    private static Long community(UserPrincipal principal, Long requested) {
        if (principal == null || !ErpTenantGuard.isCommunityStaff(principal)) {
            throw new AccessDeniedException("Community finance staff privileges required.");
        }
        return ErpTenantGuard.resolveScopedCommunityId(principal, requested);
    }
}
