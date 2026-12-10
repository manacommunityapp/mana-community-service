package com.manacommunity.api.finance.budget;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/finance/budget-variance")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class BudgetVarianceController {

    private final BudgetVarianceService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public BudgetVarianceService.Report report(@RequestParam(required = false) String year,
                                               @AuthenticationPrincipal UserPrincipal principal) {
        return service.report(loggedInUserService.resolve(principal), year);
    }
}
