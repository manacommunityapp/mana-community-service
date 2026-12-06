package com.manacommunity.api.finance.requisition;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "purchase_requisition")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class PurchaseRequisition {

    public enum Status { PENDING, APPROVED, REJECTED, ORDERED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(length = 80)
    private String department;
    @Column(length = 1000)
    private String justification;
    @Column(name = "estimated_amount", nullable = false)
    private BigDecimal estimatedAmount;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(name = "levels_required", nullable = false)
    private int levelsRequired;
    @Column(name = "requested_by", nullable = false)
    private Long requestedBy;
    @Column(name = "requested_by_name", length = 150)
    private String requestedByName;
    @Column(name = "requested_at", nullable = false)
    private LocalDateTime requestedAt;
    @Column(name = "purchase_order_id")
    private Long purchaseOrderId;
    @Version
    @Column(nullable = false)
    private long version;

    @ElementCollection
    @CollectionTable(name = "purchase_requisition_item", joinColumns = @JoinColumn(name = "requisition_id"))
    @OrderColumn(name = "position")
    @Builder.Default
    private List<Item> items = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "purchase_requisition_decision", joinColumns = @JoinColumn(name = "requisition_id"))
    @OrderColumn(name = "position")
    @Builder.Default
    private List<Decision> decisions = new ArrayList<>();

    @Embeddable
    @Getter @Setter @NoArgsConstructor @AllArgsConstructor
    public static class Item {
        @Column(nullable = false, length = 300)
        private String description;
        @Column(nullable = false)
        private int quantity;
        @Column(length = 20)
        private String unit;
        @Column(name = "estimated_rate", nullable = false)
        private BigDecimal estimatedRate;
    }

    @Embeddable
    @Getter @Setter @NoArgsConstructor @AllArgsConstructor
    public static class Decision {
        @Column(name = "approver_id", nullable = false)
        private Long approverId;
        @Column(name = "approver_name", length = 150)
        private String approverName;
        @Column(nullable = false)
        private boolean approved;
        @Column(length = 500)
        private String comment;
        @Column(name = "decided_at", nullable = false)
        private LocalDateTime decidedAt;
    }
}
