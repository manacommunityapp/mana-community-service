package com.manacommunity.api.socialcircle.entity;

import com.manacommunity.api.events.entity.EventExpense;
import com.manacommunity.api.user.model.AppUser;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "kitty_expense_share", schema = "manacommunity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KittyPartyExpenseShare {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "expense_id", nullable = false)
    private EventExpense expense;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private AppUser user;

    @Column(name = "share_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal shareAmount;

    @Column(name = "settlement_status", nullable = false, length = 20)
    @Builder.Default
    private String settlementStatus = "PENDING"; // PENDING, SETTLED, WAIVED

    @Column(name = "settled_at")
    private LocalDateTime settledAt;

    @Column(name = "settlement_ref", length = 150)
    private String settlementRef;

    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "circle_id")
    private Long circleId;

    @Column(name = "kitty_event_id")
    private Long kittyEventId;

    @Column(name = "payment_order_id")
    private Long paymentOrderId;

    @Column(name = "journal_entry_id")
    private Long journalEntryId;

    @Column(name = "payment_mode", length = 30)
    private String paymentMode;

    @Column(name = "idempotency_key", length = 80)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
