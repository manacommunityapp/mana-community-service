package com.manacommunity.api.finance.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Customer invoice (Income → Invoices menu). Standalone table so the invoice menu
 * is fully independent of the other financial documents.
 */
@Entity
@Table(name = "finance_invoice")
@Audited
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FinanceInvoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Owning community (tenant). Every read/write path in
     * {@code FinanceInvoiceService} filters on this; see V502.
     * Rows created before V502 have it NULL and are not visible to those queries.
     */
    @Column(name = "community_id")
    private Long communityId;

    /** Separates books within a community; the default book is community finance. */
    @Column(name = "fund_owner_type", nullable = false, length = 30)
    @Builder.Default
    private String fundOwnerType = "COMMUNITY";

    @Column(name = "fund_owner_id")
    private Long fundOwnerId;

    @Column(name = "related_entity_type", length = 40)
    private String relatedEntityType;

    @Column(name = "related_entity_id")
    private Long relatedEntityId;

    /** Human-readable code, e.g. INV/001. */
    @Column(length = 24)
    private String code;

    /** Paid / Unpaid / Overdue / Partial. */
    @Column(length = 30)
    private String status;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "customer_name", length = 160)
    private String customerName;

    @Column(name = "doc_date", nullable = false)
    private LocalDate docDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(columnDefinition = "text")
    private String notes;

    @Column(columnDefinition = "text")
    private String terms;

    @Column(name = "tax_inclusive", nullable = false)
    @Builder.Default
    private boolean taxInclusive = false;

    @Column(length = 8)
    private String currency;

    @Column(precision = 14, scale = 2) private BigDecimal subtotal;
    @Column(precision = 14, scale = 2) private BigDecimal discount;
    @Column(precision = 14, scale = 2) private BigDecimal tax;
    @Column(name = "other_charges", precision = 14, scale = 2) private BigDecimal otherCharges;
    @Column(name = "grand_total", precision = 14, scale = 2) private BigDecimal grandTotal;

    /** Received so far through "record payment"; the invoice is Paid only once this covers the total. */
    @NotAudited
    @Column(name = "paid_amount", nullable = false, precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal paidAmount = BigDecimal.ZERO;

    @NotAudited
    @ElementCollection
    @CollectionTable(name = "finance_invoice_line", joinColumns = @JoinColumn(name = "invoice_id"))
    @Builder.Default
    private List<FinanceLineItem> lines = new ArrayList<>();

    /**
     * Timestamp of the first genuine transition to "Paid". Used to make the
     * InvoicePaymentReceivedEvent fire exactly once, so a Paid -> Pending -> Paid
     * cycle cannot double-post DR Cash / CR Accounts Receivable.
     */
    @Column(name = "payment_recorded_at")
    private LocalDateTime paymentRecordedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = updatedAt = LocalDateTime.now();
        if (fundOwnerType == null) fundOwnerType = "COMMUNITY";
        if (fundOwnerId == null) fundOwnerId = communityId;
    }

    @PreUpdate
    void onUpdate() { updatedAt = LocalDateTime.now(); }
}
