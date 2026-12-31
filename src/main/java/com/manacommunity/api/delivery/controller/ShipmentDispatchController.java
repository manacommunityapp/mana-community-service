package com.manacommunity.api.delivery.controller;

import com.manacommunity.api.delivery.dto.ShipmentDtos.*;
import com.manacommunity.api.delivery.service.ShipmentDispatchService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

/**
 * Seller dispatch, AWB + Package QR dual-scan pairing, label/manifest print audit,
 * courier handover, field delivery proof, and resident shipment timeline endpoints.
 */
@RestController
@RequestMapping("/api/v1/shipments")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
@Tag(name = "Shipments & Dispatch", description = "End-to-end parcel packing, dual-scan verification, printing, batches, field delivery proof, and resident timelines")
public class ShipmentDispatchController {

    private static final Set<String> ADMIN_ROLES = Set.of(
            "ROLE_SUPER_ADMIN", "SUPER_ADMIN",
            "ROLE_ADMIN", "ADMIN",
            "ROLE_COMMUNITY_ADMIN", "COMMUNITY_ADMIN",
            "ROLE_ADMIN_HUB_ADMIN", "ADMIN_HUB_ADMIN",
            "ROLE_COMMUNITY_MGMT_ADMIN", "COMMUNITY_MGMT_ADMIN",
            "ROLE_VENDOR_MANAGEMENT_ADMIN", "VENDOR_MANAGEMENT_ADMIN");

    private final ShipmentDispatchService service;

