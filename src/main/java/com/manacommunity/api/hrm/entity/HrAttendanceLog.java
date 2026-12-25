package com.manacommunity.api.hrm.entity;

import com.manacommunity.api.hrm.enums.AttendanceEventType;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "hr_attendance_logs")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HrAttendanceLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private HrEmployee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 20)
    private AttendanceEventType eventType;

    @Column(name = "event_time", nullable = false)
    private LocalDateTime eventTime;

    @Column(name = "source", length = 30)
    private String source;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "device_id", length = 150)
    private String deviceId;

    @jakarta.persistence.Column(name = "selfie_media_id", length = 64)
    private String selfieMediaId;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    /** Set when someone else recorded this punch (supervisor punch); null for the employee's own. */
    @Column(name = "recorded_by_user_id")
    private Long recordedByUserId;

    /** The phone's id for a punch recorded offline and synced later; unique, so a replay is recorded once. */
    @Column(name = "offline_punch_id", length = 64, unique = true)
    private String offlinePunchId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
