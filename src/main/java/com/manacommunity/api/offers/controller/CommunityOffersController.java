package com.manacommunity.api.offers.controller;

import com.manacommunity.api.offers.service.CommunityOffersService;
import com.manacommunity.api.offers.service.CommunityOffersService.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

/** Local business deals for the caller's own society. */
@RestController
@RequestMapping("/api/offers")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class CommunityOffersController {

    private final CommunityOffersService service;
    private final LoggedInUserService loggedInUserService;

    public record CouponQuestion(String code, BigDecimal orderAmount) {
    }

    public record CodeShown(String redemptionCode, String qrPayload) {
    }

    @GetMapping("/categories")
    public List<Category> categories(@AuthenticationPrincipal UserPrincipal p) {
        return service.categories(user(p));
    }

    @GetMapping
    public List<Offer> offers(@AuthenticationPrincipal UserPrincipal p) {
        return service.offers(user(p));
    }

    @PostMapping("/{offerId}/claim")
    public Claim claim(@PathVariable Long offerId, @AuthenticationPrincipal UserPrincipal p) {
        return service.claim(user(p), offerId);
    }

    @GetMapping("/my-claims")
    public List<Claim> myClaims(@AuthenticationPrincipal UserPrincipal p) {
        return service.myClaims(user(p));
    }

    @PostMapping("/claims/{claimId}/redeem")
    public Claim redeem(@PathVariable Long claimId, @AuthenticationPrincipal UserPrincipal p) {
        return service.redeem(user(p), claimId);
    }

    @PostMapping("/deals/qr/verify")
    public VoucherCheck check(@RequestBody CodeShown shown, @AuthenticationPrincipal UserPrincipal p) {
        return service.checkVoucher(user(p), shown.redemptionCode() != null ? shown.redemptionCode() : shown.qrPayload());
    }

    @GetMapping("/demand")
    public List<Pool> pools(@AuthenticationPrincipal UserPrincipal p) {
        return service.pools(user(p));
    }

    @PostMapping("/demand")
    public Pool startPool(@RequestBody PoolInput input, @AuthenticationPrincipal UserPrincipal p) {
        return service.startPool(user(p), input);
    }

    @PostMapping("/demand/{poolId}/join")
    public Pool join(@PathVariable Long poolId, @AuthenticationPrincipal UserPrincipal p) {
        return service.toggleSupport(user(p), poolId);
    }

    @GetMapping("/businesses")
    public List<Business> businesses(@AuthenticationPrincipal UserPrincipal p) {
        return service.businesses(user(p));
    }

    @GetMapping("/businesses/{id}")
    public Business business(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal p) {
        return service.business(user(p), id);
    }

    @GetMapping("/coupons")
    public List<Coupon> coupons(@AuthenticationPrincipal UserPrincipal p) {
        return service.coupons(user(p));
    }

    @PostMapping("/coupons/validate")
    public CouponCheck checkCoupon(@RequestBody CouponQuestion question, @AuthenticationPrincipal UserPrincipal p) {
        return service.checkCoupon(user(p), question.code(), question.orderAmount());
    }

    // ── Office ───────────────────────────────────────────────────────────

    @PostMapping("/manage/businesses")
    public Business addBusiness(@RequestBody BusinessInput input, @AuthenticationPrincipal UserPrincipal p) {
        return service.addBusiness(user(p), input);
    }

    @DeleteMapping("/manage/businesses/{id}")
    public ResponseEntity<Void> removeBusiness(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal p) {
        service.removeBusiness(user(p), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/manage/offers")
    public Offer addOffer(@RequestBody OfferInput input, @AuthenticationPrincipal UserPrincipal p) {
        return service.addOffer(user(p), input);
    }

    @DeleteMapping("/manage/offers/{id}")
    public ResponseEntity<Void> removeOffer(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal p) {
        service.removeOffer(user(p), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/manage/coupons")
    public Coupon addCoupon(@RequestBody CouponInput input, @AuthenticationPrincipal UserPrincipal p) {
        return service.addCoupon(user(p), input);
    }

    @DeleteMapping("/manage/coupons/{id}")
    public ResponseEntity<Void> removeCoupon(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal p) {
        service.removeCoupon(user(p), id);
        return ResponseEntity.noContent().build();
    }

    /** Calculates society-scoped business payout batches using the locked platform commission rule. */
    @GetMapping("/settlements")
    public List<SettlementBatchView> settlements(@AuthenticationPrincipal UserPrincipal p) {
        return service.settlements(user(p));
    }

    /** Pilot commercial configuration: society SaaS + flat commissions, promoted-listing tiers disabled. */
    @GetMapping("/commercial-policy")
    public CommercialPolicyView commercialPolicy() {
        return service.commercialPolicy();
    }

    private AppUser user(UserPrincipal principal) {
        return loggedInUserService.resolve(principal);
    }
}