    @GetMapping("/vendor")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('View Commerce Orders') or hasAuthority('Manage Commerce Orders')")
    @Operation(summary = "List vendor shipments in the active community")
    public ResponseEntity<List<ShipmentView>> getVendorShipments(
            @RequestParam(required = false) Long vendorId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.getVendorShipments(
                cid, ErpTenantGuard.requireUserId(principal), vendorId, isAdmin(principal)));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders')")
    @Operation(summary = "Create or fetch a shipment record for dispatch")
    public ResponseEntity<ShipmentView> createShipment(
            @Valid @RequestBody CreateShipmentRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createShipment(
                request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @GetMapping("/orders/{orderId}")
    @Operation(summary = "Get shipment status and scan timeline for an order")
    public ResponseEntity<ShipmentView> getShipmentByOrder(
            @PathVariable String orderId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.getShipmentByOrder(
                orderId, cid, ErpTenantGuard.requireUserId(principal),
                isAdmin(principal), ErpTenantGuard.isCommunityStaff(principal)));
    }

    @PostMapping("/{shipmentId}/confirm")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders') or hasAuthority('Process Commerce Order')")
    @Operation(summary = "Confirm a shipment for packing")
    public ResponseEntity<ShipmentView> confirmOrder(
            @PathVariable String shipmentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.confirmOrder(
                shipmentId, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/{shipmentId}/flag")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders') or hasAuthority('Process Commerce Order')")
    @Operation(summary = "Reject or flag a stock issue on a shipment")
    public ResponseEntity<ShipmentView> flagOrder(
            @PathVariable String shipmentId,
            @Valid @RequestBody FlagOrderRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.flagOrder(
                shipmentId, request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/{shipmentId}/pack")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders') or hasAuthority('Process Commerce Order')")
    @Operation(summary = "Save pack checklist items and cold-chain verification")
    public ResponseEntity<ShipmentView> savePackChecklist(
            @PathVariable String shipmentId,
            @RequestBody PackChecklistRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.savePackChecklist(
                shipmentId, request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/{shipmentId}/documents")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders') or hasAuthority('Process Commerce Order')")
    @Operation(summary = "Generate/register shipping label, package QR label, or packing slip metadata")
    public ResponseEntity<ShipmentView> generatePaperwork(
            @PathVariable String shipmentId,
            @Valid @RequestBody GenerateDocumentRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.generatePaperwork(
                shipmentId, request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/{shipmentId}/print-events")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders') or hasAuthority('Process Commerce Order')")
    @Operation(summary = "Record a print or reprint audit event")
    public ResponseEntity<ShipmentView> recordPrintEvent(
            @PathVariable String shipmentId,
            @Valid @RequestBody PrintEventRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.recordPrintEvent(
                shipmentId, request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/{shipmentId}/pair-scan")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders') or hasAuthority('Process Commerce Order')")
    @Operation(summary = "Verify and pair shipping label AWB / Shipment ID with unique Package QR")
    public ResponseEntity<ShipmentView> pairDualScan(
            @PathVariable String shipmentId,
            @Valid @RequestBody PairDualScanRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.pairDualScan(
                shipmentId, request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/batches")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders') or hasAuthority('Process Commerce Order')")
    @Operation(summary = "Create a courier dispatch manifest batch from paired shipments")
    public ResponseEntity<DispatchBatchView> createDispatchBatch(
            @Valid @RequestBody CreateBatchRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createDispatchBatch(
                request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/batches/{batchId}/handover")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders') or hasAuthority('Process Commerce Order')")
    @Operation(summary = "Confirm courier pickup handover for a dispatch batch")
    public ResponseEntity<DispatchBatchView> confirmCourierHandover(
            @PathVariable String batchId,
            @Valid @RequestBody ConfirmHandoverRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.confirmCourierHandover(
                batchId, request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/{shipmentId}/return-intake")
    @PreAuthorize("hasAnyRole('VENDOR','VENDOR_ADMIN','VENDOR_MANAGEMENT_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN') or hasAuthority('Manage Commerce Orders') or hasAuthority('Process Commerce Order')")
    @Operation(summary = "Record seller Return / RTO intake condition and claim notes")
    public ResponseEntity<ShipmentView> intakeReturnRto(
            @PathVariable String shipmentId,
            @Valid @RequestBody ReturnIntakeRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.intakeReturnRto(
                shipmentId, request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @GetMapping("/field/run")
    @PreAuthorize("hasAnyRole('STAFF','DELIVERY_STAFF','FIELD_AGENT','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','VENDOR','VENDOR_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    @Operation(summary = "Fetch active field delivery load-scan items in the community")
    public ResponseEntity<List<FieldLoadScanItemView>> getFieldDeliveryRun(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.getFieldDeliveryRun(
                cid, ErpTenantGuard.requireUserId(principal), isAdmin(principal)));
    }

    @PostMapping("/field/load-scan")
    @PreAuthorize("hasAnyRole('STAFF','DELIVERY_STAFF','FIELD_AGENT','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','VENDOR','VENDOR_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    @Operation(summary = "Scan a parcel into the runner's active delivery run")
    public ResponseEntity<FieldLoadScanItemView> recordFieldLoadScan(
            @Valid @RequestBody FieldLoadScanRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.recordFieldLoadScan(
                request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/field/deliver")
    @PreAuthorize("hasAnyRole('STAFF','DELIVERY_STAFF','FIELD_AGENT','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','VENDOR','VENDOR_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    @Operation(summary = "Confirm field delivery using resident QR or OTP and proof details")
    public ResponseEntity<FieldActionResult> submitFieldDeliveryProof(
            @Valid @RequestBody FieldDeliveryProofRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.submitFieldDeliveryProof(
                request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    @PostMapping("/field/failed-attempt")
    @PreAuthorize("hasAnyRole('STAFF','DELIVERY_STAFF','FIELD_AGENT','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','VENDOR','VENDOR_ADMIN','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    @Operation(summary = "Record a failed delivery attempt and next action (RETRY, HOLD_AT_GATE, RETURN_TO_VENDOR)")
    public ResponseEntity<FieldActionResult> submitFieldFailedAttempt(
            @Valid @RequestBody FieldFailedAttemptRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.submitFieldFailedAttempt(
                request, cid, ErpTenantGuard.requireUserId(principal), callerName(principal), isAdmin(principal)));
    }

    private boolean isAdmin(UserPrincipal principal) {
        if (principal == null || principal.getAuthorities() == null) return false;
        return principal.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_ROLES::contains);
    }

    private String callerName(UserPrincipal principal) {
        if (principal == null) return "Mana User";
        if (principal.getUser() != null && principal.getUser().getFullName() != null) {
            return principal.getUser().getFullName();
        }
        return principal.getUsername() != null ? principal.getUsername() : "User #" + principal.getUserId();
    }
}
