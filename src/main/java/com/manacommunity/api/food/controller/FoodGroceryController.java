package com.manacommunity.api.food.controller;

import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.food.service.FoodGroceryService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping({"/api/v1/food/grocery", "/food/grocery"})
@RequiredArgsConstructor
public class FoodGroceryController {

    private final FoodGroceryService groceryService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/stores")
    @PreAuthorize("hasAuthority('View Food Grocery')")
    public ResponseEntity<?> getStores(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50), Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(groceryService.getStores(communityId, status, pageable));
    }

    @GetMapping("/stores/{id}")
    @PreAuthorize("hasAuthority('View Food Grocery')")
    public ResponseEntity<?> getStoreById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(groceryService.getStoreById(communityId, id));
    }

    @PostMapping("/stores")
    @PreAuthorize("hasAuthority('Manage Food Grocery')")
    public ResponseEntity<?> createStore(
            @Valid @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(groceryService.createStore(communityId, request, user));
    }

    @PutMapping("/stores/{id}")
    @PreAuthorize("hasAuthority('Manage Food Grocery')")
    public ResponseEntity<?> updateStore(
            @PathVariable Long id,
            @Valid @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(groceryService.updateStore(communityId, id, request));
    }

    @GetMapping("/stores/{storeId}/categories")
    @PreAuthorize("hasAuthority('View Food Grocery')")
    public ResponseEntity<?> getCategories(
            @PathVariable Long storeId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(groceryService.getCategories(communityId, storeId));
    }

    @GetMapping({"/products", "/items"})
    @PreAuthorize("hasAuthority('View Food Grocery')")
    public ResponseEntity<?> getProducts(
            @RequestParam(required = false) Long storeId,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50), Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(groceryService.getProducts(communityId, storeId, categoryId, search, pageable));
    }

    @GetMapping("/products/{id}")
    @PreAuthorize("hasAuthority('View Food Grocery')")
    public ResponseEntity<?> getProductById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(groceryService.getProductById(communityId, id));
    }

    @PostMapping({"/products", "/stores/{storeId}/products"})
    @PreAuthorize("hasAuthority('Manage Food Grocery')")
    public ResponseEntity<?> createProduct(
            @PathVariable(required = false) Long storeId,
            @Valid @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        if (storeId != null && !request.containsKey("storeId")) {
            request.put("storeId", storeId);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(groceryService.createProduct(communityId, request));
    }

    @PutMapping({"/products/{id}", "/stores/{storeId}/products/{id}"})
    @PreAuthorize("hasAuthority('Manage Food Grocery')")
    public ResponseEntity<?> updateProduct(
            @PathVariable(required = false) Long storeId,
            @PathVariable Long id,
            @Valid @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        if (storeId != null && !request.containsKey("storeId")) {
            request.put("storeId", storeId);
        }
        return ResponseEntity.ok(groceryService.updateProduct(communityId, id, request));
    }

    @PostMapping("/orders")
    @PreAuthorize("hasAnyAuthority('View Food Grocery', 'Manage Food Grocery')")
    public ResponseEntity<?> placeOrder(
            @Valid @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(groceryService.placeOrder(communityId, request, user));
    }

    @GetMapping({"/orders", "/orders/mine"})
    @PreAuthorize("hasAuthority('View Food Grocery')")
    public ResponseEntity<?> getMyOrders(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50), Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(groceryService.getMyOrders(communityId, user.getId(), pageable));
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize("hasAuthority('View Food Grocery')")
    public ResponseEntity<?> getOrderById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(groceryService.getOrderById(communityId, id));
    }

    @PatchMapping("/orders/{id}/status")
    @PreAuthorize("hasAuthority('Manage Food Grocery')")
    public ResponseEntity<?> updateStatus(
            @PathVariable Long id,
            @RequestParam(required = false) String status,
            @RequestBody(required = false) Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        String requestedStatus = status != null ? status : request != null ? String.valueOf(request.get("status")) : null;
        if (requestedStatus == null || "null".equals(requestedStatus)) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(groceryService.updateStatus(communityId, id, requestedStatus));
    }

    @GetMapping("/vendor/orders")
    @PreAuthorize("hasAuthority('" + PermissionConstants.VIEW_VENDOR_MANAGEMENT + "')")
    public ResponseEntity<?> getVendorOrders(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        PageRequest pageable = PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(groceryService.getVendorOrders(communityId, user.getId(), pageable));
    }

    @PatchMapping("/vendor/orders/{id}/status")
    @PreAuthorize("hasAuthority('" + PermissionConstants.MANAGE_COMMERCE_ORDERS + "')")
    public ResponseEntity<?> updateVendorOrderStatus(
            @PathVariable Long id,
            @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String status = request.get("status") != null ? request.get("status").toString() : null;
        if (status == null || status.isBlank()) return ResponseEntity.badRequest().build();
        return ResponseEntity.ok(groceryService.updateVendorOrderStatus(
                user.getCommunity().getId(), user.getId(), id, status));
    }

    @GetMapping("/delivery-slots")
    @PreAuthorize("hasAuthority('View Food Grocery')")
    public ResponseEntity<?> getDeliverySlots(
            @RequestParam Long storeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(groceryService.getDeliverySlots(communityId, storeId, date));
    }

    @PostMapping("/wishlist")
    @PreAuthorize("hasAuthority('Manage Food Grocery')")
    public ResponseEntity<?> addToWishlist(
            @Valid @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(groceryService.addToWishlist(communityId, user.getId(), request));
    }

    @PostMapping("/wishlist/{productId}")
    @PreAuthorize("hasAuthority('Manage Food Grocery')")
    public ResponseEntity<?> addToWishlistByPath(
            @PathVariable Long productId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(groceryService.addToWishlist(communityId, user.getId(), Map.of("productId", productId)));
    }

    @DeleteMapping("/wishlist/{productId}")
    @PreAuthorize("hasAuthority('Manage Food Grocery')")
    public ResponseEntity<?> removeFromWishlist(
            @PathVariable Long productId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        groceryService.removeFromWishlist(communityId, user.getId(), productId);
        return ResponseEntity.noContent().build();
    }
}
