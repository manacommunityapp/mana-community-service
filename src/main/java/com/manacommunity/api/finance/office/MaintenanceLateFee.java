package com.manacommunity.api.finance.office;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** The link between an overdue invoice and the late-fee invoice raised for it. */
@Entity
@Table(name = "maintenance_late_fee")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class MaintenanceLateFee {

    public enum Status { ASSESSED, WAIVED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "source_invoice_id", nullable = false)
    private Long sourceInvoiceId;

    @Column(name = "fee_invoice_id", nullable = false)
    private Long feeInvoiceId;

    @Column(name = "resident_id", nullable = false)
    private Long residentId;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "assessed_on", nullable = false)
    private LocalDate assessedOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "waived_by", length = 150)
    private String waivedBy;

    @Column(name = "waived_at")
    private LocalDateTime waivedAt;

    @Column(name = "waive_reason", length = 300)
    private String waiveReason;
}
