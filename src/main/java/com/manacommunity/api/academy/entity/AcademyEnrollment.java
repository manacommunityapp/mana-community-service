package com.manacommunity.api.academy.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "academy_enrollment",
       uniqueConstraints = @UniqueConstraint(columnNames = {"program_id", "user_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AcademyEnrollment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "program_id", nullable = false)
    private Long programId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "user_name", length = 150)
    private String userName;

    @Column(length = 60)
    private String tower;

    @Column(name = "flat_number", length = 40)
    private String flatNumber;

    @Column(name = "seat_number")
    private Integer seatNumber;

    @Column(name = "qr_pass_code", length = 120)
    private String qrPassCode;

    @Column(name = "amount_paid", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal amountPaid = BigDecimal.ZERO;

    @Column(name = "payment_ref", length = 200)
    private String paymentRef;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "CONFIRMED"; // CONFIRMED, ATTENDED, COMPLETED, CANCELLED

    @Column(name = "attendance_count")
    @Builder.Default
    private int attendanceCount = 0;

    @CreationTimestamp
    @Column(name = "enrolled_at", updatable = false)
    private LocalDateTime enrolledAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;
}
