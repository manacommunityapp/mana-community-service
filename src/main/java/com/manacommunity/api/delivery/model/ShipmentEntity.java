package com.manacommunity.api.delivery.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Persistent chain-of-custody shipment record linking a seller order (or Fresh/internal drop)
 * to carrier AWB or Mana internal route identity, package QR pairing, documents, and delivery proof.
 */
@Entity
@Table(name = "shipment", schema = "manacommunity")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "shipment_id", nullable = false, unique = true, length = 64)
    private String shipmentId;

    @Column(name = "order_id", nullable = false, length = 64)
    private String orderId;

    @Column(name = "order_number", nullable = false, length = 64)
    private String orderNumber;

    @Column(name = "suborder_id", length = 64)
    private String suborderId;

    @Column(name = "market_order_id")
    private Long marketOrderId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "vendor_id", nullable = false)
    private Long vendorId;

    @Column(name = "vendor_name", nullable = false, length = 200)
    private String vendorName;

    @Column(name = "buyer_user_id")
    private Long buyerUserId;

    @Column(name = "field_assignee_user_id")
    private Long fieldAssigneeUserId;

    @Column(name = "route_id", length = 64)
    private String routeId;

    @Column(name = "batch_id", length = 64)
    private String batchId;

    @Column(name = "identity_mode", nullable = false, length = 32)
    @Builder.Default
    private String identityMode = "MANA_INTERNAL";

    @Column(name = "carrier_code", length = 40)
    private String carrierCode;

    @Column(name = "carrier_name", length = 120)
    private String carrierName;

    @Column(name = "awb_number", length = 80)
    private String awbNumber;

    @Column(name = "package_qr_token", nullable = false, unique = true, length = 120)
    private String packageQrToken;

    @Column(name = "package_short_code", nullable = false, length = 40)
    private String packageShortCode;

    @Column(name = "pairing_state", nullable = false, length = 32)
    @Builder.Default
    private String pairingState = "UNPAIRED";

    @Column(name = "status", nullable = false, length = 32)
    @Builder.Default
    private String status = "CONFIRMED";

    @Column(name = "order_status", nullable = false, length = 32)
    @Builder.Default
    private String orderStatus = "CONFIRMED";

    @Column(name = "sla_deadline", nullable = false)
    @Builder.Default
    private LocalDateTime slaDeadline = LocalDateTime.now().plusHours(24);

    @Column(name = "destination_type", nullable = false, length = 32)
    @Builder.Default
    private String destinationType = "COMMUNITY_GATE";

    @Column(name = "recipient_name", nullable = false, length = 160)
    private String recipientName;

    @Column(name = "recipient_flat", nullable = false, length = 64)
    private String recipientFlat;

    @Column(name = "recipient_phone", length = 32)
    private String recipientPhone;

    @Column(name = "delivery_window", length = 120)
    private String deliveryWindow;

    @Column(name = "payment_mode", nullable = false, length = 24)
    @Builder.Default
    private String paymentMode = "PREPAID";

    @Column(name = "cod_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal codAmount = BigDecimal.ZERO;

    @Column(name = "is_perishable", nullable = false)
    @Builder.Default
    private boolean perishable = false;

    @Column(name = "cold_chain_verified", nullable = false)
    @Builder.Default
    private boolean coldChainVerified = false;

    @Column(name = "shelf_number", length = 40)
    private String shelfNumber;

    @Column(name = "stock_flagged_reason", length = 500)
    private String stockFlaggedReason;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "attempt_count", nullable = false)
    @Builder.Default
    private int attemptCount = 0;

    @Column(name = "load_state", nullable = false, length = 24)
    @Builder.Default
    private String loadState = "EXPECTED";

    @Column(name = "loaded_at")
    private LocalDateTime loadedAt;

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;

    @Column(name = "proof_photo_uri", length = 500)
    private String proofPhotoUri;

    @Column(name = "recipient_relation", length = 32)
    private String recipientRelation;

    @Column(name = "cod_collected_amount", precision = 12, scale = 2)
    private BigDecimal codCollectedAmount;

    @Column(name = "return_condition", length = 32)
    private String returnCondition;

    @Column(name = "return_notes", length = 500)
    private String returnNotes;

    @Column(name = "items_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String itemsJson = "[]";

    @Column(name = "documents_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String documentsJson = "[]";

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (slaDeadline == null) slaDeadline = now.plusHours(24);
        if (codAmount == null) codAmount = BigDecimal.ZERO;
        if (itemsJson == null) itemsJson = "[]";
        if (documentsJson == null) documentsJson = "[]";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
