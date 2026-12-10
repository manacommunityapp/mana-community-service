package com.manacommunity.api.cfbos.statements.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * These addresses used to answer with fixed example figures that looked like a society's own accounts.
 * The real statements are under {@code /api/finance/reports}.
 */
@RestController
@RequestMapping("/api/finance/statements")
public class FinancialStatementsController {

    @GetMapping({"/balance-sheet", "/profit-and-loss", "/cash-flow"})
    @PreAuthorize("isAuthenticated()")
    public void moved() {
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Use /api/finance/reports/balance-sheet, /income-expenditure or /cash-flow.");
    }
}
