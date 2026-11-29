package com.manacommunity.api.cfbos.reconciliation.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "cfbos_bank_reconciliation",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_br_account_period",
                columnNames = {"bank_account_id", "period_start", "period_end"}))
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BankReconciliation {

    public enum ReconciliationStatus { DRAFT, IN_PROGRESS, COMPLETED, REOPENED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Account.id of the bank/cash account being reconciled. */
    @Column(name = "bank_account_id", nullable = false)
    private Long bankAccountId;

    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    @Column(name = "period_end", nullable = false)
    private LocalDate periodEnd;

    @Column(name = "opening_balance", nullable = false, precision = 18, scale = 2)
    @Builder.Default
    private BigDecimal openingBalance = BigDecimal.ZERO;

    @Column(name = "closing_balance_per_bank", nullable = false, precision = 18, scale = 2)
    @Builder.Default
    private BigDecimal closingBalancePerBank = BigDecimal.ZERO;

    @Column(name = "closing_balance_per_books", precision = 18, scale = 2)
    private BigDecimal closingBalancePerBooks;

    @Column(name = "unreconciled_difference", precision = 18, scale = 2)
    @Builder.Default
    private BigDecimal unreconciledDifference = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private ReconciliationStatus status = ReconciliationStatus.DRAFT;

    @Column(name = "completed_by")
    private Long completedBy;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "reconciliation", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<BankReconciliationLine> lines = new ArrayList<>();

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() { this.updatedAt = LocalDateTime.now(); }
}
