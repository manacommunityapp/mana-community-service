package com.manacommunity.api.health.entity;

import com.manacommunity.api.model.common.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "health_lab_package", schema = "manacommunity")
@Data
@EqualsAndHashCode(callSuper = false)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthLabPackage extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "provider_id", nullable = false)
    private Long providerId;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(nullable = false, length = 64)
    @Builder.Default
    private String category = "GENERAL";

    @Column(nullable = false)
    private Integer price;

    @Column(name = "original_price")
    private Integer originalPrice;

    @Column(name = "tests_included", columnDefinition = "TEXT")
    private String testsIncluded;

    @Column(name = "test_count", nullable = false)
    @Builder.Default
    private Integer testCount = 1;

    @Column(name = "report_turnaround_hours", nullable = false)
    @Builder.Default
    private Integer reportTurnaroundHours = 24;

    @Column(name = "fasting_required", nullable = false)
    @Builder.Default
    private Boolean fastingRequired = false;

    @Column(name = "fasting_hours")
    private Integer fastingHours;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;
}
