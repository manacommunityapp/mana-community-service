package com.manacommunity.api.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "procurement_goods_receipts")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcurementGoodsReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "grn_number", nullable = false, unique = true, length = 40)
    private String grnNumber;

    @Column(name = "po_id", nullable = false)
    private Long poId;

    @Column(name = "po_number", nullable = false, length = 30)
    private String poNumber;

    @Column(name = "supplier_id", nullable = false)
    private Long supplierId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "received_quantity", nullable = false)
    @Builder.Default
    private Integer receivedQuantity = 0;

    @Column(name = "rejected_quantity", nullable = false)
    @Builder.Default
    private Integer rejectedQuantity = 0;

    @Column(name = "delivery_challan", length = 80)
    private String deliveryChallan;

    @Column(name = "vehicle_number", length = 40)
    private String vehicleNumber;

    @Column(name = "proof_url", length = 500)
    private String proofUrl;

    @Column(name = "inspection_notes", length = 800)
    private String inspectionNotes;

    @Column(name = "return_reason", length = 400)
    private String returnReason;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "RECEIVED";

    @Column(name = "received_by", nullable = false, length = 120)
    private String receivedBy;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (receivedAt == null) receivedAt = now;
        if (createdAt == null) createdAt = now;
    }
}
