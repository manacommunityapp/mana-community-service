package com.manacommunity.api.food.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.fresh.security.VendorAccess;
import com.manacommunity.api.food.entity.DeliveryBatch;
import com.manacommunity.api.food.entity.DeliveryBatchOrder;
import com.manacommunity.api.food.service.DeliveryBatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/food/batches")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','FOOD_OS_ADMIN','VENDOR','VENDOR_MANAGEMENT_ADMIN','STAFF')")
public class DeliveryBatchController {

    private final DeliveryBatchService batchService;
    private final VendorAccess vendorAccess;

    @PostMapping("/slot/{slotId}/create-batches")
    public ResponseEntity<List<DeliveryBatch>> createBatches(
            @PathVariable Long slotId,
            @RequestBody List<DeliveryBatchOrder> orders,
            @AuthenticationPrincipal UserPrincipal principal) {
        var slot = batchService.slot(slotId);
        vendorAccess.requireVendorOrSocietyStaff(principal, slot.getVendorId(), slot.getCommunityId());
        return ResponseEntity.ok(batchService.createBatches(slotId, orders));
    }

    @GetMapping("/slot/{slotId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<DeliveryBatch>> getBatches(@PathVariable Long slotId) {
        return ResponseEntity.ok(batchService.getBatchesForSlot(slotId));
    }

    @PutMapping("/{batchId}/assign")
    public ResponseEntity<Void> assign(@PathVariable Long batchId, @RequestBody Map<String, Long> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        var batch = batchService.batch(batchId);
        vendorAccess.requireVendorOrSocietyStaff(principal, batch.getVendorId(), batch.getCommunityId());
        batchService.assignDeliveryPerson(batchId, body.get("userId"));
        return ResponseEntity.ok().build();
    }

    @PutMapping("/order/{batchOrderId}/delivered")
    public ResponseEntity<Void> markDelivered(@PathVariable Long batchOrderId, @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        var batch = batchService.batchOfOrder(batchOrderId);
        vendorAccess.requireVendorOrSocietyStaff(principal, batch.getVendorId(), batch.getCommunityId());
        batchService.markDelivered(batchOrderId, body.getOrDefault("notes", null));
        return ResponseEntity.ok().build();
    }
}
