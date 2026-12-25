package com.manacommunity.api.model;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "cpos_crm_unit")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmUnit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @Column(name = "project_name", nullable = false, length = 160)
    private String projectName;

    @Column(nullable = false, length = 80)
    private String tower;

    @Column(name = "floor_number", nullable = false)
    @Builder.Default
    private Integer floorNumber = 1;

    @Column(name = "unit_number", nullable = false, length = 80)
    private String unitNumber;

    @Column(nullable = false, length = 40)
    @Builder.Default
    private String configuration = "3BHK";

    @Column(name = "carpet_area_sqft", nullable = false)
    @Builder.Default
    private Integer carpetAreaSqft = 1400;

    @Column(name = "base_price_lakhs", nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal basePriceLakhs = new BigDecimal("100.00");

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "AVAILABLE"; // AVAILABLE | SOFT_HOLD | BOOKED | SOLD

    @Column(name = "held_by_lead_id")
    private Long heldByLeadId;

    @Column(name = "hold_expires_at")
    private LocalDateTime holdExpiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
