package com.manacommunity.api.fresh.controller;

import com.manacommunity.api.fresh.catalog.model.FreshCategory;
import com.manacommunity.api.fresh.fulfilment.service.FreshOrderRouterService;
import com.manacommunity.api.fresh.inventory.service.FreshOutOfStockException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/storefront")
@RequiredArgsConstructor
public class FreshStorefrontController {

    private final FreshOrderRouterService orderRouterService;
    private final AppUserRepository userRepository;

    @GetMapping("/catalog")
    public ResponseEntity<List<Map<String, Object>>> getUnifiedCatalog(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) FreshCategory category,
            @RequestParam(required = false) String search,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = communityId != null ? communityId : (principal != null ? principal.getCommunityId() : 1L);
        return ResponseEntity.ok(orderRouterService.getUnifiedCatalog(cid, category, search));
    }

    public record CheckoutRequest(Long communityId, List<FreshOrderRouterService.RoutedCartItem> items,
                                  String deliveryAddress, String deliverySlot, String paymentMethod) {}

    @PostMapping("/checkout")
    public ResponseEntity<Map<String, Object>> checkout(
            @RequestBody CheckoutRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser buyer = userRepository.findById(principal.getId())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        Long cid = req.communityId() != null ? req.communityId()
                : (buyer.getCommunity() != null ? buyer.getCommunity().getId() : 1L);
        try {
            return ResponseEntity.ok(orderRouterService.routeAndCheckout(
                    buyer, cid, req.items(), req.deliveryAddress(), req.deliverySlot(), req.paymentMethod()));
        } catch (FreshOutOfStockException oos) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "message", oos.getMessage(),
                    "skuId", oos.getSkuId(),
                    "substitutes", oos.getSubstitutes()
            ));
        }
    }
}
