package com.manacommunity.api.unit.delivery;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.delivery.dto.ShipmentDtos.*;
import com.manacommunity.api.delivery.model.ShipmentBatchEntity;
import com.manacommunity.api.delivery.model.ShipmentEntity;
import com.manacommunity.api.delivery.model.ShipmentScanEventEntity;
import com.manacommunity.api.delivery.repository.ShipmentBatchRepository;
import com.manacommunity.api.delivery.repository.ShipmentRepository;
import com.manacommunity.api.delivery.repository.ShipmentScanEventRepository;
import com.manacommunity.api.delivery.service.ShipmentDispatchService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("ShipmentDispatchService: dual-scan, batch manifest, field proof & resident timeline isolation")
class ShipmentDispatchServiceTest {

    private ShipmentRepository shipmentRepository;
    private ShipmentBatchRepository batchRepository;
    private ShipmentScanEventRepository eventRepository;
    private MarketOrderRepository marketOrderRepository;
    private ShipmentDispatchService service;

    @BeforeEach
    void setUp() {
        shipmentRepository = mock(ShipmentRepository.class);
        batchRepository = mock(ShipmentBatchRepository.class);
        eventRepository = mock(ShipmentScanEventRepository.class);
        marketOrderRepository = mock(MarketOrderRepository.class);
        service = new ShipmentDispatchService(
                shipmentRepository, batchRepository, eventRepository, marketOrderRepository, new ObjectMapper());

        when(shipmentRepository.save(any())).thenAnswer(inv -> {
            ShipmentEntity e = inv.getArgument(0);
            if (e.getId() == null) e.setId(1L);
            return e;
        });
        when(batchRepository.save(any())).thenAnswer(inv -> {
            ShipmentBatchEntity b = inv.getArgument(0);
            if (b.getId() == null) b.setId(10L);
            return b;
        });
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(marketOrderRepository.findBySellerIdAndCommunityId(any(), any(), any())).thenReturn(Page.empty());
    }

    private ShipmentEntity sampleShipment() {
        return ShipmentEntity.builder()
                .id(1L)
                .shipmentId("SHP-1001")
                .orderId("ORD-1001")
                .orderNumber("ORD-1001")
                .communityId(4L)
                .vendorId(50L)
                .vendorName("Fresh Harvest Co")
                .buyerUserId(99L)
                .identityMode("CARRIER_AWB")
                .carrierCode("DELHIVERY")
                .carrierName("Delhivery Surface")
                .awbNumber("AWB-998877")
                .packageQrToken("PKGQR-ABC123")
                .packageShortCode("PKG-ABC123")
                .pairingState("UNPAIRED")
                .status("LABEL_READY")
                .orderStatus("CONFIRMED")
                .slaDeadline(LocalDateTime.now().plusHours(12))
                .destinationType("COMMUNITY_GATE")
                .recipientName("Ananya Rao")
                .recipientFlat("A-402")
                .recipientPhone("9999900001")
                .paymentMode("COD")
                .codAmount(BigDecimal.valueOf(450))
                .shelfNumber("S-12")
                .itemsJson("[]")
                .documentsJson("[]")
                .build();
    }

    @Test
    @DisplayName("Dual scan enforces AWB first, unique Package QR second, and requires audit reason for manual override")
    void dualScanRulesAndHappyPath() {
        ShipmentEntity s = sampleShipment();
        when(shipmentRepository.findByShipmentIdAndCommunityId("SHP-1001", 4L)).thenReturn(Optional.of(s));
        when(shipmentRepository.findByCommunityIdAndPackageQrTokenIgnoreCase(4L, "PKGQR-ABC123"))
                .thenReturn(Optional.of(s));

        // Package QR passed in AWB slot -> mismatch
        assertThatThrownBy(() -> service.pairDualScan(
                "SHP-1001",
                new PairDualScanRequest("PKGQR-ABC123", "PKGQR-ABC123", "CAMERA", null, null),
                4L, 50L, "Seller", false))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("first");

        // AWB scanned twice -> duplicate
        assertThatThrownBy(() -> service.pairDualScan(
                "SHP-1001",
                new PairDualScanRequest("AWB-998877", "AWB-998877", "CAMERA", null, null),
                4L, 50L, "Seller", false))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("twice");

        // Manual override without reason -> rejected
        assertThatThrownBy(() -> service.pairDualScan(
                "SHP-1001",
                new PairDualScanRequest("AWB-998877", "PKGQR-ABC123", "MANUAL_OVERRIDE", "  ", null),
                4L, 50L, "Seller", false))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("overrideReason");

        // Valid pairing transitions to PAIRED + READY_FOR_PICKUP
        ShipmentView paired = service.pairDualScan(
                "SHP-1001",
                new PairDualScanRequest("AWB-998877", "PKGQR-ABC123", "KEYBOARD_WEDGE", null, "idem-pair-1"),
                4L, 50L, "Seller", false);
        assertThat(paired.pairingState()).isEqualTo("PAIRED");
        assertThat(paired.status()).isEqualTo("READY_FOR_PICKUP");
    }

