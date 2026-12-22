package com.manacommunity.api.wellness.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "wellness_appointment")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WellnessAppointment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "provider_id", nullable = false)
    private Long providerId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "appt_date", nullable = false)
    private LocalDate apptDate;

    @Column(name = "time_slot", nullable = false, length = 5)
    private String timeSlot;

    @Column(name = "session_mode", nullable = false, length = 20)
    private String sessionMode;

    @Column(precision = 10, scale = 2)
    private BigDecimal fee;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "CONFIRMED";

    @Column(name = "booking_ref", nullable = false, length = 30)
    private String bookingRef;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
