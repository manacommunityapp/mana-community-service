package com.manacommunity.api.serviceplatform.pricing.entity;

import com.manacommunity.api.serviceplatform.entity.ServiceProvider;
import com.manacommunity.api.serviceplatform.entity.ServiceRequest;
import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "sp_service_quote")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ServiceQuote {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_request_id", nullable = false)
    private ServiceRequest serviceRequest;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "provider_id", nullable = false)
    private ServiceProvider provider;

    @Column(name = "quoted_amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal quotedAmount;

    @Column(name = "estimated_duration_minutes")
    private Integer estimatedDurationMinutes;

    @Column(name = "estimated_duration_days")
    private Integer estimatedDurationDays;

    @Column(name = "material_allowance", precision = 12, scale = 2)
    @Builder.Default private BigDecimal materialAllowance = BigDecimal.ZERO;

    @Column(name = "labor_amount", precision = 12, scale = 2)
    @Builder.Default private BigDecimal laborAmount = BigDecimal.ZERO;

    @Column(name = "tax_amount", precision = 12, scale = 2)
    @Builder.Default private BigDecimal taxAmount = BigDecimal.ZERO;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "SUBMITTED"; // SUBMITTED, REVISION_REQUESTED, ACCEPTED, REJECTED, EXPIRED

    @Column(name = "version_number", nullable = false)
    @Builder.Default
    private Integer versionNumber = 1;

    @Column(name = "revision_requested", nullable = false)
    @Builder.Default
    private boolean revisionRequested = false;

    @Column(name = "revision_note", columnDefinition = "TEXT")
    private String revisionNote;

    @Column(name = "revision_requested_at")
    private LocalDateTime revisionRequestedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
