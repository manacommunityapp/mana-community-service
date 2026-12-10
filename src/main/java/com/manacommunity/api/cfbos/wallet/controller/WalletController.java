package com.manacommunity.api.cfbos.wallet.controller;

import com.manacommunity.api.cfbos.wallet.dto.*;
import com.manacommunity.api.cfbos.wallet.entity.SecurityDeposit;
import com.manacommunity.api.cfbos.wallet.service.WalletService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Resident wallets and security deposits for finance staff. Neither record names a society, so every call
 * checks that the resident it concerns belongs to the signed-in user's own.
 */
@RestController
@RequestMapping("/api/cfbos/wallets")
@RequiredArgsConstructor
public class WalletController {

    private final WalletService walletService;
    private final LoggedInUserService loggedInUserService;
    private final AppUserRepository userRepository;
    private final CommunityMembershipService membershipService;

    @GetMapping("/resident/{residentId}")
    @PreAuthorize("hasAuthority('View Finance') or hasAuthority('Manage Finance') or hasAuthority('Admin')")
    public ResponseEntity<WalletDto> getWallet(@PathVariable Long residentId,
                                               @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnSocietyResident(residentId, principal);
        return ResponseEntity.ok(walletService.getWallet(residentId));
    }

    @PostMapping("/topup")
    @PreAuthorize("hasAuthority('Manage Finance') or hasAuthority('Admin')")
    public ResponseEntity<WalletTransactionDto> topup(@RequestBody TopupWalletRequest request,
                                                      @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnSocietyResident(request.getResidentId(), principal);
        return ResponseEntity.ok(walletService.topupWallet(request));
    }

    @GetMapping("/resident/{residentId}/passbook")
    @PreAuthorize("hasAuthority('View Finance') or hasAuthority('Manage Finance') or hasAuthority('Admin')")
    public ResponseEntity<List<WalletTransactionDto>> getPassbook(@PathVariable Long residentId,
                                                                  @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnSocietyResident(residentId, principal);
        return ResponseEntity.ok(walletService.getPassbook(residentId));
    }

    @GetMapping("/resident/{residentId}/deposits")
    @PreAuthorize("hasAuthority('View Finance') or hasAuthority('Manage Finance') or hasAuthority('Admin')")
    public ResponseEntity<List<SecurityDeposit>> getDeposits(@PathVariable Long residentId,
                                                             @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnSocietyResident(residentId, principal);
        return ResponseEntity.ok(walletService.getSecurityDeposits(residentId));
    }

    @PostMapping("/deposits")
    @PreAuthorize("hasAuthority('Manage Finance') or hasAuthority('Admin')")
    public ResponseEntity<SecurityDeposit> createDeposit(@RequestBody SecurityDeposit deposit,
                                                         @AuthenticationPrincipal UserPrincipal principal) {
        AppUser staff = requireOwnSocietyResident(deposit.getResidentId(), principal);
        if (deposit.getAmount() == null || deposit.getAmount().signum() <= 0) {
            throw new InvalidInputException("The deposit must be more than zero.");
        }
        // Only what describes a new deposit is taken from the request, so an existing record cannot be overwritten.
        return ResponseEntity.ok(walletService.saveSecurityDeposit(SecurityDeposit.builder()
                .residentId(deposit.getResidentId())
                .propertyId(deposit.getPropertyId())
                .depositType(deposit.getDepositType())
                .amount(deposit.getAmount())
                .depositDate(deposit.getDepositDate())
                .createdBy(staff.getId())
                .build()));
    }

    /** Returns the signed-in user, or answers "not found" for anyone outside their society. */
    private AppUser requireOwnSocietyResident(Long residentId, UserPrincipal principal) {
        AppUser staff = loggedInUserService.resolve(principal);
        AppUser resident = residentId == null ? null : userRepository.findById(residentId).orElse(null);
        if (resident == null || !sameSociety(staff, resident)) {
            throw new ResourceNotFoundException("Resident not found");
        }
        return staff;
    }

    private boolean sameSociety(AppUser staff, AppUser resident) {
        if (staff.hasRole("SUPER_ADMIN")) {
            return true;
        }
        if (staff.getCommunity() == null) {
            return false;
        }
        Long society = staff.getCommunity().getId();
        if (resident.getCommunity() != null && society.equals(resident.getCommunity().getId())) {
            return true;
        }
        // Someone with homes in several societies counts for each of them. A platform administrator is
        // "authorized" everywhere, which is not the same as living there.
        return !resident.hasRole("SUPER_ADMIN") && membershipService.isUserAuthorizedForCommunity(resident.getId(), society);
    }
}
