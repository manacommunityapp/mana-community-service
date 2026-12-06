package com.manacommunity.api.finance.office;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A charge sheet the society wants billed automatically every month. */
@Entity
@Table(name = "recurring_billing_plan")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class RecurringBillingPlan {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "rate_per_sqft", nullable = false, precision = 12, scale = 4)
    @Builder.Default private BigDecimal ratePerSqft = BigDecimal.ZERO;

    @Column(name = "flat_rate", nullable = false, precision = 12, scale = 2)
    @Builder.Default private BigDecimal flatRate = BigDecimal.ZERO;

    @Column(name = "sinking_fund", nullable = false, precision = 12, scale = 2)
    @Builder.Default private BigDecimal sinkingFund = BigDecimal.ZERO;

    @Column(name = "water_charges", nullable = false, precision = 12, scale = 2)
    @Builder.Default private BigDecimal waterCharges = BigDecimal.ZERO;

    @Column(name = "parking_charges", nullable = false, precision = 12, scale = 2)
    @Builder.Default private BigDecimal parkingCharges = BigDecimal.ZERO;

    @Column(name = "apply_gst", nullable = false)
    private boolean applyGst;

    @Column(name = "due_days", nullable = false)
    @Builder.Default private int dueDays = 15;

    /** The day of the month the bills go out, 1 to 28. */
    @Column(name = "billing_day", nullable = false)
    @Builder.Default private int billingDay = 1;

    @Column(name = "include_vacant", nullable = false)
    private boolean includeVacant;

    @Column(length = 40)
    private String tower;

    /** OWNER or TENANT; blank means everyone. */
    @Column(length = 10)
    private String occupancy;

    /** Names this run apart from the main one; needed when the plan is limited to a tower or occupancy. */
    @Column(length = 80)
    private String reference;

    @Column(nullable = false)
    @Builder.Default private boolean active = true;

    /** The month last billed, as yyyy-MM. */
    @Column(name = "last_run_period", length = 7)
    private String lastRunPeriod;

    @Column(name = "last_run_at")
    private LocalDateTime lastRunAt;

    @Column(name = "last_run_note", length = 300)
    private String lastRunNote;

    @Column(name = "created_by", length = 150)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
