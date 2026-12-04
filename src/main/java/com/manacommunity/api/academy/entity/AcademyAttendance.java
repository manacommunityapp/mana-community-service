package com.manacommunity.api.academy.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "academy_attendance")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AcademyAttendance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "program_id", nullable = false)
    private Long programId;

    @Column(name = "session_id")
    private Long sessionId;

    @Column(name = "enrollment_id", nullable = false)
    private Long enrollmentId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "user_name", length = 150)
    private String userName;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "PRESENT"; // SCHEDULED, PRESENT, ABSENT, EXCUSED

    @Column(name = "check_in_time", nullable = false)
    @Builder.Default
    private LocalDateTime checkInTime = LocalDateTime.now();

    @Column(name = "check_in_method", nullable = false, length = 30)
    @Builder.Default
    private String checkInMethod = "QR_SCAN";

    @Column(name = "marked_by")
    private Long markedBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
