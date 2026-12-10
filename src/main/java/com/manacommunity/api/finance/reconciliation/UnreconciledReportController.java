package com.manacommunity.api.finance.reconciliation;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/finance/unreconciled")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class UnreconciledReportController {

    private final UnreconciledReportService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public UnreconciledReportService.Report report(@AuthenticationPrincipal UserPrincipal principal) {
        return service.report(loggedInUserService.resolve(principal), LocalDate.now());
    }
}
