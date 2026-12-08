package com.manacommunity.api.mobile.schoolbus;

import com.manacommunity.api.model.Community;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "school_bus")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SchoolBus {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @Column(name = "bus_number", nullable = false, length = 30)
    private String busNumber;

    @Column(name = "driver_name", nullable = false, length = 100)
    private String driverName;

    @Column(name = "driver_phone", length = 20)
    private String driverPhone;

    @Column(name = "attendant_name", length = 100)
    private String attendantName;

    @Column(name = "attendant_phone", length = 20)
    private String attendantPhone;

    @Column(name = "school_name", nullable = false, length = 150)
    private String schoolName;

    @Column(name = "route_name", nullable = false, length = 100)
    @Builder.Default
    private String routeName = "Main Route";

    @Column(name = "route_number", length = 40)
    private String routeNumber;

    @Column(name = "capacity", nullable = false)
    @Builder.Default
    private Integer capacity = 36;

    @Column(name = "eta_minutes")
    private Integer etaMinutes;

    @Column(name = "speed_kmph")
    private Integer speedKmph;

    @Column(name = "current_stop", length = 150)
    private String currentStop;

    @Column(name = "next_stop", length = 150)
    private String nextStop;

    @Column(name = "morning_pickup_time", length = 20)
    private String morningPickupTime;

    @Column(name = "afternoon_drop_time", length = 20)
    private String afternoonDropTime;

    @Column(name = "progress_percent", nullable = false)
    @Builder.Default
    private Integer progressPercent = 0;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "IDLE";

    @Column(name = "current_lat", precision = 10, scale = 7)
    private BigDecimal currentLat;

    @Column(name = "current_lng", precision = 10, scale = 7)
    private BigDecimal currentLng;

    @Column(name = "location_updated_at")
    private LocalDateTime locationUpdatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (updatedAt == null) updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void onUpdate() { updatedAt = LocalDateTime.now(); }
}
