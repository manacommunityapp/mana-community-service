package com.manacommunity.api.fresh.inventory.controller;

import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import com.manacommunity.api.fresh.inventory.model.FreshReplenishmentSuggestion;
import com.manacommunity.api.fresh.inventory.model.FreshStockTransfer;
import com.manacommunity.api.fresh.inventory.service.FreshOutOfStockException;
import com.manacommunity.api.fresh.inventory.service.FreshProductStockService;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/warehouse-stock")
@RequiredArgsConstructor
public class FreshWarehouseStockController {

    private final FreshProductStockService stockService;
    private final AppUserRepository userRepository;

    @GetMapping("/sku/{skuId}")
    public ResponseEntity<List<FreshProductStock>> getStock(@PathVariable String skuId) {
        return ResponseEntity.ok(stockService.getStockForSku(skuId));
    }

    @GetMapping("/location/{locationId}")
    public ResponseEntity<List<FreshProductStock>> getStockByLocation(@PathVariable Long locationId) {
        return ResponseEntity.ok(stockService.getStockByLocation(locationId));
    }

    @PostMapping("/upsert")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    public ResponseEntity<FreshProductStock> upsertStock(@RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(stockService.upsertStock(
                (String) body.get("skuId"),
                body.get("vendorProductId") != null ? Long.valueOf(body.get("vendorProductId").toString()) : null,
                Long.valueOf(body.get("locationId").toString()),
                body.get("availableQty") != null ? new BigDecimal(body.get("availableQty").toString()) : BigDecimal.ZERO,
                body.get("damagedQty") != null ? new BigDecimal(body.get("damagedQty").toString()) : null,
                body.get("expiryAt") != null ? Instant.parse(body.get("expiryAt").toString()) : null
        ));
    }

    @PostMapping("/reserve")
    public ResponseEntity<?> reserve(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        try {
            var user = userRepository.findById(principal.getId()).orElseThrow();
            var res = stockService.reserveStock(
                    user,
                    (String) body.get("skuId"),
                    Long.valueOf(body.get("locationId").toString()),
                    new BigDecimal(body.get("quantity").toString()),
                    body.get("orderId") != null ? Long.valueOf(body.get("orderId").toString()) : null
            );
            return ResponseEntity.ok(Map.of(
                    "reservationToken", res.getReservationToken(),
                    "expiresAt", res.getExpiresAt().toString(),
                    "status", res.getStatus().name()
            ));
        } catch (FreshOutOfStockException oos) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "message", oos.getMessage(),
                    "skuId", oos.getSkuId(),
                    "substitutes", oos.getSubstitutes()
            ));
        }
    }

    @PostMapping("/transfers")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    public ResponseEntity<FreshStockTransfer> transfer(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(stockService.transferStock(
                (String) body.get("skuId"),
                Long.valueOf(body.get("sourceLocationId").toString()),
                Long.valueOf(body.get("destinationLocationId").toString()),
                new BigDecimal(body.get("quantity").toString()),
                principal != null ? principal.getId() : null,
                (String) body.get("notes")
        ));
    }

    @GetMapping("/transfers")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    public ResponseEntity<List<FreshStockTransfer>> getTransfers() {
        return ResponseEntity.ok(stockService.getAllTransfers());
    }

    @PostMapping("/replenishment/run")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<List<FreshReplenishmentSuggestion>> runReplenishment() {
        return ResponseEntity.ok(stockService.runNightlyOnePReplenishment());
    }

    @GetMapping("/replenishment")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<List<FreshReplenishmentSuggestion>> getReplenishments() {
        return ResponseEntity.ok(stockService.getOpenReplenishments());
    }
}