    @Test
    @DisplayName("Blocks cross-vendor access and prevents batching unpaired shipments")
    void vendorOwnershipAndBatchGuards() {
        ShipmentEntity s = sampleShipment();
        when(shipmentRepository.findByShipmentIdAndCommunityId("SHP-1001", 4L)).thenReturn(Optional.of(s));

        assertThatThrownBy(() -> service.getVendorShipments(4L, 77L, 50L, false))
                .isInstanceOf(AccessDeniedException.class);

        when(shipmentRepository.findByCommunityIdAndShipmentIdIn(4L, List.of("SHP-1001")))
                .thenReturn(List.of(s));
        assertThatThrownBy(() -> service.createDispatchBatch(
                new CreateBatchRequest(List.of("SHP-1001"), "DELHIVERY", "Gate 1", "b-1"),
                4L, 50L, "Seller", false))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Dual Scan");
    }

    @Test
    @DisplayName("Batch creation, courier handover, MarketOrder sync, and gate verification advance lifecycle cleanly")
    void batchHandoverAndGateVerification() {
        ShipmentEntity s = sampleShipment();
        s.setPairingState("PAIRED");
        s.setStatus("READY_FOR_PICKUP");
        s.setMarketOrderId(801L);

        MarketOrder mo = MarketOrder.builder().id(801L).status(MarketOrder.OrderStatus.PROCESSING).build();
        when(marketOrderRepository.findById(801L)).thenReturn(Optional.of(mo));
        when(shipmentRepository.findByCommunityIdAndShipmentIdIn(4L, List.of("SHP-1001"))).thenReturn(List.of(s));

        DispatchBatchView batch = service.createDispatchBatch(
                new CreateBatchRequest(List.of("SHP-1001"), "DELHIVERY", "Tower A Route", "batch-key-1"),
                4L, 50L, "Seller", false);
        assertThat(batch.manifestCode()).startsWith("EXP-B-");
        assertThat(batch.status()).isEqualTo("READY_FOR_PICKUP");
        assertThat(batch.totalCodAmount()).isEqualTo(450.0);

        ShipmentBatchEntity batchEntity = ShipmentBatchEntity.builder()
                .id(10L)
                .batchId(batch.batchId())
                .manifestCode(batch.manifestCode())
                .communityId(4L)
                .vendorId(50L)
                .vendorName("Fresh Harvest Co")
                .routeLabel("Tower A Route")
                .carrierCode("DELHIVERY")
                .carrierName("Delhivery Surface")
                .requiredCount(1)
                .scannedCount(1)
                .totalCodAmount(BigDecimal.valueOf(450))
                .status("READY_FOR_PICKUP")
                .build();

        when(batchRepository.findByBatchIdAndCommunityId(batch.batchId(), 4L)).thenReturn(Optional.of(batchEntity));
        when(shipmentRepository.findByCommunityIdAndBatchIdOrderByCreatedAtAsc(4L, batch.batchId())).thenReturn(List.of(s));

        DispatchBatchView handed = service.confirmCourierHandover(
                batch.batchId(),
                new ConfirmHandoverRequest("Ramesh Rider", "DEV-09", "Signed manifest", "handover-1"),
                4L, 50L, "Seller", false);
        assertThat(handed.status()).isEqualTo("HANDED_OVER");
        assertThat(s.getStatus()).isEqualTo("PICKED_UP");
        assertThat(mo.getStatus()).isEqualTo(MarketOrder.OrderStatus.SHIPPED);

        when(batchRepository.findByManifestCodeIgnoreCaseAndCommunityId(batch.manifestCode(), 4L))
                .thenReturn(Optional.of(batchEntity));
        BatchVerifyResponse verified = service.verifyBatchManifestForOps(
                new BatchVerifyRequest(batch.manifestCode(), null, "GATE-1"),
                4L, 300L, "Gate Guard");
        assertThat(verified.allowed()).isTrue();
        assertThat(verified.status()).isEqualTo("AT_GATE");
        assertThat(s.getStatus()).isEqualTo("AT_GATE");
    }

