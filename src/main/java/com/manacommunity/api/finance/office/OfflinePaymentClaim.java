package com.manacommunity.api.finance.office;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** A resident's report of a payment made outside the app, until the office has checked it. */
@Entity
@Table(name = "offline_payment_claim")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class OfflinePaymentClaim {

    public enum Status { PENDING, VERIFIED, REJECTED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "invoice_id", nullable = false)
    private Long invoiceId;

    @Column(name = "resident_id", nullable = false)
    private Long residentId;

    @Column(name = "resident_name", length = 150)
    private String residentName;

    @Column(name = "flat_number", length = 40)
    private String flatNumber;

    /** CASH, CHEQUE, EFT, UPI or OTHER. */
    @Column(nullable = false, length = 20)
    private String mode;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "reference_no", length = 80)
    private String referenceNo;

    @Column(name = "paid_on", nullable = false)
    private LocalDate paidOn;

    @Column(name = "proof_url", length = 500)
    private String proofUrl;

    @Column(length = 300)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "decided_by", length = 150)
    private String decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decision_note", length = 300)
    private String decisionNote;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Version
    @Column(nullable = false)
    private Long version;
}
