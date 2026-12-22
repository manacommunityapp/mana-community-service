package com.manacommunity.api.procurementhub;

import com.manacommunity.api.model.SupplierProfile;
import com.manacommunity.api.procurementhub.SupplierPortalService.*;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Procurement for the supplier, from Mana Partner. Access is by ownership: the signed-in account
 * must run a supplier record (linked by its mobile number), and sees only its own RFQs, quotes and
 * purchase orders. The society-side endpoints in ProcurementHubController stay admin-only.
 */
@RestController
@RequestMapping("/api/procurement-hub/supplier")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class SupplierPortalController {

    private final SupplierPortalService service;
    private final LoggedInUserService loggedInUserService;

    public record SupplierMe(Long id, String businessName, String city, String verificationStatus, Long communityId) {
        static SupplierMe of(SupplierProfile s) {
            return new SupplierMe(s.getId(), s.getBusinessName(), s.getCity(),
                    s.getVerificationStatus() != null ? s.getVerificationStatus().name() : null, s.getCommunityId());
        }
    }

    /** The supplier records this account runs; empty when it is not a supplier. */
    @GetMapping("/me")
    public List<SupplierMe> me(@AuthenticationPrincipal UserPrincipal principal) {
        return service.myProfiles(loggedInUserService.resolve(principal)).stream().map(SupplierMe::of).toList();
    }

    @GetMapping("/rfqs")
    public List<SupplierRfqView> rfqs(@AuthenticationPrincipal UserPrincipal principal) {
        return service.openRfqs(loggedInUserService.resolve(principal));
    }

    @GetMapping("/rfqs/{id}")
    public SupplierRfqView rfq(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.rfq(loggedInUserService.resolve(principal), id);
    }

    @PostMapping("/rfqs/{id}/quotes")
    public SupplierQuoteView quote(@PathVariable Long id, @RequestBody QuoteRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return service.submitQuote(loggedInUserService.resolve(principal), id, request);
    }

    @GetMapping("/quotes")
    public List<SupplierQuoteView> quotes(@AuthenticationPrincipal UserPrincipal principal) {
        return service.myQuotes(loggedInUserService.resolve(principal));
    }

    @PostMapping("/quotes/{id}/withdraw")
    public SupplierQuoteView withdraw(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.withdrawQuote(loggedInUserService.resolve(principal), id);
    }

    @GetMapping("/auctions")
    public List<SupplierAuctionView> auctions(@AuthenticationPrincipal UserPrincipal principal) {
        return service.openAuctions(loggedInUserService.resolve(principal));
    }

    @PostMapping("/auctions/{rfqId}/bids")
    public SupplierAuctionView bid(@PathVariable Long rfqId, @RequestBody BidRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return service.placeBid(loggedInUserService.resolve(principal), rfqId, request);
    }

    @DeleteMapping("/auctions/{rfqId}/bids")
    public SupplierAuctionView withdrawBid(@PathVariable Long rfqId, @AuthenticationPrincipal UserPrincipal principal) {
        return service.withdrawBid(loggedInUserService.resolve(principal), rfqId);
    }

    @GetMapping("/purchase-orders")
    public List<SupplierPoView> purchaseOrders(@AuthenticationPrincipal UserPrincipal principal) {
        return service.myPurchaseOrders(loggedInUserService.resolve(principal));
    }

    @PostMapping("/purchase-orders/{id}/acknowledge")
    public SupplierPoView acknowledge(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.acknowledge(loggedInUserService.resolve(principal), id);
    }
}
