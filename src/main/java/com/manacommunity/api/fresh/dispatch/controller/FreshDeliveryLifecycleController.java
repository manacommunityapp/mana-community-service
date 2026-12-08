package com.manacommunity.api.fresh.dispatch.controller;

import com.manacommunity.api.fresh.dispatch.model.FreshDeliveryAttemptLog;
import com.manacommunity.api.fresh.dispatch.service.FreshDeliveryLifecycleService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/delivery-lifecycle")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('VENDOR', 'ADMIN', 'SUPER_ADMIN')")
public class FreshDeliveryLifecycleController {

    private final FreshDeliveryLifecycleService lifecycleService;

    @PostMapping("/orders/{orderId}/partial")
    public ResponseEntity<Map<String, Object>> markPartial(
            @PathVariable Long orderId,
            @RequestBody Map<String, List<Long>> body) {
        return ResponseEntity.ok(lifecycleService.processPartialFulfilment(
                orderId, body.get("unavailableFulfilmentItemIds")));
    }

    @PostMapping("/orders/{orderId}/failed")
    public ResponseEntity<FreshDeliveryAttemptLog> markFailed(
            @PathVariable Long orderId,
            @RequestBody Map<String, Object> body) {
        Long groupId = body.get("fulfilmentGroupId") != null ? Long.valueOf(body.get("fulfilmentGroupId").toString()) : null;
        boolean perishable = Boolean.TRUE.equals(body.get("isPerishable"));
        int calls = body.get("callAttempts") != null ? Integer.parseInt(body.get("callAttempts").toString()) : 0;
        int waitMins = body.get("doorWaitMinutes") != null ? Integer.parseInt(body.get("doorWaitMinutes").toString()) : 0;
        String reason = (String) body.getOrDefault("reason", "Resident unreachable");
        return ResponseEntity.ok(lifecycleService.markDeliveryFailed(orderId, groupId, perishable, calls, waitMins, reason));
    }

    @GetMapping("/orders/{orderId}/attempts")
    public ResponseEntity<List<Map<String, Object>>> getOrderAttempts(@PathVariable Long orderId) {
        return ResponseEntity.ok(lifecycleService.getAttemptsForOrder(orderId));
    }

    @GetMapping("/failed")
    public ResponseEntity<List<Map<String, Object>>> getAllFailedAttempts() {
        return ResponseEntity.ok(lifecycleService.getAllAttemptLogs());
    }
}
