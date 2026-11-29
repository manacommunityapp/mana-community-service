package com.manacommunity.api.staff.vendor.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;

@Entity
@Table(name = "staff_vendor_invoice_line")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class VendorAttendanceInvoiceLine {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long invoiceId;

    private Long staffId;

    @Column(length = 100)
    private String staffName;

    private int presentDays;
    private int absentDays;

    @Column(precision = 10, scale = 2)
    private BigDecimal dailyRate;

    @Column(precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal grossAmount = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal penaltyDeduction = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal lineTotal = BigDecimal.ZERO;
}
