package com.manacommunity.api.food.controller;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.food.service.FoodPaymentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/api/food/payments")
@RequiredArgsConstructor
public class FoodPaymentController {

    public record WalletCreditRequest(@NotNull @Positive Long userId,
                                      @NotNull @DecimalMin("0.01") BigDecimal amount,
                                      @NotBlank @Size(max = 50) String referenceType,
                                      @NotNull @Positive Long referenceId,
                                      @NotBlank @Size(max = 400) String reason) {}

    private final FoodPaymentService paymentService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    @PreAuthorize("hasAuthority('View Food Payments')")
    public ResponseEntity<?> getMyPayments(@AuthenticationPrincipal UserPrincipal principal,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(paymentService.getMyPayments(communityId, user.getId(), boundedPage(page, size)));
    }

    @GetMapping("/wallet")
    @PreAuthorize("hasAuthority('View Food Payments')")
    public ResponseEntity<?> getWallet(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(paymentService.getWallet(communityId, user.getId()));
    }

    @PostMapping("/wallet/credit")
    @PreAuthorize("hasAuthority('Manage Food Payments')")
    public ResponseEntity<?> credit(@AuthenticationPrincipal UserPrincipal principal,
                                    @Valid @RequestBody WalletCreditRequest request) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(paymentService.credit(communityId, request.userId(), request.amount(),
                request.referenceType().trim(), request.referenceId(), request.reason().trim()));
    }

    @GetMapping("/wallet/transactions")
    @PreAuthorize("hasAuthority('View Food Payments')")
    public ResponseEntity<?> getTransactions(@AuthenticationPrincipal UserPrincipal principal,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(paymentService.getTransactions(communityId, user.getId(), boundedPage(page, size)));
    }

    private static PageRequest boundedPage(int page, int size) {
        if (page < 0 || size < 1) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "page must be non-negative and size must be positive");
        return PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "createdAt"));
    }
}
