package com.manacommunity.api.finance.office;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Money a society holds for a flat that is to be handed back: move-in, renovation or security deposits. */
@Entity
@Table(name = "society_deposit")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class SocietyDeposit {

    public enum Status { HELD, REFUNDED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "flat_number", nullable = false, length = 30)
    private String flatNumber;

    @Column(name = "resident_id")
    private Long residentId;

    @Column(name = "payer_name", length = 150)
    private String payerName;

    /** For example MOVE_IN, RENOVATION, SECURITY, KEY. */
    @Column(nullable = false, length = 30)
    private String kind;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "received_on", nullable = false)
    private LocalDate receivedOn;

    @Column(name = "pay_mode", length = 20)
    private String payMode;

    @Column(length = 80)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    @Builder.Default private Status status = Status.HELD;

    @Column(name = "deductions", nullable = false, precision = 12, scale = 2)
    @Builder.Default private BigDecimal deductions = BigDecimal.ZERO;

    @Column(name = "deduction_reason", length = 300)
    private String deductionReason;

    @Column(name = "refunded_amount", precision = 12, scale = 2)
    private BigDecimal refundedAmount;

    @Column(name = "refunded_on")
    private LocalDate refundedOn;

    @Column(name = "refund_mode", length = 20)
    private String refundMode;

    @Column(length = 300)
    private String notes;

    @Column(name = "created_by", length = 150)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
