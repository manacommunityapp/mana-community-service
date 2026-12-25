package com.manacommunity.api.health.intelligence.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "biomarker_definition", schema = "manacommunity")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BiomarkerDefinition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String code;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String aliases;

    @Column(nullable = false, length = 40)
    private String category;

    @Column(name = "default_unit", nullable = false, length = 32)
    private String defaultUnit;

    @Column(name = "fhir_loinc_code", length = 32)
    private String fhirLoincCode;

    @Column(name = "educational_summary", columnDefinition = "TEXT")
    private String educationalSummary;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
