package com.manacommunity.api.fresh.controller;

import com.manacommunity.api.fresh.catalog.model.FreshCategory;
import com.manacommunity.api.fresh.city.dto.ServiceabilityResolutionDto;
import com.manacommunity.api.fresh.city.service.FreshCityService;
import com.manacommunity.api.fresh.fulfilment.service.FreshOrderRouterService;
import com.manacommunity.api.fresh.inventory.service.FreshOutOfStockException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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

    @Autowired(required = false)
    private FreshCityService freshCityService;

    @GetMapping("/catalog")
    public ResponseEntity<List<Map<String, Object>>> getUnifiedCatalog(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String postalCode,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) FreshCategory category,
            @RequestParam(required = false) String search,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = communityId != null ? communityId : (principal != null ? principal.getCommunityId() : null);
        if (cid != null) {
            return ResponseEntity.ok(orderRouterService.getUnifiedCatalog(cid, category, search));
        }
        if (freshCityService != null && ((postalCode != null && !postalCode.isBlank()) || (lat != null && lng != null))) {
            ServiceabilityResolutionDto res = freshCityService.resolveServiceability(postalCode, null, lat, lng);
            if (res != null && res.isServiceable() && res.getServiceZoneId() != null) {
                return ResponseEntity.ok(orderRouterService.getUnifiedCatalogByZone(res.getServiceZoneId(), category, search));
            }
            return ResponseEntity.ok(List.of());
        }
        throw new IllegalArgumentException("Provide communityId or a serviceable postalCode / lat & lng to browse Mana Fresh");
    }

    @GetMapping("/check-location")
    public ResponseEntity<ServiceabilityResolutionDto> checkLocation(
            @RequestParam(required = false) String postalCode,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng) {
        if (freshCityService == null) {
            return ResponseEntity.ok(ServiceabilityResolutionDto.builder()
                    .isServiceable(false)
                    .postalCode(postalCode)
                    .message("Serviceability service unavailable")
                    .build());
        }
        return ResponseEntity.ok(freshCityService.resolveServiceability(postalCode, communityId, lat, lng));
    }

    public record CheckoutRequest(Long communityId, List<FreshOrderRouterService.RoutedCartItem> items,
                                  String deliveryAddress, String deliverySlot, String paymentMethod,
                                  String postalCode, Double lat, Double lng) {
        public CheckoutRequest(Long communityId, List<FreshOrderRouterService.RoutedCartItem> items,
                               String deliveryAddress, String deliverySlot, String paymentMethod) {
            this(communityId, items, deliveryAddress, deliverySlot, paymentMethod, null, null, null);
        }
    }

    @PostMapping("/checkout")
    public ResponseEntity<Map<String, Object>> checkout(
            @RequestBody CheckoutRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser buyer = userRepository.findById(principal.getId())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        Long cid = req.communityId() != null ? req.communityId()
                : (buyer.getCommunity() != null ? buyer.getCommunity().getId() : null);
        boolean hasZoneCoords = (req.postalCode() != null && !req.postalCode().isBlank())
                || (req.lat() != null && req.lng() != null);
        if (cid == null && !hasZoneCoords) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "communityId or a serviceable postalCode/location is required for checkout"
            ));
        }
        try {
            Map<String, Object> result = cid != null
                    ? orderRouterService.routeAndCheckout(
                            buyer, cid, req.items(), req.deliveryAddress(), req.deliverySlot(), req.paymentMethod())
                    : orderRouterService.routeAndCheckoutByZone(
                            buyer, req.postalCode(), req.lat(), req.lng(),
                            req.items(), req.deliveryAddress(), req.deliverySlot(), req.paymentMethod());
            return ResponseEntity.ok(result);
        } catch (FreshOutOfStockException oos) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "message", oos.getMessage(),
                    "skuId", oos.getSkuId(),
                    "substitutes", oos.getSubstitutes()
            ));
        }
    }

    @GetMapping("/orders")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<Map<String, Object>>> getMyOrders(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(orderRouterService.getMyFreshOrders(principal.getId()));
    }

    @GetMapping("/orders/{orderId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> getOrderDetail(
            @PathVariable Long orderId,
            @AuthenticationPrincipal UserPrincipal principal) {
        boolean isAdmin = isAdmin(principal);
        return ResponseEntity.ok(orderRouterService.getFreshOrderDetail(orderId, principal.getId(), isAdmin));
    }

    @PostMapping("/orders/{orderId}/cancel")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> cancelOrder(
            @PathVariable Long orderId,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        String reason = body != null ? body.get("reason") : null;
        return ResponseEntity.ok(orderRouterService.cancelFreshOrder(orderId, principal.getId(), isAdmin(principal), reason));
    }

    private boolean isAdmin(UserPrincipal principal) {
        if (principal == null || principal.getAuthorities() == null) return false;
        return principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }
}
