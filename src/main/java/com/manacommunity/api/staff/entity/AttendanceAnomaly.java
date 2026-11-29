package com.manacommunity.api.staff.entity;

import com.manacommunity.api.staff.enums.AnomalyType;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "staff_attendance_anomaly",
    indexes = @Index(name = "idx_anomaly_staff", columnList = "staff_id"))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class AttendanceAnomaly {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long staffId;

    private Long communityId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private AnomalyType anomalyType;

    @Column(length = 20)
    @Builder.Default
    private String severity = "HIGH";

    @Column(columnDefinition = "TEXT")
    private String details;

    /** Source punch id when applicable. */
    private Long attendancePunchId;

    @Column(length = 20)
    @Builder.Default
    private String status = "FLAGGED";

    @Builder.Default
    private LocalDateTime flaggedAt = LocalDateTime.now();

    private LocalDateTime reviewedAt;
    private Long reviewedBy;
}
