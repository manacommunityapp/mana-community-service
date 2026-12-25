package com.manacommunity.api.cfbos.wallet.controller;

import com.manacommunity.api.cfbos.wallet.entity.ManaPayTopup;
import com.manacommunity.api.cfbos.wallet.service.ManaPayTopupService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

/** The signed-in resident's own Mana Pay wallet: balance, recent entries, and adding money. */
@RestController
@RequestMapping("/api/v1/mana-pay")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ManaPayWalletController {

    private final ManaPayTopupService topups;
    private final LoggedInUserService loggedInUserService;

    public record TopupRequest(BigDecimal amount) {
    }

    public record TopupView(Long id, BigDecimal amount, String status) {
        static TopupView of(ManaPayTopup t) {
            return new TopupView(t.getId(), t.getAmount(), t.getStatus().name());
        }
    }

    @GetMapping("/wallet")
    public ManaPayTopupService.WalletView wallet(@AuthenticationPrincipal UserPrincipal principal) {
        return topups.myWallet(loggedInUserService.resolve(principal));
    }

    /** Creates a top-up to pay with the shared checkout: referenceType MANA_PAY_TOPUP, referenceId = id. */
    @PostMapping("/topups")
    public TopupView create(@RequestBody TopupRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return TopupView.of(topups.create(loggedInUserService.resolve(principal), request.amount()));
    }
}
