package com.manacommunity.api.delivery.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.delivery.dto.ExpressBatchManifestResponse;
import com.manacommunity.api.delivery.dto.ExpressVerifyRequest;
import com.manacommunity.api.delivery.dto.ShipmentDtos.*;
import com.manacommunity.api.delivery.model.ShipmentBatchEntity;
import com.manacommunity.api.delivery.model.ShipmentEntity;
import com.manacommunity.api.delivery.model.ShipmentScanEventEntity;
import com.manacommunity.api.delivery.repository.ShipmentBatchRepository;
import com.manacommunity.api.delivery.repository.ShipmentRepository;
import com.manacommunity.api.delivery.repository.ShipmentScanEventRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.InvalidStateTransitionException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.fresh.vendor.model.FreshVendorStaff;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorStaffRepository;
import com.manacommunity.api.marketplace.entity.MarketHandoverPass;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.entity.MarketOrderItem;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ShipmentDispatchService {

    private static final Pattern INTERNAL_NOTE_PATTERN =
            Pattern.compile("\\b(awb|override|staff|crate|shelf)\\b", Pattern.CASE_INSENSITIVE);

    private static final Set<String> TERMINAL_STATUSES = Set.of("DELIVERED", "CANCELLED", "RETURN_RECEIVED");
    private static final Set<String> FIELD_ACTIVE_STATUSES = Set.of(
            "READY_FOR_PICKUP", "PICKED_UP", "IN_TRANSIT", "AT_GATE", "OUT_FOR_DELIVERY");

    private final ShipmentRepository shipmentRepository;
    private final ShipmentBatchRepository batchRepository;
    private final ShipmentScanEventRepository eventRepository;
    private final MarketOrderRepository marketOrderRepository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private FreshVendorStaffRepository freshVendorStaffRepository;

    @Autowired(required = false)
    private ExpressDeliveryPartnerService expressDeliveryPartnerService;

    @Autowired(required = false)
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    // ── Carrier configuration helpers ────────────────────────────────────────

    private String resolveCarrierName(String carrierCode, String explicitName) {
        if (explicitName != null && !explicitName.isBlank()) {
            return explicitName.trim();
        }
        if (carrierCode == null || carrierCode.isBlank()) {
            return "Mana Community Route";
        }
        return switch (carrierCode.trim().toUpperCase(Locale.ROOT)) {
            case "DELHIVERY" -> "Delhivery Surface";
            case "BLUEDART" -> "Blue Dart Express";
            case "EKART" -> "Ekart Logistics";
            case "MANA_INTERNAL" -> "Mana Community Route";
            default -> carrierCode.trim().toUpperCase(Locale.ROOT);
        };
    }

    // ── Vendor / Seller listings & MarketOrder sync ──────────────────────────

    @Transactional
    public List<ShipmentView> getVendorShipments(
            Long communityId,
            Long callerUserId,
            Long requestedVendorId,
            boolean isAdmin) {

        Set<Long> allowedVendorIds = resolveAllowedVendorIds(callerUserId);

        if (requestedVendorId != null) {
            if (!isAdmin && !allowedVendorIds.contains(requestedVendorId)) {
                throw new AccessDeniedException("Caller does not belong to vendor " + requestedVendorId);
            }
            syncMarketOrdersForSeller(requestedVendorId, communityId);
            List<ShipmentEntity> list = shipmentRepository
                    .findByCommunityIdAndVendorIdInOrderByCreatedAtDesc(communityId, List.of(requestedVendorId));
            return toViews(list, true);
        }

        if (isAdmin) {
            syncMarketOrdersForSeller(callerUserId, communityId);
            return toViews(shipmentRepository.findByCommunityIdOrderByCreatedAtDesc(communityId), true);
        }

        if (allowedVendorIds.isEmpty()) {
            return List.of();
        }
        for (Long vid : allowedVendorIds) {
            syncMarketOrdersForSeller(vid, communityId);
        }
        List<ShipmentEntity> list = shipmentRepository
                .findByCommunityIdAndVendorIdInOrderByCreatedAtDesc(communityId, allowedVendorIds);
        return toViews(list, true);
    }

    @Transactional
    public ShipmentView getShipmentByOrder(
            String orderRef,
            Long communityId,
            Long callerUserId,
            boolean isAdmin,
            boolean isStaff) {

        ShipmentEntity shipment = findByOrderRef(orderRef, communityId).orElseGet(() -> {
            Optional<MarketOrder> mo = resolveMarketOrder(orderRef, communityId);
            return mo.map(this::ensureShipmentForMarketOrder).orElse(null);
        });

        if (shipment == null) {
            throw new ResourceNotFoundException("Shipment", orderRef);
        }

        boolean isBuyer = shipment.getBuyerUserId() != null && shipment.getBuyerUserId().equals(callerUserId);
        boolean isVendor = isVendorOwner(callerUserId, shipment.getVendorId());
        if (!isAdmin && !isStaff && !isBuyer && !isVendor) {
            throw new AccessDeniedException("You do not have access to this shipment.");
        }

        boolean includeStaffDetails = isAdmin || isStaff || isVendor;
        return toView(shipment, loadEvents(shipment.getId()), includeStaffDetails);
    }

    @Transactional
    public ShipmentView createShipment(
            CreateShipmentRequest req,
            Long communityId,
            Long callerUserId,
            String callerName,
            boolean isAdmin) {

        Long vendorId = req.vendorId() != null ? req.vendorId() : callerUserId;
        if (!isAdmin && !isVendorOwner(callerUserId, vendorId)) {
            throw new AccessDeniedException("Caller cannot create shipments for vendor " + vendorId);
        }

        Optional<ShipmentEntity> existing = shipmentRepository.findByOrderIdAndCommunityId(req.orderId().trim(), communityId);
        if (existing.isPresent()) {
            return toView(existing.get(), loadEvents(existing.get().getId()), true);
        }

        String identityMode = "CARRIER_AWB".equalsIgnoreCase(req.identityMode()) ? "CARRIER_AWB" : "MANA_INTERNAL";
        String carrierCode = req.carrierCode() != null && !req.carrierCode().isBlank()
                ? req.carrierCode().trim().toUpperCase(Locale.ROOT)
                : ("CARRIER_AWB".equals(identityMode) ? "DELHIVERY" : "MANA_INTERNAL");
        String carrierName = resolveCarrierName(carrierCode, req.carrierName());

        String shipmentId = generateUid("SHP");
        String pkgToken = (req.packageQrToken() != null && !req.packageQrToken().isBlank())
                ? req.packageQrToken().trim().toUpperCase(Locale.ROOT)
                : "PKGQR-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String shortCode = "PKG-" + pkgToken.substring(Math.max(0, pkgToken.length() - 6));

        ShipmentEntity entity = ShipmentEntity.builder()
                .shipmentId(shipmentId)
                .orderId(req.orderId().trim())
                .orderNumber(req.orderNumber() != null && !req.orderNumber().isBlank() ? req.orderNumber().trim() : req.orderId().trim())
                .vendorId(vendorId)
                .vendorName(req.vendorName() != null && !req.vendorName().isBlank() ? req.vendorName().trim() : (callerName != null ? callerName : "Mana Vendor"))
                .communityId(communityId)
                .buyerUserId(req.buyerUserId())
                .identityMode(identityMode)
                .carrierCode(carrierCode)
                .carrierName(carrierName)
                .awbNumber(req.awbNumber() != null ? req.awbNumber().trim().toUpperCase(Locale.ROOT) : null)
                .packageQrToken(pkgToken)
                .packageShortCode(shortCode)
                .pairingState("UNPAIRED")
                .status("CONFIRMED")
                .orderStatus("CONFIRMED")
                .slaDeadline(LocalDateTime.now().plusHours(24))
                .destinationType(req.destinationType() != null && !req.destinationType().isBlank() ? req.destinationType().trim().toUpperCase(Locale.ROOT) : "COMMUNITY_GATE")
                .recipientName(req.recipientName().trim())
                .recipientFlat(req.recipientFlat().trim())
                .recipientPhone(req.recipientPhone())
                .deliveryWindow(req.deliveryWindow())
                .paymentMode("COD".equalsIgnoreCase(req.paymentMode()) ? "COD" : "PREPAID")
                .codAmount(req.codAmount() != null ? req.codAmount() : BigDecimal.ZERO)
                .perishable(req.perishable())
                .itemsJson(writeJson(req.items() != null ? req.items() : List.of()))
                .documentsJson("[]")
                .build();

        entity = shipmentRepository.save(entity);
        recordEvent(entity, "CONFIRMED", "Shipment created & confirmed", "PARTNER", callerUserId, callerName, null, null, null, false, null);
        return toView(entity, loadEvents(entity.getId()), true);
    }

    // ── Seller Order -> Pack -> Documents -> Dual Scan -> Batch -> Handover ──

    @Transactional
    public ShipmentView confirmOrder(String shipmentId, Long communityId, Long callerUserId, String callerName, boolean isAdmin) {
        ShipmentEntity entity = requireVendorShipment(shipmentId, communityId, callerUserId, isAdmin);
        if (TERMINAL_STATUSES.contains(entity.getStatus())) {
            throw new InvalidStateTransitionException("Shipment", entity.getStatus(), "CONFIRMED");
        }
        entity.setStatus("CONFIRMED");
        entity.setOrderStatus("CONFIRMED");
        entity = shipmentRepository.save(entity);
        recordEvent(entity, "CONFIRMED", "Order confirmed by seller", "PARTNER", callerUserId, callerName, null, null, null, false, null);
        return toView(entity, loadEvents(entity.getId()), true);
    }

    @Transactional
    public ShipmentView flagOrder(String shipmentId, FlagOrderRequest req, Long communityId, Long callerUserId, String callerName, boolean isAdmin) {
        ShipmentEntity entity = requireVendorShipment(shipmentId, communityId, callerUserId, isAdmin);
        String action = req.action().trim().toUpperCase(Locale.ROOT);
        String nextStatus;
        if ("REJECT".equals(action)) {
            nextStatus = "CANCELLED";
            entity.setOrderStatus("CANCELLED");
        } else if ("STOCK_ISSUE".equals(action)) {
            nextStatus = "ON_HOLD";
        } else {
            throw new InvalidInputException("Unsupported flag action: " + req.action());
        }
        entity.setStatus(nextStatus);
        entity.setStockFlaggedReason(req.reason().trim());
        entity = shipmentRepository.save(entity);
        recordEvent(entity, nextStatus, "REJECT".equals(action) ? "Order cancelled by seller" : "Shipment placed on hold",
                "PARTNER", callerUserId, callerName, null, null, req.reason().trim(), true, null);
        return toView(entity, loadEvents(entity.getId()), true);
    }

    @Transactional
    public ShipmentView savePackChecklist(String shipmentId, PackChecklistRequest req, Long communityId, Long callerUserId, String callerName, boolean isAdmin) {
        ShipmentEntity entity = requireVendorShipment(shipmentId, communityId, callerUserId, isAdmin);
        if (TERMINAL_STATUSES.contains(entity.getStatus())) {
            throw new InvalidStateTransitionException("Shipment", entity.getStatus(), "PACKED");
        }
        Set<String> packedIds = req.packedItemIds() != null ? new HashSet<>(req.packedItemIds()) : Set.of();
        List<ShipmentLineItemDto> items = readItems(entity.getItemsJson());
        List<ShipmentLineItemDto> updatedItems = new ArrayList<>(items.size());
        int packedCount = 0;
        for (ShipmentLineItemDto it : items) {
            boolean packed = packedIds.contains(it.id()) || packedIds.isEmpty();
            if (packed) packedCount++;
            updatedItems.add(new ShipmentLineItemDto(
                    it.id(), it.sku(), it.name(), it.variant(), it.quantity(),
                    packed ? it.quantity() : it.pickedQuantity(), it.unitPrice(),
                    it.batchNumber(), it.expiryDate(), it.requiresColdChain(), packed));
        }
        boolean allPacked = items.isEmpty() || packedCount == items.size();
        entity.setItemsJson(writeJson(updatedItems));
        entity.setColdChainVerified(req.coldChainVerified());
        if (Set.of("CONFIRMED", "PICKING", "PACKED").contains(entity.getStatus())) {
            entity.setStatus(allPacked ? "PACKED" : "PICKING");
        }
        entity = shipmentRepository.save(entity);
        recordEvent(entity, entity.getStatus(), allPacked ? "Parcel packed and sealed" : "Picking in progress",
                "PARTNER", callerUserId, callerName, null, null, null, false, null);
        return toView(entity, loadEvents(entity.getId()), true);
    }

    @Transactional
    public ShipmentView generatePaperwork(String shipmentId, GenerateDocumentRequest req, Long communityId, Long callerUserId, String callerName, boolean isAdmin) {
        ShipmentEntity entity = requireVendorShipment(shipmentId, communityId, callerUserId, isAdmin);
        String kind = req.documentKind().trim().toUpperCase(Locale.ROOT);
        String format = "A4".equalsIgnoreCase(req.format()) ? "A4" : "THERMAL_4X6";

        List<ShipmentDocumentDto> docs = new ArrayList<>(readDocuments(entity.getDocumentsJson()));
        int nextVersion = 1;
        for (int i = 0; i < docs.size(); i++) {
            ShipmentDocumentDto existing = docs.get(i);
            if (kind.equals(existing.kind()) && format.equals(existing.format())) {
                nextVersion = existing.version() + 1;
                docs.remove(i);
                break;
            }
        }
        docs.add(new ShipmentDocumentDto(
                kind, format, nextVersion, null, LocalDateTime.now().toString(), 0, null, null));
        entity.setDocumentsJson(writeJson(docs));

        if (Set.of("CONFIRMED", "PICKING", "PACKED").contains(entity.getStatus())) {
            entity.setStatus("LABEL_READY");
        }
        entity = shipmentRepository.save(entity);
        recordEvent(entity, entity.getStatus(), "Prepared document: " + kind.replace('_', ' '),
                "PARTNER", callerUserId, callerName, null, null, "Format: " + format, true, null);
        return toView(entity, loadEvents(entity.getId()), true);
    }

    @Transactional
    public ShipmentView recordPrintEvent(String shipmentId, PrintEventRequest req, Long communityId, Long callerUserId, String callerName, boolean isAdmin) {
        ShipmentEntity entity = requireVendorShipment(shipmentId, communityId, callerUserId, isAdmin);
        String kind = req.documentKind().trim().toUpperCase(Locale.ROOT);
        String format = "A4".equalsIgnoreCase(req.format()) ? "A4" : "THERMAL_4X6";
        int copies = Math.max(1, req.copies());
        String nowIso = LocalDateTime.now().toString();

        List<ShipmentDocumentDto> docs = new ArrayList<>(readDocuments(entity.getDocumentsJson()));
        boolean updatedExisting = false;
        for (int i = 0; i < docs.size(); i++) {
            ShipmentDocumentDto existing = docs.get(i);
            if (kind.equals(existing.kind()) && format.equals(existing.format())) {
                docs.set(i, new ShipmentDocumentDto(
                        existing.kind(), existing.format(), existing.version(), existing.documentUrl(),
                        existing.generatedAt(), existing.printCount() + copies, nowIso,
                        req.reprintReason() != null && !req.reprintReason().isBlank() ? req.reprintReason().trim() : existing.lastReprintReason()));
                updatedExisting = true;
                break;
            }
        }
        if (!updatedExisting) {
            docs.add(new ShipmentDocumentDto(kind, format, 1, null, nowIso, copies, nowIso, req.reprintReason()));
        }
        entity.setDocumentsJson(writeJson(docs));
        if (Set.of("CONFIRMED", "PICKING", "PACKED", "LABEL_READY").contains(entity.getStatus())) {
            entity.setStatus("SCAN_REQUIRED");
        }
        entity = shipmentRepository.save(entity);
        String note = "Printed " + copies + "x " + kind + " (" + format + ")"
                + (req.reprintReason() != null && !req.reprintReason().isBlank() ? " — reason: " + req.reprintReason().trim() : "");
        recordEvent(entity, entity.getStatus(), "Label / document printed", "PARTNER", callerUserId, callerName, null, null, note, true, null);
        return toView(entity, loadEvents(entity.getId()), true);
    }

    @Transactional
    public ShipmentView pairDualScan(String shipmentId, PairDualScanRequest req, Long communityId, Long callerUserId, String callerName, boolean isAdmin) {
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            Optional<ShipmentScanEventEntity> replay = eventRepository.findByIdempotencyKey(req.idempotencyKey().trim());
            if (replay.isPresent()) {
                ShipmentEntity existing = requireVendorShipment(replay.get().getShipmentId(), communityId, callerUserId, isAdmin);
                return toView(existing, loadEvents(existing.getId()), true);
            }
        }

        ShipmentEntity entity = requireVendorShipment(shipmentId, communityId, callerUserId, isAdmin);
        if ("CANCELLED".equals(entity.getStatus()) || "DELIVERED".equals(entity.getStatus())) {
            throw new InvalidStateTransitionException("Shipment", entity.getStatus(), "READY_FOR_PICKUP");
        }
        if ("PAIRED".equals(entity.getPairingState())) {
            throw new InvalidInputException("Shipment " + entity.getShipmentId() + " is already dual-scan paired.");
        }

        String primaryCode = req.awbOrShipmentCode().trim().toUpperCase(Locale.ROOT);
        String pkgCode = req.packageQrToken().trim().toUpperCase(Locale.ROOT);
        String scannerMode = normalizeScannerMode(req.scannerMode());

        if ("MANUAL_OVERRIDE".equals(scannerMode) && (req.overrideReason() == null || req.overrideReason().isBlank())) {
            throw new InvalidInputException("Manual override requires an audit overrideReason.");
        }

        String expectedPrimary = ("CARRIER_AWB".equals(entity.getIdentityMode()) && entity.getAwbNumber() != null && !entity.getAwbNumber().isBlank()
                ? entity.getAwbNumber()
                : entity.getShipmentId()).toUpperCase(Locale.ROOT);
        String expectedPkg = entity.getPackageQrToken().toUpperCase(Locale.ROOT);

        if (primaryCode.equals(expectedPkg)) {
            entity.setPairingState("MISMATCH");
            shipmentRepository.save(entity);
            throw new InvalidInputException("Scan the shipping label AWB or Mana Shipment ID first, then scan the package QR.");
        }
        if (!primaryCode.equals(expectedPrimary)) {
            entity.setPairingState("MISMATCH");
            shipmentRepository.save(entity);
            throw new InvalidInputException("Expected " + expectedPrimary + ", but received " + primaryCode + ".");
        }
        if (pkgCode.equals(expectedPrimary)) {
            entity.setPairingState("DUPLICATE");
            shipmentRepository.save(entity);
            throw new InvalidInputException("AWB was scanned twice. Scan the unique Package QR on the pouch.");
        }
        if (!pkgCode.equals(expectedPkg)) {
            entity.setPairingState("MISMATCH");
            shipmentRepository.save(entity);
            throw new InvalidInputException("Package QR mismatch. Expected " + expectedPkg + ", got " + pkgCode + ".");
        }

        shipmentRepository.findByCommunityIdAndPackageQrTokenIgnoreCase(communityId, pkgCode)
                .filter(other -> !other.getId().equals(entity.getId()) && "PAIRED".equals(other.getPairingState()))
                .ifPresent(other -> {
                    throw new InvalidInputException("Package QR " + pkgCode + " is already paired to " + other.getOrderNumber());
                });

        entity.setPairingState("PAIRED");
        if (Set.of("CONFIRMED", "PICKING", "PACKED", "LABEL_READY", "SCAN_REQUIRED").contains(entity.getStatus())) {
            entity.setStatus("READY_FOR_PICKUP");
        }
        ShipmentEntity saved = shipmentRepository.save(entity);

        String auditNote = "AWB/ID " + expectedPrimary + " paired with " + expectedPkg
                + (req.overrideReason() != null && !req.overrideReason().isBlank() ? " (override: " + req.overrideReason().trim() + ")" : "");
        recordEvent(saved, saved.getStatus(), "Parcel verified & ready for pickup",
                "PARTNER", callerUserId, callerName, scannerMode, null,
                auditNote, true,
                req.idempotencyKey() != null && !req.idempotencyKey().isBlank() ? req.idempotencyKey().trim() : null);

        return toView(saved, loadEvents(saved.getId()), true);
    }

    @Transactional
    public DispatchBatchView createDispatchBatch(
            CreateBatchRequest req,
            Long communityId,
            Long callerUserId,
            String callerName,
            boolean isAdmin) {

        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            Optional<ShipmentBatchEntity> replay = batchRepository.findByIdempotencyKey(req.idempotencyKey().trim());
            if (replay.isPresent() && communityId.equals(replay.get().getCommunityId())) {
                return toBatchView(replay.get());
            }
        }

        List<ShipmentEntity> shipments = shipmentRepository.findByCommunityIdAndShipmentIdIn(communityId, req.shipmentIds());
        if (shipments.size() != new HashSet<>(req.shipmentIds()).size()) {
            throw new ResourceNotFoundException("One or more shipments were not found in this community.");
        }

        for (ShipmentEntity s : shipments) {
            if (!isAdmin && !isVendorOwner(callerUserId, s.getVendorId())) {
                throw new AccessDeniedException("Cannot batch shipment owned by another vendor: " + s.getShipmentId());
            }
            if (!"PAIRED".equals(s.getPairingState())) {
                throw new InvalidInputException("Shipment " + s.getOrderNumber() + " must complete Dual Scan before batching.");
            }
            if (Set.of("ON_HOLD", "DISPUTED", "CANCELLED").contains(s.getStatus())) {
                throw new InvalidInputException("Shipment " + s.getOrderNumber() + " is in state " + s.getStatus() + " and cannot be batched.");
            }
        }

        ShipmentEntity first = shipments.get(0);
        String carrierCode = req.carrierCode() != null && !req.carrierCode().isBlank()
                ? req.carrierCode().trim().toUpperCase(Locale.ROOT)
                : (first.getCarrierCode() != null ? first.getCarrierCode() : "MANA_INTERNAL");
        String carrierName = resolveCarrierName(carrierCode, null);
        String batchId = generateUid("BAT");
        String manifestCode = "EXP-B-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMdd"))
                + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);

        BigDecimal totalCod = shipments.stream()
                .filter(s -> "COD".equalsIgnoreCase(s.getPaymentMode()))
                .map(s -> s.getCodAmount() != null ? s.getCodAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        ShipmentBatchEntity batch = ShipmentBatchEntity.builder()
                .batchId(batchId)
                .manifestCode(manifestCode)
                .communityId(communityId)
                .vendorId(first.getVendorId())
                .vendorName(first.getVendorName())
                .routeLabel(req.routeLabel() != null && !req.routeLabel().isBlank() ? req.routeLabel().trim() : "Community Main Route")
                .carrierCode(carrierCode)
                .carrierName(carrierName)
                .requiredCount(shipments.size())
                .scannedCount(shipments.size())
                .exceptionCount(0)
                .totalCodAmount(totalCod)
                .status("READY_FOR_PICKUP")
                .idempotencyKey(req.idempotencyKey() != null && !req.idempotencyKey().isBlank() ? req.idempotencyKey().trim() : null)
                .build();
        batch = batchRepository.save(batch);

        for (ShipmentEntity s : shipments) {
            s.setBatchId(batchId);
            shipmentRepository.save(s);
            recordEvent(s, s.getStatus(), "Added to dispatch manifest " + manifestCode,
                    "PARTNER", callerUserId, callerName, null, null, null, true, null);
        }

        return toBatchView(batch);
    }

    @Transactional
    public DispatchBatchView confirmCourierHandover(
            String batchId,
            ConfirmHandoverRequest req,
            Long communityId,
            Long callerUserId,
            String callerName,
            boolean isAdmin) {

        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            Optional<ShipmentBatchEntity> replay = batchRepository.findByHandoverIdempotencyKey(req.idempotencyKey().trim());
            if (replay.isPresent() && communityId.equals(replay.get().getCommunityId())) {
                return toBatchView(replay.get());
            }
        }

        ShipmentBatchEntity batch = batchRepository.findByBatchIdAndCommunityId(batchId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DispatchBatch", batchId));

        if (!isAdmin && !isVendorOwner(callerUserId, batch.getVendorId())) {
            throw new AccessDeniedException("Cannot confirm handover for another vendor's batch.");
        }
        if ("HANDED_OVER".equals(batch.getStatus()) || "RECONCILED".equals(batch.getStatus())) {
            return toBatchView(batch);
        }

        batch.setStatus("HANDED_OVER");
        batch.setPickupAgentName(req.pickupAgentName().trim());
        batch.setPickupAgentDeviceId(req.pickupAgentDeviceId() != null ? req.pickupAgentDeviceId().trim() : null);
        batch.setHandoverNotes(req.notes() != null ? req.notes().trim() : null);
        batch.setHandedOverAt(LocalDateTime.now());
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            batch.setHandoverIdempotencyKey(req.idempotencyKey().trim());
        }
        batch = batchRepository.save(batch);

        List<ShipmentEntity> children = shipmentRepository.findByCommunityIdAndBatchIdOrderByCreatedAtAsc(communityId, batch.getBatchId());
        for (ShipmentEntity s : children) {
            if ("READY_FOR_PICKUP".equals(s.getStatus())) {
                s.setStatus("PICKED_UP");
                s.setOrderStatus("SHIPPED");
                shipmentRepository.save(s);
                syncMarketOrderStatus(s.getMarketOrderId(), MarketOrder.OrderStatus.SHIPPED);
            }
            recordEvent(s, s.getStatus(), "Handed over to " + batch.getPickupAgentName(),
                    "PARTNER", callerUserId, callerName, null, batch.getRouteLabel(), req.notes(), false, null);
        }

        return toBatchView(batch);
    }

    @Transactional
    public ShipmentView intakeReturnRto(
            String shipmentId,
            ReturnIntakeRequest req,
            Long communityId,
            Long callerUserId,
            String callerName,
            boolean isAdmin) {

        ShipmentEntity entity = requireVendorShipment(shipmentId, communityId, callerUserId, isAdmin);
        String condition = req.condition().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("SEALED", "OPENED", "DAMAGED").contains(condition)) {
            throw new InvalidInputException("Invalid return condition: " + req.condition());
        }

        String nextStatus = "DAMAGED".equals(condition) ? "DISPUTED" : "RETURN_RECEIVED";
        entity.setReturnCondition(condition);
        entity.setReturnNotes(req.notes() != null ? req.notes().trim() : null);
        entity.setStatus(nextStatus);
        entity = shipmentRepository.save(entity);

        recordEvent(entity, nextStatus,
                "DAMAGED".equals(condition) ? "Return received (disputed — damaged/tampered)" : "Return received by seller",
                "PARTNER", callerUserId, callerName, null, null, req.notes(), false, null);
        return toView(entity, loadEvents(entity.getId()), true);
    }

    // ── Field Delivery Endpoints ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<FieldLoadScanItemView> getFieldDeliveryRun(Long communityId, Long callerUserId, boolean isAdmin) {
        List<ShipmentEntity> active = shipmentRepository.findByCommunityIdAndStatusInOrderBySlaDeadlineAsc(
                communityId, FIELD_ACTIVE_STATUSES);
        return active.stream()
                .filter(s -> isAdmin || s.getFieldAssigneeUserId() == null || s.getFieldAssigneeUserId().equals(callerUserId))
                .map(this::toFieldLoadItem)
                .toList();
    }

    @Transactional
    public FieldLoadScanItemView recordFieldLoadScan(
            FieldLoadScanRequest req,
            Long communityId,
            Long callerUserId,
            String callerName,
            boolean isAdmin) {

        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            Optional<ShipmentScanEventEntity> replay = eventRepository.findByIdempotencyKey(req.idempotencyKey().trim());
            if (replay.isPresent()) {
                ShipmentEntity existing = requireShipmentInCommunity(replay.get().getShipmentId(), communityId);
                return toFieldLoadItem(existing);
            }
        }

        ShipmentEntity entity = requireShipmentInCommunity(req.shipmentId().trim(), communityId);
        if (!isAdmin && entity.getFieldAssigneeUserId() != null && !entity.getFieldAssigneeUserId().equals(callerUserId)) {
            throw new AccessDeniedException("Shipment is already assigned to another delivery runner.");
        }

        String code = req.scannedCode().trim().toUpperCase(Locale.ROOT);
        boolean matches = code.equalsIgnoreCase(entity.getShipmentId())
                || code.equalsIgnoreCase(entity.getOrderNumber())
                || code.equalsIgnoreCase(entity.getPackageQrToken())
                || (entity.getAwbNumber() != null && code.equalsIgnoreCase(entity.getAwbNumber()));
        if (!matches) {
            throw new InvalidInputException("Scanned code does not match shipment " + entity.getOrderNumber());
        }

        entity.setFieldAssigneeUserId(callerUserId);
        entity.setLoadState("SCANNED");
        entity.setLoadedAt(LocalDateTime.now());
        if (Set.of("READY_FOR_PICKUP", "PICKED_UP", "IN_TRANSIT", "AT_GATE").contains(entity.getStatus())) {
            entity.setStatus("OUT_FOR_DELIVERY");
        }
        entity = shipmentRepository.save(entity);
        recordEvent(entity, entity.getStatus(), "Out for delivery",
                "FIELD", callerUserId, callerName, normalizeScannerMode(req.scannerMode()), null, null, false,
                req.idempotencyKey() != null && !req.idempotencyKey().isBlank() ? req.idempotencyKey().trim() : null);

        return toFieldLoadItem(entity);
    }

    @Transactional
    public FieldActionResult submitFieldDeliveryProof(
            FieldDeliveryProofRequest req,
            Long communityId,
            Long callerUserId,
            String callerName,
            boolean isAdmin) {

        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            Optional<ShipmentScanEventEntity> replay = eventRepository.findByIdempotencyKey(req.idempotencyKey().trim());
            if (replay.isPresent()) {
                return new FieldActionResult("DELIVERED", true);
            }
        }

        ShipmentEntity entity = requireShipmentInCommunity(req.shipmentId().trim(), communityId);
        if (!isAdmin && entity.getFieldAssigneeUserId() != null && !entity.getFieldAssigneeUserId().equals(callerUserId)) {
            throw new AccessDeniedException("Shipment is assigned to another delivery runner.");
        }
        if ("CANCELLED".equals(entity.getStatus())) {
            throw new InvalidStateTransitionException("Shipment", entity.getStatus(), "DELIVERED");
        }

        String mode = req.verificationMode().trim().toUpperCase(Locale.ROOT);
        String token = req.tokenOrOtp().trim();
        if ("QR".equals(mode)) {
            MarketHandoverPass pass = null;
            if (entity.getMarketOrderId() != null) {
                MarketOrder mo = marketOrderRepository.findById(entity.getMarketOrderId()).orElse(null);
                pass = mo != null ? mo.getHandoverPass() : null;
            }
            boolean matchesQr = token.equalsIgnoreCase(entity.getPackageQrToken())
                    || token.equalsIgnoreCase(entity.getShipmentId())
                    || (pass != null && pass.getPassQrCode() != null && token.equalsIgnoreCase(pass.getPassQrCode()));
            if (!matchesQr) {
                throw new InvalidInputException("Invalid delivery QR token for shipment " + entity.getOrderNumber());
            }
        } else if ("OTP".equals(mode)) {
            if (entity.getMarketOrderId() != null) {
                MarketOrder mo = marketOrderRepository.findById(entity.getMarketOrderId()).orElse(null);
                MarketHandoverPass pass = mo != null ? mo.getHandoverPass() : null;
                if (pass != null && pass.getOtpPinHash() != null && passwordEncoder != null
                        && !passwordEncoder.matches(token, pass.getOtpPinHash())) {
                    throw new InvalidInputException("Incorrect delivery OTP for order " + entity.getOrderNumber());
                }
            } else if (token.length() < 4) {
                throw new InvalidInputException("Delivery OTP must be at least 4 characters.");
            }
        } else {
            throw new InvalidInputException("verificationMode must be QR or OTP.");
        }

        entity.setStatus("DELIVERED");
        entity.setOrderStatus("DELIVERED");
        entity.setDeliveredAt(LocalDateTime.now());
        entity.setProofPhotoUri(req.proofPhotoUri());
        entity.setRecipientRelation(req.recipientRelation().trim().toUpperCase(Locale.ROOT));
        entity.setCodCollectedAmount(req.codCollectedAmount());
        entity = shipmentRepository.save(entity);
        syncMarketOrderStatus(entity.getMarketOrderId(), MarketOrder.OrderStatus.DELIVERED);

        String note = "Handed to " + req.recipientName().trim() + " (" + entity.getRecipientRelation() + ")";
        recordEvent(entity, "DELIVERED", "Delivered",
                "FIELD", callerUserId, callerName, "QR".equals(mode) ? "CAMERA" : "MANUAL_OVERRIDE",
                entity.getRecipientFlat(), note, false,
                req.idempotencyKey() != null && !req.idempotencyKey().isBlank() ? req.idempotencyKey().trim() : null);

        return new FieldActionResult("DELIVERED", true);
    }

    @Transactional
    public FieldActionResult submitFieldFailedAttempt(
            FieldFailedAttemptRequest req,
            Long communityId,
            Long callerUserId,
            String callerName,
            boolean isAdmin) {

        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            Optional<ShipmentScanEventEntity> replay = eventRepository.findByIdempotencyKey(req.idempotencyKey().trim());
            if (replay.isPresent()) {
                return new FieldActionResult(replay.get().getStatus(), true);
            }
        }

        ShipmentEntity entity = requireShipmentInCommunity(req.shipmentId().trim(), communityId);
        if (!isAdmin && entity.getFieldAssigneeUserId() != null && !entity.getFieldAssigneeUserId().equals(callerUserId)) {
            throw new AccessDeniedException("Shipment is assigned to another delivery runner.");
        }

        String nextAction = req.nextAction().trim().toUpperCase(Locale.ROOT);
        String nextStatus = switch (nextAction) {
            case "HOLD_AT_GATE" -> "AT_GATE";
            case "RETURN_TO_VENDOR" -> "RETURN_INITIATED";
            default -> "FAILED_ATTEMPT";
        };

        entity.setAttemptCount(entity.getAttemptCount() + 1);
        entity.setFailureReason(req.reasonCode().trim().toUpperCase(Locale.ROOT) + ": " + req.notes().trim());
        entity.setStatus(nextStatus);
        entity = shipmentRepository.save(entity);

        recordEvent(entity, nextStatus,
                "HOLD_AT_GATE".equals(nextAction) ? "Held at community gate"
                        : ("RETURN_TO_VENDOR".equals(nextAction) ? "Return to seller initiated" : "Delivery attempt failed"),
                "FIELD", callerUserId, callerName, null, entity.getRecipientFlat(),
                req.reasonCode().trim(), false,
                req.idempotencyKey() != null && !req.idempotencyKey().isBlank() ? req.idempotencyKey().trim() : null);

        return new FieldActionResult(nextStatus, true);
    }

    // ── Operations Gate Batch Verification (/v1/express-delivery/batches/verify) ─

    @Transactional
    public BatchVerifyResponse verifyBatchManifestForOps(
            BatchVerifyRequest req,
            Long communityId,
            Long callerUserId,
            String callerName) {

        String code = req.manifestCode() != null && !req.manifestCode().isBlank()
                ? req.manifestCode().trim()
                : (req.entryCode() != null ? req.entryCode().trim() : "");
        if (code.isBlank()) {
            throw new InvalidInputException("manifestCode or entryCode is required.");
        }

        Optional<ShipmentBatchEntity> batchOpt = batchRepository.findByManifestCodeIgnoreCaseAndCommunityId(code, communityId);
        if (batchOpt.isPresent()) {
            ShipmentBatchEntity batch = batchOpt.get();
            if ("READY_FOR_PICKUP".equals(batch.getStatus()) || "HANDED_OVER".equals(batch.getStatus())) {
                batch.setStatus("AT_GATE");
                batch = batchRepository.save(batch);
                List<ShipmentEntity> children = shipmentRepository
                        .findByCommunityIdAndBatchIdOrderByCreatedAtAsc(communityId, batch.getBatchId());
                for (ShipmentEntity s : children) {
                    if (Set.of("READY_FOR_PICKUP", "PICKED_UP", "IN_TRANSIT").contains(s.getStatus())) {
                        s.setStatus("AT_GATE");
                        shipmentRepository.save(s);
                        recordEvent(s, "AT_GATE", "Arrived at community gate",
                                "GATE", callerUserId, callerName, "CAMERA", req.gateId(), null, false, null);
                    }
                }
            }
            return new BatchVerifyResponse(
                    true, true, batch.getManifestCode(), batch.getStatus(),
                    batch.getRequiredCount(), batch.getScannedCount(),
                    "Batch manifest verified: " + batch.getScannedCount() + "/" + batch.getRequiredCount() + " parcels.");
        }

        if (expressDeliveryPartnerService != null) {
            try {
                ExpressBatchManifestResponse expressRes = expressDeliveryPartnerService.verifyBatchManifest(
                        ExpressVerifyRequest.builder().entryCode(code).communityId(communityId).gateId(req.gateId()).build());
                return new BatchVerifyResponse(
                        Boolean.TRUE.equals(expressRes.getSuccess()),
                        Boolean.TRUE.equals(expressRes.getAllowed()),
                        expressRes.getManifestCode() != null ? expressRes.getManifestCode() : code,
                        expressRes.getStatus() != null ? expressRes.getStatus().name() : "UNKNOWN",
                        expressRes.getTotalPackages() != null ? expressRes.getTotalPackages() : 0,
                        expressRes.getDeliveredPackages() != null ? expressRes.getDeliveredPackages() : 0,
                        expressRes.getMessage() != null ? expressRes.getMessage() : "Checked express manifest.");
            } catch (Exception ex) {
                log.debug("Express batch lookup skipped for code={}: {}", code, ex.getMessage());
            }
        }

        return new BatchVerifyResponse(false, false, code, "NOT_FOUND", 0, 0,
                "No dispatch batch or express manifest found for code: " + code);
    }

    // ── Internal helpers ─────────────────────────────────────────────────────

    private Set<Long> resolveAllowedVendorIds(Long userId) {
        Set<Long> ids = new LinkedHashSet<>();
        if (userId != null) {
            ids.add(userId);
            if (freshVendorStaffRepository != null) {
                for (FreshVendorStaff staff : freshVendorStaffRepository.findByUserIdAndIsActiveTrue(userId)) {
                    if (staff.getVendor() != null && staff.getVendor().getId() != null) {
                        ids.add(staff.getVendor().getId());
                    }
                }
            }
        }
        return ids;
    }

    private boolean isVendorOwner(Long userId, Long vendorId) {
        if (userId == null || vendorId == null) return false;
        if (userId.equals(vendorId)) return true;
        return freshVendorStaffRepository != null
                && freshVendorStaffRepository.existsByVendorIdAndUserIdAndIsActiveTrue(vendorId, userId);
    }

    private ShipmentEntity requireShipmentInCommunity(String shipmentId, Long communityId) {
        return shipmentRepository.findByShipmentIdAndCommunityId(shipmentId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment", shipmentId));
    }

    private ShipmentEntity requireVendorShipment(String shipmentId, Long communityId, Long callerUserId, boolean isAdmin) {
        ShipmentEntity entity = requireShipmentInCommunity(shipmentId, communityId);
        if (!isAdmin && !isVendorOwner(callerUserId, entity.getVendorId())) {
            throw new AccessDeniedException("You do not have permission to manage shipment " + shipmentId);
        }
        return entity;
    }

    private Optional<ShipmentEntity> findByOrderRef(String orderRef, Long communityId) {
        String trimmed = orderRef.trim();
        Optional<ShipmentEntity> byOrderId = shipmentRepository.findByOrderIdAndCommunityId(trimmed, communityId);
        if (byOrderId.isPresent()) return byOrderId;
        Optional<ShipmentEntity> byOrderNum = shipmentRepository.findByOrderNumberAndCommunityId(trimmed, communityId);
        if (byOrderNum.isPresent()) return byOrderNum;
        try {
            long moId = Long.parseLong(trimmed);
            return shipmentRepository.findByMarketOrderIdAndCommunityId(moId, communityId);
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
    }

    private Optional<MarketOrder> resolveMarketOrder(String orderRef, Long communityId) {
        String trimmed = orderRef.trim();
        try {
            long moId = Long.parseLong(trimmed);
            return marketOrderRepository.findById(moId)
                    .filter(o -> o.getCommunity() != null && communityId.equals(o.getCommunity().getId()));
        } catch (NumberFormatException ignored) {
            return marketOrderRepository.findByOrderNumber(trimmed)
                    .filter(o -> o.getCommunity() != null && communityId.equals(o.getCommunity().getId()));
        }
    }

    private void syncMarketOrdersForSeller(Long sellerUserId, Long communityId) {
        if (sellerUserId == null || communityId == null) return;
        try {
            var page = marketOrderRepository.findBySellerIdAndCommunityId(
                    sellerUserId, communityId, PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "createdAt")));
            for (MarketOrder mo : page.getContent()) {
                if (mo.getStatus() == MarketOrder.OrderStatus.CANCELLED || mo.getStatus() == MarketOrder.OrderStatus.REFUNDED) {
                    continue;
                }
                if (shipmentRepository.findByMarketOrderIdAndCommunityId(mo.getId(), communityId).isEmpty()) {
                    ensureShipmentForMarketOrder(mo);
                }
            }
        } catch (Exception ex) {
            log.debug("MarketOrder lazy sync skipped for seller={} community={}: {}", sellerUserId, communityId, ex.getMessage());
        }
    }

    private ShipmentEntity ensureShipmentForMarketOrder(MarketOrder mo) {
        Long cid = mo.getCommunity().getId();
        return shipmentRepository.findByMarketOrderIdAndCommunityId(mo.getId(), cid).orElseGet(() -> {
            String shipmentId = "SHP-MKT-" + mo.getId();
            String pkgToken = "PKGQR-MKT-" + mo.getId() + "-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);
            AppUser buyer = mo.getBuyer();
            AppUser seller = mo.getSeller();
            List<ShipmentLineItemDto> items = new ArrayList<>();
            if (mo.getItems() != null) {
                for (MarketOrderItem item : mo.getItems()) {
                    String title = item.getListing() != null ? item.getListing().getTitle() : "Marketplace Item";
                    String sku = item.getListing() != null ? "MKT-" + item.getListing().getId() : "MKT";
                    items.add(new ShipmentLineItemDto(
                            String.valueOf(item.getId()), sku, title, null,
                            item.getQuantity() != null ? item.getQuantity() : 1, 0,
                            item.getUnitPrice() != null ? item.getUnitPrice().doubleValue() : 0.0,
                            null, null, false, false));
                }
            }
            boolean cod = mo.getPaymentMethod() == MarketOrder.PaymentMethod.CASH_ON_HANDOVER;
            String flat = buyer != null && buyer.getFlatNo() != null && !buyer.getFlatNo().isBlank()
                    ? buyer.getFlatNo()
                    : (mo.getDeliveryAddress() != null && !mo.getDeliveryAddress().isBlank() ? mo.getDeliveryAddress() : "Community Member");
            String status = switch (mo.getStatus()) {
                case PROCESSING -> "PICKING";
                case SHIPPED -> "IN_TRANSIT";
                case DELIVERED, COMPLETED -> "DELIVERED";
                case CANCELLED, REFUNDED -> "CANCELLED";
                default -> "CONFIRMED";
            };
            String destType = switch (mo.getDeliveryMode() != null ? mo.getDeliveryMode() : MarketOrder.DeliveryMode.DOORSTEP) {
                case CLUBHOUSE_PICKUP -> "CLUBHOUSE_HUB";
                case GATE_HANDOVER -> "COMMUNITY_GATE";
                case DOORSTEP -> "DOORSTEP";
            };
            ShipmentEntity entity = ShipmentEntity.builder()
                    .shipmentId(shipmentId)
                    .orderId(String.valueOf(mo.getId()))
                    .orderNumber(mo.getOrderNumber())
                    .marketOrderId(mo.getId())
                    .communityId(cid)
                    .vendorId(seller.getId())
                    .vendorName(seller.getFullName() != null ? seller.getFullName() : seller.getEmail())
                    .buyerUserId(buyer != null ? buyer.getId() : null)
                    .identityMode("MANA_INTERNAL")
                    .carrierCode("MANA_INTERNAL")
                    .carrierName("Mana Community Route")
                    .packageQrToken(pkgToken)
                    .packageShortCode("MKT-" + mo.getId())
                    .pairingState("UNPAIRED")
                    .status(status)
                    .orderStatus(mo.getStatus().name())
                    .slaDeadline(mo.getCreatedAt() != null ? mo.getCreatedAt().plusHours(24) : LocalDateTime.now().plusHours(24))
                    .destinationType(destType)
                    .recipientName(buyer != null && buyer.getFullName() != null ? buyer.getFullName() : "Resident")
                    .recipientFlat(flat)
                    .recipientPhone(buyer != null ? buyer.getPhone() : null)
                    .paymentMode(cod ? "COD" : "PREPAID")
                    .codAmount(cod && mo.getTotalAmount() != null ? mo.getTotalAmount() : BigDecimal.ZERO)
                    .itemsJson(writeJson(items))
                    .documentsJson("[]")
                    .build();
            entity = shipmentRepository.save(entity);
            recordEvent(entity, status, "Order synced for dispatch", "SYSTEM", null, "Mana System", null, null, null, false, null);
            return entity;
        });
    }

    private void syncMarketOrderStatus(Long marketOrderId, MarketOrder.OrderStatus target) {
        if (marketOrderId == null) return;
        marketOrderRepository.findById(marketOrderId).ifPresent(mo -> {
            if (target == MarketOrder.OrderStatus.SHIPPED
                    && (mo.getStatus() == MarketOrder.OrderStatus.CONFIRMED || mo.getStatus() == MarketOrder.OrderStatus.PROCESSING)) {
                mo.setStatus(MarketOrder.OrderStatus.SHIPPED);
                marketOrderRepository.save(mo);
            } else if (target == MarketOrder.OrderStatus.DELIVERED
                    && mo.getStatus() == MarketOrder.OrderStatus.SHIPPED) {
                mo.setStatus(MarketOrder.OrderStatus.DELIVERED);
                marketOrderRepository.save(mo);
            }
        });
    }

    private String normalizeScannerMode(String mode) {
        if (mode == null) return "KEYBOARD_WEDGE";
        String upper = mode.trim().toUpperCase(Locale.ROOT);
        return Set.of("CAMERA", "KEYBOARD_WEDGE", "MANUAL_OVERRIDE").contains(upper) ? upper : "KEYBOARD_WEDGE";
    }

    private String generateUid(String prefix) {
        return prefix + "-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMddHHmm"))
                + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);
    }

    private void recordEvent(
            ShipmentEntity shipment,
            String status,
            String label,
            String actorRole,
            Long actorUserId,
            String actorName,
            String scannerMode,
            String locationLabel,
            String note,
            boolean staffOnly,
            String idempotencyKey) {
        ShipmentScanEventEntity ev = ShipmentScanEventEntity.builder()
                .eventUid(generateUid("EVT"))
                .shipmentPkId(shipment.getId())
                .shipmentId(shipment.getShipmentId())
                .status(status)
                .label(label)
                .actorRole(actorRole)
                .actorUserId(actorUserId)
                .actorName(actorName)
                .scannerMode(scannerMode)
                .locationLabel(locationLabel)
                .occurredAt(LocalDateTime.now())
                .note(note)
                .staffOnly(staffOnly)
                .idempotencyKey(idempotencyKey)
                .build();
        eventRepository.save(ev);
    }

    private List<ShipmentScanEventEntity> loadEvents(Long shipmentPkId) {
        return eventRepository.findByShipmentPkIdOrderByOccurredAtAscIdAsc(shipmentPkId);
    }

    private List<ShipmentView> toViews(List<ShipmentEntity> list, boolean includeStaffDetails) {
        if (list.isEmpty()) return List.of();
        List<Long> pkIds = list.stream().map(ShipmentEntity::getId).toList();
        Map<Long, List<ShipmentScanEventEntity>> byPk = eventRepository
                .findByShipmentPkIdInOrderByOccurredAtAscIdAsc(pkIds)
                .stream()
                .collect(Collectors.groupingBy(ShipmentScanEventEntity::getShipmentPkId));
        return list.stream()
                .map(s -> toView(s, byPk.getOrDefault(s.getId(), List.of()), includeStaffDetails))
                .toList();
    }

    private ShipmentView toView(ShipmentEntity s, List<ShipmentScanEventEntity> rawEvents, boolean includeStaffDetails) {
        List<ShipmentScanEventDto> eventDtos = rawEvents.stream()
                .filter(ev -> includeStaffDetails || !ev.isStaffOnly())
                .map(ev -> {
                    String safeNote = ev.getNote();
                    if (!includeStaffDetails && safeNote != null && INTERNAL_NOTE_PATTERN.matcher(safeNote).find()) {
                        safeNote = null;
                    }
                    return new ShipmentScanEventDto(
                            ev.getEventUid(),
                            ev.getShipmentId(),
                            ev.getStatus(),
                            ev.getLabel(),
                            ev.getActorRole(),
                            includeStaffDetails ? ev.getActorName() : null,
                            includeStaffDetails ? ev.getScannerMode() : null,
                            ev.getLocationLabel(),
                            ev.getOccurredAt() != null ? ev.getOccurredAt().toString() : LocalDateTime.now().toString(),
                            safeNote,
                            ev.isStaffOnly());
                })
                .toList();

        return new ShipmentView(
                s.getShipmentId(),
                s.getOrderId(),
                s.getOrderNumber(),
                s.getSuborderId(),
                s.getVendorId(),
                s.getVendorName(),
                s.getCommunityId(),
                s.getRouteId(),
                s.getBatchId(),
                s.getIdentityMode(),
                s.getCarrierCode(),
                s.getCarrierName(),
                includeStaffDetails ? s.getAwbNumber() : null,
                includeStaffDetails ? s.getPackageQrToken() : "",
                s.getPackageShortCode(),
                s.getPairingState(),
                s.getStatus(),
                s.getOrderStatus(),
                s.getSlaDeadline() != null ? s.getSlaDeadline().toString() : LocalDateTime.now().toString(),
                s.getDestinationType(),
                s.getRecipientName(),
                s.getRecipientFlat(),
                includeStaffDetails ? s.getRecipientPhone() : null,
                s.getDeliveryWindow(),
                s.getPaymentMode(),
                s.getCodAmount() != null ? s.getCodAmount().doubleValue() : 0.0,
                s.isPerishable(),
                includeStaffDetails ? s.getShelfNumber() : null,
                readItems(s.getItemsJson()),
                includeStaffDetails ? readDocuments(s.getDocumentsJson()) : List.of(),
                eventDtos,
                includeStaffDetails ? s.getStockFlaggedReason() : null,
                s.getFailureReason(),
                s.getAttemptCount());
    }

    private DispatchBatchView toBatchView(ShipmentBatchEntity b) {
        List<String> ids = shipmentRepository.findByCommunityIdAndBatchIdOrderByCreatedAtAsc(b.getCommunityId(), b.getBatchId())
                .stream()
                .map(ShipmentEntity::getShipmentId)
                .toList();
        return new DispatchBatchView(
                b.getBatchId(),
                b.getManifestCode(),
                b.getVendorId(),
                b.getVendorName(),
                b.getRouteLabel(),
                b.getCarrierCode(),
                b.getCarrierName(),
                ids,
                b.getRequiredCount(),
                b.getScannedCount(),
                b.getExceptionCount(),
                b.getTotalCodAmount() != null ? b.getTotalCodAmount().doubleValue() : 0.0,
                b.getStatus(),
                b.getPickupAgentName(),
                b.getPickupAgentDeviceId(),
                b.getHandedOverAt() != null ? b.getHandedOverAt().toString() : null,
                b.getManifestDocumentUrl(),
                b.getCreatedAt() != null ? b.getCreatedAt().toString() : LocalDateTime.now().toString());
    }

    private FieldLoadScanItemView toFieldLoadItem(ShipmentEntity s) {
        String primaryCode = ("CARRIER_AWB".equals(s.getIdentityMode()) && s.getAwbNumber() != null && !s.getAwbNumber().isBlank())
                ? s.getAwbNumber()
                : s.getShipmentId();
        return new FieldLoadScanItemView(
                s.getShipmentId(),
                s.getOrderNumber(),
                primaryCode,
                s.getPackageQrToken(),
                s.getRecipientName(),
                s.getRecipientFlat(),
                s.getDeliveryWindow(),
                s.getCodAmount() != null ? s.getCodAmount().doubleValue() : 0.0,
                s.isPerishable(),
                s.getLoadState(),
                s.getLoadedAt() != null ? s.getLoadedAt().toString() : null);
    }

    private List<ShipmentLineItemDto> readItems(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private List<ShipmentDocumentDto> readDocuments(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return "[]";
        }
    }
}
