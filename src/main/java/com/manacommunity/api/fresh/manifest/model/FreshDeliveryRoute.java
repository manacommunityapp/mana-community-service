package com.manacommunity.api.fresh.manifest.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Delivery agent run sheet for one day.  Groups all delivery stops a single
 * agent will make from a fulfilment location on a given date.
 */
@Entity
@Table(name = "fresh_delivery_route",
        indexes = {
                @Index(name = "idx_fdr_date",     columnList = "delivery_date"),
                @Index(name = "idx_fdr_agent",    columnList = "agent_user_id"),
                @Index(name = "idx_fdr_location", columnList = "fulfilment_location_id")
        })
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshDeliveryRoute {

    public enum RouteStatus { PENDING, IN_PROGRESS, COMPLETED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "fulfilment_location_id")
    private Long fulfilmentLocationId;

    @Column(name = "delivery_date", nullable = false)
    private LocalDate deliveryDate;

    /** AppUser id of the delivery agent. */
    @Column(name = "agent_user_id", nullable = false)
    private Long agentUserId;

    @Column(name = "estimated_stops")
    private Integer estimatedStops;

    @Column(name = "completed_stops")
    @Builder.Default
    private Integer completedStops = 0;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private RouteStatus status = RouteStatus.PENDING;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() { this.updatedAt = Instant.now(); }
}
