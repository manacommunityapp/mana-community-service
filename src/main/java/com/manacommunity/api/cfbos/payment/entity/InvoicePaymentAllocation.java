package com.manacommunity.api.cfbos.payment.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Maps a portion of a payment to a specific invoice line.
 * Enables partial payments and advance-to-invoice application.
 */
@Entity
@Table(name = "cfbos_invoice_payment_allocation",
        indexes = {
                @Index(name = "idx_ipa_payment", columnList = "payment_id"),
                @Index(name = "idx_ipa_invoice", columnList = "invoice_id")
        })
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvoicePaymentAllocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @Column(name = "invoice_id", nullable = false)
    private Long invoiceId;

    @Column(name = "allocated_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal allocatedAmount;

    @Column(name = "allocation_date", nullable = false)
    private LocalDate allocationDate;

    @Column(name = "notes", length = 500)
    private String notes;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
