package com.manacommunity.api.groupbuying.controller;

import com.manacommunity.api.groupbuying.dto.*;
import com.manacommunity.api.groupbuying.service.GroupBuyingService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping({"/api/group-buying", "/api/v1/group-buying"})
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class GroupBuyingController {

    private final GroupBuyingService groupBuyingService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/deals")
    public ResponseEntity<List<GroupDealResponse>> getDeals(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(groupBuyingService.getDeals(communityId));
    }

    @GetMapping("/deals/{id}")
    public ResponseEntity<GroupDealResponse> getDealById(@PathVariable Long id,
                                                          @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getDealById(id, user.getCommunity().getId()));
    }

    @GetMapping("/deals/almost-unlocked")
    public ResponseEntity<List<GroupDealResponse>> getAlmostUnlocked(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getAlmostUnlocked(user.getCommunity().getId()));
    }

    @GetMapping("/deals/featured")
    public ResponseEntity<List<GroupDealResponse>> getFeaturedDeals(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getFeaturedDeals(user.getCommunity().getId()));
    }

    @GetMapping("/deals/festival")
    public ResponseEntity<List<GroupDealResponse>> getFestivalDeals(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getFestivalDeals(user.getCommunity().getId()));
    }

    @PostMapping("/deals/{id}/join")
    public ResponseEntity<GroupOrderResponse> joinDeal(
            @PathVariable Long id,
            @Valid @RequestBody JoinDealRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.joinDeal(id, user, request));
    }

    @PostMapping("/deals/{id}/checkout")
    public ResponseEntity<GroupOrderResponse> checkoutGroupBuy(
            @PathVariable Long id,
            @Valid @RequestBody GroupBuyCheckoutRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.checkoutGroupBuy(id, user, request));
    }

    @PostMapping("/orders/{orderNumber}/pay")
    public ResponseEntity<OrderPaymentResponse> payOrder(
            @PathVariable String orderNumber,
            @Valid @RequestBody OrderPaymentRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.processOrderPayment(orderNumber, user, request));
    }

    @PostMapping("/orders/{orderNumber}/cancel")
    public ResponseEntity<GroupOrderResponse> cancelOrder(
            @PathVariable String orderNumber,
            @Valid @RequestBody OrderCancellationRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.cancelOrder(orderNumber, user, request));
    }

    @GetMapping("/vendor/orders")
    public ResponseEntity<List<GroupOrderResponse>> getVendorOrders(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getVendorOrders(
                user.getId() != null ? "VND-" + user.getId() : null,
                user.getCommunity().getId()));
    }

    @PatchMapping("/vendor/orders/{orderNumber}/fulfillment")
    public ResponseEntity<GroupOrderResponse> updateFulfillment(
            @PathVariable String orderNumber,
            @Valid @RequestBody OrderFulfillmentUpdateRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.updateFulfillment(orderNumber, user, request));
    }

    @PostMapping("/vendor/orders/verify-delivery")
    public ResponseEntity<GroupOrderResponse> verifyDelivery(
            @Valid @RequestBody DeliveryVerificationRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.verifyDeliveryOtp(user, request));
    }

    @GetMapping("/vendor/settlements")
    public ResponseEntity<List<VendorSettlementResponse>> getVendorSettlements(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getVendorSettlements(
                user.getCommunity().getId(),
                user.getId() != null ? "VND-" + user.getId() : null));
    }

    @PostMapping("/vendor/settlements/deal/{dealId}/generate")
    public ResponseEntity<VendorSettlementResponse> generateSettlement(
            @PathVariable Long dealId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.generateDealSettlement(dealId, user));
    }

    @PostMapping("/vendor/settlements/{id}/payout")
    public ResponseEntity<VendorSettlementResponse> payoutSettlement(
            @PathVariable Long id,
            @RequestParam(required = false) String payoutReference,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.payoutSettlement(id, user, payoutReference));
    }

    @PostMapping("/orders/{orderNumber}/authorize-collector")
    public ResponseEntity<AuthorizedCollectorResponse> authorizeCollector(
            @PathVariable String orderNumber,
            @Valid @RequestBody AuthorizeCollectorRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.authorizeCollector(orderNumber, user, request));
    }

    @PostMapping("/reviews")
    public ResponseEntity<OrderReviewResponse> submitReview(
            @Valid @RequestBody OrderReviewRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.submitReview(user, request));
    }

    @GetMapping("/reviews/deal/{dealId}")
    public ResponseEntity<List<OrderReviewResponse>> getDealReviews(@PathVariable String dealId,
                                                                     @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getReviewsForDeal(dealId, user.getCommunity().getId()));
    }

    @PostMapping("/disputes")
    public ResponseEntity<OrderDisputeResponse> raiseDispute(
            @Valid @RequestBody OrderDisputeRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.raiseDispute(user, request));
    }

    @GetMapping("/disputes")
    public ResponseEntity<List<OrderDisputeResponse>> getUserDisputes(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getUserDisputes(user.getId()));
    }

    @PostMapping("/orders/verify-pickup")
    public ResponseEntity<PickupVerificationResponse> verifyPickup(
            @Valid @RequestBody PickupVerificationRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.verifyPickupPass(user, request));
    }

    @GetMapping("/vendor/deals")
    public ResponseEntity<List<GroupDealResponse>> getVendorDeals(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String vendorId = user.getId() != null ? "VND-" + user.getId() : null;
        return ResponseEntity.ok(groupBuyingService.getVendorDeals(vendorId, user.getCommunity().getId()));
    }

    @PostMapping("/vendor/deals")
    public ResponseEntity<GroupDealResponse> createVendorDeal(
            @Valid @RequestBody CreateVendorDealRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.createVendorDeal(user.getCommunity().getId(), user, request));
    }

    @GetMapping("/my-orders")
    public ResponseEntity<List<GroupOrderResponse>> getMyOrders(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getUserOrders(user.getId()));
    }

    @GetMapping("/demand")
    public ResponseEntity<List<DemandResponse>> getDemandBoard(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getDemandBoard(user.getCommunity().getId(), user.getId()));
    }

    @PostMapping("/demand")
    public ResponseEntity<DemandResponse> createDemand(
            @Valid @RequestBody CreateDemandRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.createDemand(user.getCommunity().getId(), user, request));
    }

    @PostMapping("/demand/{id}/upvote")
    public ResponseEntity<Void> upvoteDemand(@PathVariable("id") Long id,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        groupBuyingService.upvoteDemand(id, user);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/community-savings")
    public ResponseEntity<CommunitySavingsResponse> getCommunitySavings(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getCommunitySavings(user.getCommunity().getId()));
    }

    @PostMapping("/demand/{id}/offers")
    public ResponseEntity<VendorOfferDto> submitVendorOffer(
            @PathVariable Long id,
            @Valid @RequestBody SubmitVendorOfferRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.submitVendorOffer(id, user, request));
    }

    @PostMapping("/demand/{id}/offers/{offerId}/accept")
    public ResponseEntity<GroupDealResponse> acceptVendorOffer(
            @PathVariable Long id,
            @PathVariable Long offerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.acceptVendorOffer(id, offerId, user));
    }

    @GetMapping("/tower-groups")
    public ResponseEntity<List<BuyingGroupDto>> getTowerGroups(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getTowerGroups(user.getCommunity().getId(), user));
    }

    @PostMapping("/tower-groups/{groupId}/join")
    public ResponseEntity<BuyingGroupDto> joinTowerGroup(
            @PathVariable Long groupId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.joinTowerGroup(groupId, user.getCommunity().getId(), user));
    }

    @GetMapping("/baskets")
    public ResponseEntity<List<MonthlyBasketDto>> getMonthlyBaskets(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getMonthlyBaskets(user.getCommunity().getId(), user));
    }

    @PostMapping("/baskets/{basketId}/join")
    public ResponseEntity<MonthlyBasketDto> joinMonthlyBasket(
            @PathVariable Long basketId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.joinMonthlyBasket(basketId, user.getCommunity().getId(), user));
    }

    @GetMapping("/festival-campaigns")
    public ResponseEntity<List<FestivalCampaignDto>> getFestivalCampaigns(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getFestivalCampaigns(user.getCommunity().getId()));
    }

    @GetMapping("/buy-again")
    public ResponseEntity<List<BuyAgainItemDto>> getBuyAgainSuggestions(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.getBuyAgainSuggestions(user.getCommunity().getId(), user));
    }

    @PostMapping("/ai-query")
    public ResponseEntity<CommunityAiQueryResponse> queryCommunityAi(
            @Valid @RequestBody CommunityAiQueryRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(groupBuyingService.queryCommunityAi(user.getCommunity().getId(), request.getQuery()));
    }
}
