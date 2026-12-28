package com.manacommunity.api.freshkitchen.controller;

import com.manacommunity.api.fresh.security.FreshFulfilmentAccess;
import com.manacommunity.api.freshkitchen.dto.BatchReleaseRequest;
import com.manacommunity.api.freshkitchen.dto.ProductionBatchDto;
import com.manacommunity.api.freshkitchen.dto.VendorCapacityDto;
import com.manacommunity.api.freshkitchen.dto.VendorDailyManifestDto;
import com.manacommunity.api.freshkitchen.service.FreshKitchenService;
import com.manacommunity.api.freshkitchen.service.VendorProductionCapacityService;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping({"/api/v1/vendor", "/api/vendor", "/vendor"})
@RequiredArgsConstructor
public class VendorProductionController {

    private static final String LEGACY_PLACEHOLDER_VENDOR = "v-kitchen-01";
    private static final Set<String> ADMIN_ROLES = Set.of("ROLE_ADMIN", "ROLE_COMMUNITY_ADMIN", "ROLE_SUPER_ADMIN");

    private final VendorProductionCapacityService capacityService;
    private final FreshKitchenService freshKitchenService;
    private final FreshFulfilmentAccess freshAccess;

    private static boolean isAdmin(UserPrincipal principal) {
        return principal != null && principal.getAuthorities() != null
                && principal.getAuthorities().stream().anyMatch(a -> ADMIN_ROLES.contains(a.getAuthority()));
    }

