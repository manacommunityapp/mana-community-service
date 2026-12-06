package com.manacommunity.api.finance.office;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One line in the office's petty cash box: cash put in, or a small payment made. */
@Entity
@Table(name = "petty_cash_entry")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class PettyCashEntry {

    public enum Kind { RECEIPT, PAYMENT }

    public enum Status { ACTIVE, VOID }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "entry_date", nullable = false)
    private LocalDate entryDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(length = 60)
    private String category;

    @Column(nullable = false, length = 300)
    private String description;

    @Column(name = "voucher_no", length = 40)
    private String voucherNo;

    @Column(name = "paid_to", length = 150)
    private String paidTo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "voided_by", length = 150)
    private String voidedBy;

    @Column(name = "void_reason", length = 300)
    private String voidReason;

    @Column(name = "recorded_by", length = 150)
    private String recordedBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
