package com.manacommunity.api.staff.vendor.entity;

import com.manacommunity.api.staff.enums.BillingType;
import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "staff_vendor_contract")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class VendorStaffContract {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long vendorId;

    @Column(length = 200)
    private String vendorName;

    @Column(nullable = false)
    private Long communityId;

    private int staffCount;

    /** JSON map: {"GUARD":3,"HOUSEKEEPING":2} */
    @Column(columnDefinition = "TEXT")
    private String categoryWise;

    @Column(precision = 10, scale = 2)
    private BigDecimal monthlyRate;

    @Column(precision = 10, scale = 2)
    private BigDecimal dailyRate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private BillingType billingType = BillingType.FIXED_MONTHLY;

    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal penaltyPerAbsentDay = BigDecimal.ZERO;

    private LocalDate startDate;
    private LocalDate endDate;

    @Column(length = 20)
    @Builder.Default
    private String status = "ACTIVE";

    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