    @Test
    @DisplayName("Resident timeline hides staff-only events, AWB/shelf metadata, and refuses non-participants")
    void residentTimelineSanitization() {
        ShipmentEntity s = sampleShipment();
        when(shipmentRepository.findByOrderIdAndCommunityId("ORD-1001", 4L)).thenReturn(Optional.of(s));

        ShipmentScanEventEntity staffEv = ShipmentScanEventEntity.builder()
                .eventUid("EVT-1").shipmentPkId(1L).shipmentId("SHP-1001")
                .status("SCAN_REQUIRED").label("Label printed").actorRole("PARTNER")
                .actorName("Staff User").note("Printed AWB-998877").staffOnly(true)
                .occurredAt(LocalDateTime.now()).build();
        ShipmentScanEventEntity publicEv = ShipmentScanEventEntity.builder()
                .eventUid("EVT-2").shipmentPkId(1L).shipmentId("SHP-1001")
                .status("AT_GATE").label("Arrived at community gate").actorRole("GATE")
                .actorName("Guard One").note("Check shelf S-12 at desk").staffOnly(false)
                .occurredAt(LocalDateTime.now()).build();
        when(eventRepository.findByShipmentPkIdOrderByOccurredAtAscIdAsc(1L)).thenReturn(List.of(staffEv, publicEv));

        // Unrelated resident refused
        assertThatThrownBy(() -> service.getShipmentByOrder("ORD-1001", 4L, 888L, false, false))
                .isInstanceOf(AccessDeniedException.class);

        // Buyer sees sanitized timeline
        ShipmentView buyerView = service.getShipmentByOrder("ORD-1001", 4L, 99L, false, false);
        assertThat(buyerView.awbNumber()).isNull();
        assertThat(buyerView.packageQrToken()).isEmpty();
        assertThat(buyerView.shelfNumber()).isNull();
        assertThat(buyerView.recipientPhone()).isNull();
        assertThat(buyerView.events()).hasSize(1);
        assertThat(buyerView.events().get(0).label()).isEqualTo("Arrived at community gate");
        assertThat(buyerView.events().get(0).note()).isNull();
    }

    @Test
    @DisplayName("Field load-scan, proof verification, and failed-attempt transitions update shipment state")
    void fieldDeliveryProofAndFailures() {
        ShipmentEntity s = sampleShipment();
        s.setStatus("AT_GATE");
        when(shipmentRepository.findByShipmentIdAndCommunityId("SHP-1001", 4L)).thenReturn(Optional.of(s));

        FieldLoadScanItemView loaded = service.recordFieldLoadScan(
                new FieldLoadScanRequest("SHP-1001", "PKGQR-ABC123", "CAMERA", "load-1"),
                4L, 400L, "Runner Raj", false);
        assertThat(loaded.loadState()).isEqualTo("SCANNED");
        assertThat(s.getStatus()).isEqualTo("OUT_FOR_DELIVERY");

        assertThatThrownBy(() -> service.submitFieldDeliveryProof(
                new FieldDeliveryProofRequest("SHP-1001", "QR", "WRONG-QR", "Ananya", "RESIDENT",
                        null, null, null, null, "Doorstep", "del-bad", null),
                4L, 400L, "Runner Raj", false))
                .isInstanceOf(InvalidInputException.class);

        FieldActionResult delivered = service.submitFieldDeliveryProof(
                new FieldDeliveryProofRequest("SHP-1001", "QR", "PKGQR-ABC123", "Ananya", "RESIDENT",
                        null, null, null, BigDecimal.valueOf(450), "Doorstep", "del-1", null),
                4L, 400L, "Runner Raj", false);
        assertThat(delivered.status()).isEqualTo("DELIVERED");
        assertThat(s.getStatus()).isEqualTo("DELIVERED");
    }
}
