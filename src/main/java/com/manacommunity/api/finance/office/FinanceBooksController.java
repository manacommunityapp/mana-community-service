package com.manacommunity.api.finance.office;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/** The society's fixed deposit register and petty cash book. */
@RestController
@RequestMapping("/api/finance/books")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class FinanceBooksController {

    private final FixedDepositService deposits;
    private final PettyCashService pettyCash;
    private final LoggedInUserService loggedInUserService;

    public record CloseRequest(String closedOn, BigDecimal received) {
    }

    public record VoidRequest(String reason) {
    }

    @GetMapping("/fixed-deposits")
    public FixedDepositService.Summary fixedDeposits(@AuthenticationPrincipal UserPrincipal principal) {
        return deposits.summary(loggedInUserService.resolve(principal), LocalDate.now());
    }

    @PostMapping("/fixed-deposits")
    public ResponseEntity<FixedDeposit> addDeposit(@RequestBody FixedDepositService.Input input,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(deposits.add(loggedInUserService.resolve(principal), input));
    }

    @PutMapping("/fixed-deposits/{id}/close")
    public FixedDeposit closeDeposit(@PathVariable Long id, @RequestBody CloseRequest request,
                                     @AuthenticationPrincipal UserPrincipal principal) {
        return deposits.close(loggedInUserService.resolve(principal), id, request.closedOn(), request.received());
    }

    @GetMapping("/petty-cash")
    public PettyCashService.Book pettyCash(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           @AuthenticationPrincipal UserPrincipal principal) {
        return pettyCash.book(loggedInUserService.resolve(principal), from, to);
    }

    @PostMapping("/petty-cash")
    public ResponseEntity<PettyCashEntry> addPettyCash(@RequestBody PettyCashService.Input input,
                                                       @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(pettyCash.add(loggedInUserService.resolve(principal), input, LocalDate.now()));
    }

    @PutMapping("/petty-cash/{id}/void")
    public PettyCashEntry voidPettyCash(@PathVariable Long id, @RequestBody VoidRequest request,
                                        @AuthenticationPrincipal UserPrincipal principal) {
        return pettyCash.voidEntry(loggedInUserService.resolve(principal), id, request.reason());
    }
}
