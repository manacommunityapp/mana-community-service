package com.manacommunity.api.offers.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * Route contract for offers is reserved until offer, claim and settlement persistence
 * and transaction processing are available. These routes must not report fake success.
 */
@RestController
@RequestMapping("/api/offers")
public class CommunityOffersController {

    @GetMapping("/categories")
    public ResponseEntity<List<Map<String, Object>>> getCategories(@RequestParam(required = false) Long communityId) {
        return ResponseEntity.ok(List.of(
                Map.of("id", "FOOD", "label", "Food & Grocery"),
                Map.of("id", "SERVICES", "label", "Services"),
                Map.of("id", "RETAIL", "label", "Retail"),
                Map.of("id", "FITNESS", "label", "Fitness & Wellness"),
                Map.of("id", "EDUCATION", "label", "Education")));
    }

    @GetMapping public ResponseEntity<?> getOffers(@RequestParam(required = false) Long communityId, @RequestParam(required = false) String category) { throw unavailable(); }
    @PostMapping("/{offerId}/claim") public ResponseEntity<?> claimOffer(@PathVariable Long offerId) { throw unavailable(); }
    @GetMapping("/my-claims") public ResponseEntity<?> myClaims(@RequestParam(required = false) Long userId) { throw unavailable(); }
    @PostMapping("/claims/{claimId}/redeem") public ResponseEntity<?> redeemClaim(@PathVariable Long claimId, @RequestBody(required = false) Object request) { throw unavailable(); }
    @GetMapping("/demand") public ResponseEntity<?> getDemandPools(@RequestParam(required = false) Long communityId) { throw unavailable(); }
    @PostMapping("/demand") public ResponseEntity<?> createDemandPool(@RequestBody(required = false) Object request) { throw unavailable(); }
    @PostMapping("/demand/{poolId}/join") public ResponseEntity<?> joinDemandPool(@PathVariable Long poolId) { throw unavailable(); }
    @GetMapping("/businesses") public ResponseEntity<?> getBusinesses(@RequestParam(required = false) Long communityId, @RequestParam(required = false) String category, @RequestParam(required = false) String search) { throw unavailable(); }
    @GetMapping("/businesses/{id}") public ResponseEntity<?> getBusiness(@PathVariable Long id) { throw unavailable(); }
    @GetMapping("/market-days") public ResponseEntity<?> getMarketDays(@RequestParam(required = false) Long communityId) { throw unavailable(); }
    @PostMapping("/market-days/{marketId}/rsvp") public ResponseEntity<?> rsvpMarket(@PathVariable Long marketId) { throw unavailable(); }
    @PostMapping("/market-days/{marketId}/vendor-application") public ResponseEntity<?> applyAsVendor(@PathVariable Long marketId, @RequestBody(required = false) Object request) { throw unavailable(); }
    @GetMapping("/coupons") public ResponseEntity<?> getCoupons(@RequestParam(required = false) Long communityId) { throw unavailable(); }
    @PostMapping("/coupons/validate") public ResponseEntity<?> validateCoupon(@RequestBody(required = false) Object request) { throw unavailable(); }
    @PostMapping("/deals/qr/verify") public ResponseEntity<?> verifyQr(@RequestBody(required = false) Object request) { throw unavailable(); }
    @GetMapping("/settlements") public ResponseEntity<?> getSettlements(@RequestParam(required = false) Long vendorId) { throw unavailable(); }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                "Community offers are unavailable until offer, claim and settlement services are configured");
    }
}
