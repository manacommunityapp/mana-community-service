package com.manacommunity.api.finance.schedule;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "maintenance_billing_schedule")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class MaintenanceBillingSchedule {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "community_id", nullable = false, unique = true)
    private Long communityId;
    @Column(name = "day_of_month", nullable = false)
    private int dayOfMonth;
    @Column(name = "maintenance_per_sqft", nullable = false)
    private BigDecimal maintenancePerSqft;
    @Column(name = "flat_rate", nullable = false)
    private BigDecimal flatRate;
    @Column(name = "sinking_fund", nullable = false)
    private BigDecimal sinkingFund;
    @Column(name = "water_charges", nullable = false)
    private BigDecimal waterCharges;
    @Column(name = "parking_charges", nullable = false)
    private BigDecimal parkingCharges;
    @Column(name = "apply_gst", nullable = false)
    private boolean applyGst;
    @Column(name = "due_days", nullable = false)
    private int dueDays;
    @Column(name = "include_vacant_flats", nullable = false)
    private boolean includeVacantFlats;
    @Column(name = "vacant_flats_payer_email", length = 120)
    private String vacantFlatsPayerEmail;
    @Column(nullable = false)
    private boolean enabled;
    /** YYYY-MM of the last month this schedule has covered. */
    @Column(name = "last_billed_period", length = 7)
    private String lastBilledPeriod;
    @Column(name = "last_error", length = 500)
    private String lastError;
    @Column(name = "updated_by")
    private Long updatedBy;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
