package com.manacommunity.api.finance.gst;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** A society's GST rates from a given date until the next set takes over. */
@Entity
@Table(name = "finance_gst_rate")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class GstRate {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "exemption_limit", nullable = false, precision = 12, scale = 2)
    private BigDecimal exemptionLimit;

    @Column(name = "maintenance_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal maintenanceRate;

    @Column(name = "sinking_fund_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal sinkingFundRate;

    @Column(name = "parking_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal parkingRate;

    @Column(name = "water_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal waterRate;

    @Column(name = "other_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal otherRate;

    @Column(name = "penalty_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal penaltyRate;

    @Column(name = "updated_by")
    private Long updatedBy;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