    private static Long parseVendorId(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Long resolveOwnedVendorId(UserPrincipal principal, String requestedVendorId) {
        if (requestedVendorId != null && LEGACY_PLACEHOLDER_VENDOR.equalsIgnoreCase(requestedVendorId.trim())) {
            throw new AccessDeniedException("Placeholder vendor IDs are not accepted; use your Fresh vendor account.");
        }
        Set<Long> owned = freshAccess.vendorIds(principal);
        if (owned.isEmpty()) {
            throw new AccessDeniedException("You are not assigned to any active Fresh vendor.");
        }
        if (requestedVendorId != null && !requestedVendorId.isBlank()) {
            Long parsed = parseVendorId(requestedVendorId);
            if (parsed == null || !owned.contains(parsed)) {
                throw new AccessDeniedException("This production record belongs to another vendor.");
            }
            return parsed;
        }
        return owned.stream().min(Long::compareTo).orElseThrow();
    }

    @GetMapping("/production-capacity")
    @PreAuthorize("hasAnyRole('VENDOR', 'VENDOR_ADMIN', 'ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<List<VendorCapacityDto>> getCapacity(
            @RequestParam(required = false) String vendorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (isAdmin(principal)) {
            if (vendorId != null && !vendorId.isBlank()) {
                return ResponseEntity.ok(capacityService.getCapacityForVendor(vendorId, date));
            }
            return ResponseEntity.ok(capacityService.getCapacityForDate(date));
        }
        Set<Long> owned = freshAccess.vendorIds(principal);
        if (owned.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }
        if (vendorId != null && !vendorId.isBlank()) {
            Long ownedId = resolveOwnedVendorId(principal, vendorId);
            return ResponseEntity.ok(capacityService.getCapacityForVmsVendors(List.of(ownedId), date));
        }
        return ResponseEntity.ok(capacityService.getCapacityForVmsVendors(owned, date));
    }

    @RequestMapping(value = "/production-capacity", method = {RequestMethod.POST, RequestMethod.PUT})
    @PreAuthorize("hasAnyRole('VENDOR', 'VENDOR_ADMIN', 'ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<VendorCapacityDto> setCapacity(
            @Valid @RequestBody VendorCapacityDto request,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (!isAdmin(principal)) {
            Long ownedId = resolveOwnedVendorId(principal, request.getVendorId());
            request.setVmsVendorId(ownedId);
            request.setVendorId(String.valueOf(ownedId));
        } else if (request.getVmsVendorId() == null) {
            request.setVmsVendorId(parseVendorId(request.getVendorId()));
        }
        return ResponseEntity.ok(capacityService.setOrUpdateCapacity(request));
    }

    @GetMapping("/production-manifest")
    @PreAuthorize("hasAnyRole('VENDOR', 'VENDOR_ADMIN', 'ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<VendorDailyManifestDto> getManifest(
            @RequestParam(required = false) String vendorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        String effectiveVendorId = isAdmin(principal) && vendorId != null && !vendorId.isBlank()
                ? vendorId
                : String.valueOf(resolveOwnedVendorId(principal, vendorId));
        return ResponseEntity.ok(capacityService.getVendorDailyManifest(effectiveVendorId, date));
    }

    @GetMapping(value = "/production-manifest/export", produces = "text/csv")
    @PreAuthorize("hasAnyRole('VENDOR', 'VENDOR_ADMIN', 'ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<String> exportManifestCsv(
            @RequestParam(required = false) String vendorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        String effectiveVendorId = isAdmin(principal) && vendorId != null && !vendorId.isBlank()
                ? vendorId
                : String.valueOf(resolveOwnedVendorId(principal, vendorId));
        String csv = capacityService.exportVendorDailyManifestCsv(effectiveVendorId, date);
        LocalDate queryDate = date != null ? date : LocalDate.now();
        String filename = "manifest-" + effectiveVendorId + "-" + queryDate + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(csv);
    }

    @GetMapping("/batches")
    @PreAuthorize("hasAnyRole('VENDOR', 'VENDOR_ADMIN', 'ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<List<ProductionBatchDto>> getBatches(
            @RequestParam(required = false) String vendorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (isAdmin(principal)) {
            if (vendorId != null && !vendorId.isBlank()) {
                return ResponseEntity.ok(freshKitchenService.getBatchesByVendor(vendorId, date));
            }
            return ResponseEntity.ok(freshKitchenService.getBatchesForDate(date));
        }
        Set<Long> owned = freshAccess.vendorIds(principal);
        if (owned.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }
        if (vendorId != null && !vendorId.isBlank()) {
            Long ownedId = resolveOwnedVendorId(principal, vendorId);
            return ResponseEntity.ok(freshKitchenService.getBatchesByVmsVendors(List.of(ownedId), date));
        }
        return ResponseEntity.ok(freshKitchenService.getBatchesByVmsVendors(owned, date));
    }

    @PostMapping("/batches")
    @PreAuthorize("hasAnyRole('VENDOR', 'VENDOR_ADMIN', 'ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<ProductionBatchDto> createBatch(
            @Valid @RequestBody ProductionBatchDto request,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (!isAdmin(principal)) {
            Long ownedId = resolveOwnedVendorId(principal, request.getVendorId());
            request.setVmsVendorId(ownedId);
            request.setVendorId(String.valueOf(ownedId));
        } else if (request.getVmsVendorId() == null) {
            request.setVmsVendorId(parseVendorId(request.getVendorId()));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(freshKitchenService.createProductionBatch(request));
    }

    @PostMapping("/batches/{batchNumber}/release")
    @PreAuthorize("hasAnyRole('VENDOR', 'VENDOR_ADMIN', 'ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<ProductionBatchDto> releaseBatch(
            @PathVariable String batchNumber,
            @Valid @RequestBody BatchReleaseRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (!isAdmin(principal)) {
            ProductionBatchDto batch = freshKitchenService.getBatchByNumber(batchNumber);
            Set<Long> owned = freshAccess.vendorIds(principal);
            boolean ownerMatch = (batch.getVmsVendorId() != null && owned.contains(batch.getVmsVendorId()))
                    || owned.stream().map(String::valueOf).anyMatch(id -> id.equals(batch.getVendorId()));
            if (!ownerMatch) {
                throw new AccessDeniedException("This production batch belongs to another vendor.");
            }
        }
        return ResponseEntity.ok(freshKitchenService.releaseBatch(batchNumber, request));
    }
}
