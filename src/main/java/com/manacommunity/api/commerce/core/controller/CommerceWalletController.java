package com.manacommunity.api.commerce.core.controller;

import com.manacommunity.api.commerce.core.dto.CommerceWalletDto;
import com.manacommunity.api.commerce.core.service.CommerceWalletService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/commerce/wallet")
@RequiredArgsConstructor
public class CommerceWalletController {

    public record WalletDebitRequest(@NotNull @DecimalMin("0.01") BigDecimal amount,
                                     @NotBlank @Size(max = 120) String referenceId,
                                     @NotBlank @Size(max = 300) String description) {}

    private final CommerceWalletService walletService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ResponseEntity<CommerceWalletDto> getWallet(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(walletService.getOrCreateWallet(user));
    }

    @PostMapping("/topup")
    public ResponseEntity<?> topUp(@AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "Wallet top-ups are unavailable until verified payment settlement is configured");
    }

    @PostMapping("/debit")
    public ResponseEntity<CommerceWalletDto> debit(
            @Valid @RequestBody WalletDebitRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(walletService.debit(user, body.amount(), body.referenceId().trim(), body.description().trim()));
    }
}
