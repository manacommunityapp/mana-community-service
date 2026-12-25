package com.manacommunity.api.health.intelligence.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "biomarker_reference_range", schema = "manacommunity")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BiomarkerReferenceRange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "biomarker_code", nullable = false, length = 64)
    private String biomarkerCode;

    @Column(name = "range_tier", nullable = false, length = 32)
    @Builder.Default
    private String rangeTier = "CLINICAL_TARGET";

    @Column(nullable = false, length = 16)
    @Builder.Default
    private String sex = "ALL";

    @Column(name = "age_min")
    private Integer ageMin;

    @Column(name = "age_max")
    private Integer ageMax;

    @Column(name = "low_value", precision = 12, scale = 4)
    private BigDecimal lowValue;

    @Column(name = "high_value", precision = 12, scale = 4)
    private BigDecimal highValue;

    @Column(nullable = false, length = 32)
    private String unit;

    @Column(name = "source_name", nullable = false, length = 200)
    private String sourceName;

    @Column(name = "clinical_context", length = 500)
    private String clinicalContext;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
