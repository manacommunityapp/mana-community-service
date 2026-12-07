package com.manacommunity.api.finance.office;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Monthly billing plans, the deposit register and the dues, advance and deposit position. */
@RestController
@RequestMapping("/api/finance/automation")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class BillingAutomationController {

    private final RecurringBillingService plans;
    private final SocietyDepositService deposits;
    private final PositionReportService position;
    private final AgingReportService aging;
    private final FlatStatementService statements;
    private final DuesByHeadService duesByHead;
    private final LoggedInUserService loggedInUserService;

    public record ActiveRequest(boolean active) {
    }

    @GetMapping("/plans")
    public List<RecurringBillingPlan> plans(@AuthenticationPrincipal UserPrincipal principal) {
        return plans.list(loggedInUserService.resolve(principal));
    }

    @PostMapping("/plans")
    public ResponseEntity<RecurringBillingPlan> addPlan(@RequestBody RecurringBillingService.Input input,
                                                        @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(plans.add(loggedInUserService.resolve(principal), input));
    }

    @PutMapping("/plans/{id}")
    public RecurringBillingPlan updatePlan(@PathVariable Long id, @RequestBody RecurringBillingService.Input input,
                                           @AuthenticationPrincipal UserPrincipal principal) {
        return plans.update(loggedInUserService.resolve(principal), id, input);
    }

    @PutMapping("/plans/{id}/active")
    public RecurringBillingPlan setActive(@PathVariable Long id, @RequestBody ActiveRequest request,
                                          @AuthenticationPrincipal UserPrincipal principal) {
        return plans.setActive(loggedInUserService.resolve(principal), id, request.active());
    }

    @PostMapping("/plans/{id}/run")
    public RecurringBillingPlan runNow(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return plans.runNow(loggedInUserService.resolve(principal), id, LocalDate.now());
    }

    @GetMapping("/deposits")
    public SocietyDepositService.Register deposits(@RequestParam(required = false) SocietyDeposit.Status status,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return deposits.register(loggedInUserService.resolve(principal), status);
    }

    @PostMapping("/deposits")
    public ResponseEntity<SocietyDeposit> record(@RequestBody SocietyDepositService.Input input,
                                                 @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(deposits.record(loggedInUserService.resolve(principal), input));
    }

    @PutMapping("/deposits/{id}/refund")
    public SocietyDeposit refund(@PathVariable Long id, @RequestBody SocietyDepositService.Refund request,
                                 @AuthenticationPrincipal UserPrincipal principal) {
        return deposits.refund(loggedInUserService.resolve(principal), id, request);
    }

    /** One flat's account: bills, payments and deposits in date order, with a running balance. */
    @GetMapping("/statement")
    public FlatStatementService.Statement statement(
            @RequestParam String flat,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return statements.forFlat(loggedInUserService.resolve(principal), flat, from, to);
    }

    /** What is still owed, split by what it was charged for. */
    @GetMapping("/dues-by-head")
    public DuesByHeadService.Report duesByHead(@AuthenticationPrincipal UserPrincipal principal) {
        return duesByHead.report(loggedInUserService.resolve(principal));
    }

    /** What was collected between two dates, split by charge head. */
    @GetMapping("/collections-by-head")
    public DuesByHeadService.Report collectionsByHead(
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return duesByHead.collections(loggedInUserService.resolve(principal), from, to);
    }

    /** Unpaid bills one by one, optionally only those due in a month (yyyy-MM). */
    @GetMapping("/open-bills")
    public AgingReportService.Bills openBills(@RequestParam(required = false) String month,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        java.time.YearMonth dueIn;
        try {
            dueIn = month == null || month.isBlank() ? null : java.time.YearMonth.parse(month.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new com.manacommunity.api.exception.InvalidInputException("The month looks like 2026-12.");
        }
        return aging.openBills(loggedInUserService.resolve(principal), dueIn, LocalDate.now());
    }

    /** Defaulters: what is owed, by how late it is. */
    @GetMapping("/aging")
    public AgingReportService.Aging aging(
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate asOn,
            @RequestParam(defaultValue = "true") boolean onlyOverdue,
            @AuthenticationPrincipal UserPrincipal principal) {
        return aging.aging(loggedInUserService.resolve(principal), asOn != null ? asOn : LocalDate.now(), onlyOverdue);
    }

    @GetMapping("/position")
    public PositionReportService.Position position(@AuthenticationPrincipal UserPrincipal principal) {
        return position.position(loggedInUserService.resolve(principal));
    }
}
