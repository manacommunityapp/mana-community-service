package com.manacommunity.api.parking.ev.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(name = "ev_charger_booking")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EvChargerBooking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "charger_id", nullable = false)
    private Long chargerId;

    @Column(name = "resident_id", nullable = false)
    private Long residentId;

    @Column(name = "vehicle_number", nullable = false, length = 30)
    private String vehicleNumber;

    @Column(name = "booking_date", nullable = false)
    private LocalDate bookingDate;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "duration_hours", nullable = false)
    @Builder.Default
    private Integer durationHours = 1;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "CONFIRMED";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (status == null) status = "CONFIRMED";
    }
}
