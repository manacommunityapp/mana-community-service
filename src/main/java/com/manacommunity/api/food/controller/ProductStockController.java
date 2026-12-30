package com.manacommunity.api.food.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.fresh.security.VendorAccess;
import com.manacommunity.api.food.entity.ProductSubstitute;
import com.manacommunity.api.food.service.ProductStockService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/food/stock")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ProductStockController {

    private final ProductStockService stockService;
    private final VendorAccess vendorAccess;

    @PostMapping("/out-of-stock")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','FOOD_OS_ADMIN','VENDOR','VENDOR_MANAGEMENT_ADMIN')")
    public ResponseEntity<Void> markOutOfStock(@RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long vendorId = Long.parseLong(body.get("vendorId").toString());
        vendorAccess.requireVendor(principal, vendorId);
        stockService.markOutOfStock(
            vendorId,
            Long.parseLong(body.get("productId").toString()),
            body.get("productType").toString(),
            Long.parseLong(body.get("communityId").toString()),
            principal.getId(),
            body.containsKey("restockDate") ? LocalDate.parse(body.get("restockDate").toString()) : null
        );
        return ResponseEntity.ok().build();
    }

    @PostMapping("/in-stock")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','FOOD_OS_ADMIN','VENDOR','VENDOR_MANAGEMENT_ADMIN')")
    public ResponseEntity<Void> markInStock(@RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long vendorId = Long.parseLong(body.get("vendorId").toString());
        vendorAccess.requireVendor(principal, vendorId);
        stockService.markInStock(
            vendorId,
            Long.parseLong(body.get("productId").toString()),
            body.get("productType").toString(),
            principal.getId()
        );
        return ResponseEntity.ok().build();
    }

    @GetMapping("/substitutes")
    public ResponseEntity<List<ProductSubstitute>> getSubstitutes(
            @RequestParam Long vendorId, @RequestParam Long productId, @RequestParam String productType) {
        return ResponseEntity.ok(stockService.getSubstitutes(vendorId, productId, productType));
    }

    @PostMapping("/substitutes")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','FOOD_OS_ADMIN','VENDOR','VENDOR_MANAGEMENT_ADMIN')")
    public ResponseEntity<ProductSubstitute> addSubstitute(@RequestBody ProductSubstitute sub,
            @AuthenticationPrincipal UserPrincipal principal) {
        vendorAccess.requireVendor(principal, sub.getVendorId());
        return ResponseEntity.status(201).body(stockService.addSubstitute(sub));
    }

    @DeleteMapping("/substitutes/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','FOOD_OS_ADMIN','VENDOR','VENDOR_MANAGEMENT_ADMIN')")
    public ResponseEntity<Void> removeSubstitute(@PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        vendorAccess.requireVendor(principal, stockService.substitute(id).getVendorId());
        stockService.removeSubstitute(id);
        return ResponseEntity.noContent().build();
    }
}
