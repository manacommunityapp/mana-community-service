package com.manacommunity.api.academy.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "academy_program")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AcademyProgram {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Column(nullable = false, length = 50)
    private String category;

    @Column(name = "learning_type", nullable = false, length = 40)
    @Builder.Default
    private String learningType = "WORKSHOP";

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String level = "ALL_LEVELS";

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String mode = "IN_PERSON";

    @Column(length = 300)
    private String location;

    @Column(name = "online_meeting_url", length = 500)
    private String onlineMeetingUrl;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "OPEN"; // PENDING_APPROVAL, OPEN, FULL, CLOSED, UPCOMING, COMPLETED

    @Column(name = "instructor_id")
    private Long instructorId;

    @Column(name = "instructor_name", length = 100)
    private String instructorName;

    @Column(name = "max_seats")
    private int maxSeats;

    @Column(name = "enrolled_count")
    @Builder.Default
    private int enrolledCount = 0;

    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal fee = BigDecimal.ZERO;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "start_time", length = 20)
    private String startTime;

    @Column(name = "duration_minutes")
    @Builder.Default
    private int durationMinutes = 60;

    @Column(name = "schedule_text", length = 200)
    private String scheduleText;

    @Column(columnDefinition = "TEXT")
    private String prerequisites;

    @Column(name = "target_audience", length = 255)
    private String targetAudience;

    @Column(columnDefinition = "TEXT")
    private String tags;

    @Column(name = "cover_image_url", length = 500)
    private String coverImageUrl;

    @Column(name = "certificate_enabled")
    @Builder.Default
    private boolean certificateEnabled = false;

    @Column(name = "average_rating", precision = 3, scale = 2)
    @Builder.Default
    private BigDecimal averageRating = new BigDecimal("5.00");

    @Column(name = "review_count")
    @Builder.Default
    private int reviewCount = 0;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
