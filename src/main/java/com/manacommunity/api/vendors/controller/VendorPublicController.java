package com.manacommunity.api.vendors.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Resident vendor catalog routes are reserved until catalog and order services are configured. */
@RestController
@RequestMapping("/api/vendors")
public class VendorPublicController {
    @GetMapping("/{vendorId}") public ResponseEntity<?> getVendor(@PathVariable Long vendorId) { throw unavailable(); }
    @GetMapping("/{vendorId}/products") public ResponseEntity<?> getVendorProducts(@PathVariable Long vendorId, @RequestParam(required = false) String category, @RequestParam(required = false) Boolean inStock) { throw unavailable(); }
    @GetMapping("/{vendorId}/dashboard") public ResponseEntity<?> getVendorDashboard(@PathVariable Long vendorId) { throw unavailable(); }
    @GetMapping("/{vendorId}/deals") public ResponseEntity<?> getVendorDeals(@PathVariable Long vendorId, @RequestParam(required = false) String status) { throw unavailable(); }
    @PostMapping("/deals") public ResponseEntity<?> createDeal(@RequestBody(required = false) Object request) { throw unavailable(); }
    @GetMapping("/deals/{dealId}/manifest") public ResponseEntity<?> getDealManifest(@PathVariable Long dealId) { throw unavailable(); }
    @PutMapping("/deals/{dealId}/manifest/orders/{orderId}") public ResponseEntity<?> updateManifestOrder(@PathVariable Long dealId, @PathVariable Long orderId, @RequestBody(required = false) Object request) { throw unavailable(); }
    @PostMapping("/products") public ResponseEntity<?> createProduct(@RequestBody(required = false) Object request) { throw unavailable(); }
    @PutMapping("/products/{productId}") public ResponseEntity<?> updateProduct(@PathVariable Long productId, @RequestBody(required = false) Object request) { throw unavailable(); }
    @PostMapping("/products/{productId}/adjust-stock") public ResponseEntity<?> adjustStock(@PathVariable Long productId, @RequestBody(required = false) Object request) { throw unavailable(); }
    @GetMapping("/{vendorId}/settlements") public ResponseEntity<?> getVendorSettlements(@PathVariable Long vendorId, @RequestParam(required = false) String status) { throw unavailable(); }
    @PostMapping("/settlements/{settlementId}/request-payout") public ResponseEntity<?> requestPayout(@PathVariable Long settlementId, @RequestBody(required = false) Object request) { throw unavailable(); }
    @GetMapping("/{vendorId}/analytics") public ResponseEntity<?> getVendorAnalytics(@PathVariable Long vendorId, @RequestParam(required = false) String period) { throw unavailable(); }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                "Vendor catalog, ordering and settlement services are not configured");
    }
}
