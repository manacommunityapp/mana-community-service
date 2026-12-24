package com.manacommunity.api.automation.rules;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "society_automation_settings")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SocietyAutomationSettings {
    @Id
    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "dues_reminder_enabled", nullable = false)
    @Builder.Default
    private boolean duesReminderEnabled = true;

    @Column(name = "dues_reminder_days_after", nullable = false)
    @Builder.Default
    private int duesReminderDaysAfter = 3;

    @Column(name = "dues_reminder_every_days", nullable = false)
    @Builder.Default
    private int duesReminderEveryDays = 7;

    @Column(name = "overstay_enabled", nullable = false)
    @Builder.Default
    private boolean overstayEnabled = true;

    @Column(name = "overstay_hours", nullable = false)
    @Builder.Default
    private int overstayHours = 3;

    @Column(name = "last_dues_run_at")
    private LocalDateTime lastDuesRunAt;

    @Column(name = "last_dues_sent", nullable = false)
    @Builder.Default
    private int lastDuesSent = 0;

    @Column(name = "last_overstay_run_at")
    private LocalDateTime lastOverstayRunAt;

    @Column(name = "last_overstay_alerts", nullable = false)
    @Builder.Default
    private int lastOverstayAlerts = 0;

    @Column(name = "updated_by")
    private Long updatedBy;

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
