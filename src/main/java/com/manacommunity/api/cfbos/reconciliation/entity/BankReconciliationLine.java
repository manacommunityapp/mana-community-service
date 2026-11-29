package com.manacommunity.api.cfbos.reconciliation.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "cfbos_bank_reconciliation_line",
        indexes = {
                @Index(name = "idx_brl_reconciliation", columnList = "reconciliation_id"),
                @Index(name = "idx_brl_journal_entry", columnList = "matched_journal_entry_id")
        })
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BankReconciliationLine {

    public enum LineStatus { UNMATCHED, MATCHED, EXCEPTION }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reconciliation_id", nullable = false)
    private BankReconciliation reconciliation;

    /** Bank statement reference number / cheque number / UTR. */
    @Column(name = "transaction_ref", length = 100)
    private String transactionRef;

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    /** Positive = credit (deposit), negative = debit (withdrawal). */
    @Column(name = "amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal amount;

    @Column(name = "description", length = 500)
    private String description;

    /** JournalEntry.id that this line was matched against. Null until matched. */
    @Column(name = "matched_journal_entry_id")
    private Long matchedJournalEntryId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private LineStatus status = LineStatus.UNMATCHED;

    @Column(name = "exception_note", length = 500)
    private String exceptionNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() { this.updatedAt = LocalDateTime.now(); }
}
