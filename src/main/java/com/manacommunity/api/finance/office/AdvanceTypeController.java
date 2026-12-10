package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.wallet.entity.CommunityResidentWallet;
import com.manacommunity.api.finance.wallet.repository.CommunityResidentWalletRepository;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/** A resident's advance, split into what is kept for maintenance and what is general. */
@RestController
@RequestMapping("/api/finance/advances")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class AdvanceTypeController {

    private final CommunityWalletService wallet;
    private final CommunityResidentWalletRepository wallets;
    private final AppUserRepository users;
    private final LoggedInUserService loggedInUserService;

    public record Advance(Long residentId, String name, String flat, BigDecimal total, BigDecimal maintenance,
                          BigDecimal general) {
    }

    public record Mark(BigDecimal maintenanceAmount) {
    }

    @GetMapping("/mine")
    public Advance mine(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return view(wallet.getOrCreateWallet(user.getId(), FinanceOffice.communityOf(user)), user);
    }

    @PostMapping("/mine/mark")
    public Advance markMine(@RequestBody Mark mark, @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return keep(user, FinanceOffice.communityOf(user), mark);
    }

    @GetMapping
    public List<Advance> all(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = FinanceOffice.require(loggedInUserService.resolve(principal));
        return wallets.findByCommunityIdAndBalanceGreaterThanOrderByBalanceDesc(communityId, BigDecimal.ZERO).stream()
                .map(w -> view(w, users.findById(w.getResidentId()).orElse(null)))
                .toList();
    }

    @PostMapping("/{residentId}/mark")
    public Advance mark(@PathVariable Long residentId, @RequestBody Mark mark,
                        @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = FinanceOffice.require(loggedInUserService.resolve(principal));
        AppUser resident = users.findById(residentId)
                .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Resident", residentId));
        return keep(resident, communityId, mark);
    }

    private Advance keep(AppUser resident, Long communityId, Mark mark) {
        try {
            return view(wallet.keepForMaintenance(resident.getId(), communityId, mark.maintenanceAmount()), resident);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException(e.getMessage());
        }
    }

    private static Advance view(CommunityResidentWallet w, AppUser resident) {
        return new Advance(w.getResidentId(), resident == null ? null : resident.getName(),
                resident == null ? null : resident.getFlatNo(), w.getBalance(), w.maintenanceAdvance(),
                w.generalAdvance());
    }
}
