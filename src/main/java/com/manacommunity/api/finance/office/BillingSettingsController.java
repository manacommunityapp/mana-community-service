package com.manacommunity.api.finance.office;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/finance/billing-settings")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class BillingSettingsController {

    private final BillingSettingsService settings;
    private final LateFeeService lateFees;
    private final AdvanceSetOffService advances;
    private final LoggedInUserService loggedInUserService;

    public record WaiveRequest(String reason) {
    }

    @GetMapping
    public CommunityBillingSettings get(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser office = loggedInUserService.resolve(principal);
        return settings.get(FinanceOffice.require(office));
    }

    @PutMapping
    public CommunityBillingSettings save(@RequestBody BillingSettingsService.Input input,
                                         @AuthenticationPrincipal UserPrincipal principal) {
        return settings.save(loggedInUserService.resolve(principal), input);
    }

    @GetMapping("/late-fees")
    public List<MaintenanceLateFee> lateFees(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                             @AuthenticationPrincipal UserPrincipal principal) {
        return lateFees.list(loggedInUserService.resolve(principal), from, to);
    }

    /** Raises today's late fees now instead of waiting for the daily job. */
    @PostMapping("/late-fees/assess")
    public Map<String, Object> assess(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser office = loggedInUserService.resolve(principal);
        return Map.of("raised", lateFees.assess(FinanceOffice.require(office), LocalDate.now()));
    }

    @PutMapping("/late-fees/{id}/waive")
    public MaintenanceLateFee waive(@PathVariable Long id, @RequestBody WaiveRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        return lateFees.waive(loggedInUserService.resolve(principal), id, request.reason());
    }

    @PostMapping("/apply-advances")
    public AdvanceSetOffService.Result applyAdvances(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser office = loggedInUserService.resolve(principal);
        return advances.apply(FinanceOffice.require(office));
    }
}
