package com.manacommunity.api.staff.vendor.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "staff_vendor_invoice",
    uniqueConstraints = @UniqueConstraint(name = "uk_vendor_invoice_month", columnNames = {"contract_id","invoice_month"}))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class VendorAttendanceInvoice {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "contract_id", nullable = false)
    private Long contractId;

    private Long vendorId;
    private Long communityId;

    @Column(nullable = false, name = "invoice_month", length = 7)
    private String invoiceMonth;

    private int totalStaffDays;

    @Column(precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal penaltyAmount = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal tdsAmount = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal netPayable = BigDecimal.ZERO;

    @Column(length = 20)
    @Builder.Default
    private String status = "DRAFT";

    @Builder.Default
    private LocalDateTime generatedAt = LocalDateTime.now();

    private LocalDateTime approvedAt;
    private Long approvedBy;
}
