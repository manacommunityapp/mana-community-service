package com.manacommunity.api.partnerapi.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(
    name = "partner_api_usage_daily",
    uniqueConstraints = @UniqueConstraint(name = "uq_partner_usage_daily", columnNames = {"partner_id", "usage_date"})
)
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class PartnerApiUsageDaily {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "partner_id", nullable = false, length = 64)
    private String partnerId;

    @Column(name = "usage_date", nullable = false)
    private LocalDate usageDate;

    @Builder.Default
    @Column(name = "request_count", nullable = false)
    private Long requestCount = 0L;

    @Builder.Default
    @Column(name = "rejected_count", nullable = false)
    private Long rejectedCount = 0L;

    @Builder.Default
    @Column(name = "last_request_at", nullable = false)
    private Instant lastRequestAt = Instant.now();
}
