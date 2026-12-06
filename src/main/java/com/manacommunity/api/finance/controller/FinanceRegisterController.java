package com.manacommunity.api.finance.controller;

import com.manacommunity.api.finance.service.FinanceRegisterService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/finance/registers")
@RequiredArgsConstructor
public class FinanceRegisterController {

    private final FinanceRegisterService service;

    @GetMapping("/day-book")
    public FinanceRegisterService.DayBook dayBook(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return service.dayBook(community(principal), from, to);
    }

    @GetMapping("/collections")
    public FinanceRegisterService.Collections collections(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return service.collections(community(principal), from, to);
    }

    @GetMapping("/advances")
    public FinanceRegisterService.Advances advances(@AuthenticationPrincipal UserPrincipal principal) {
        return service.advances(community(principal));
    }

    private static Long community(UserPrincipal principal) {
        if (principal == null || !ErpTenantGuard.isCommunityStaff(principal)) {
            throw new AccessDeniedException("Community finance staff privileges required.");
        }
        return ErpTenantGuard.resolveScopedCommunityId(principal, null);
    }
}
