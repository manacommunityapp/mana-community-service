package com.manacommunity.api.fresh.dispatch.controller;

import com.manacommunity.api.fresh.dispatch.model.FreshDeliveryRoute;
import com.manacommunity.api.fresh.dispatch.model.FreshVendorPicklist;
import com.manacommunity.api.fresh.dispatch.service.FreshManifestEngineService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/manifests")
@RequiredArgsConstructor
public class FreshManifestController {

    private final FreshManifestEngineService manifestEngineService;

    @PostMapping("/generate")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    public ResponseEntity<Map<String, Object>> generate(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate target = date != null ? date : LocalDate.now().plusDays(1);
        return ResponseEntity.ok(manifestEngineService.generateManifestsForDate(target));
    }

    @GetMapping("/picklists")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    public ResponseEntity<List<FreshVendorPicklist>> getPicklists(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate target = date != null ? date : LocalDate.now().plusDays(1);
        return ResponseEntity.ok(manifestEngineService.getPicklistsForDate(target));
    }

    @PutMapping("/picklists/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<FreshVendorPicklist> updatePicklist(
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        return ResponseEntity.ok(manifestEngineService.updatePicklistItems(id, body.get("itemsJson")));
    }

    @GetMapping("/routes")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    public ResponseEntity<List<FreshDeliveryRoute>> getRoutes(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate target = date != null ? date : LocalDate.now().plusDays(1);
        return ResponseEntity.ok(manifestEngineService.getRoutesForDate(target));
    }

    @PutMapping("/routes/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<FreshDeliveryRoute> updateRoute(
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        return ResponseEntity.ok(manifestEngineService.updateDeliveryRouteStops(
                id, body.get("routeStopsJson"), body.get("runnerName")));
    }
}
