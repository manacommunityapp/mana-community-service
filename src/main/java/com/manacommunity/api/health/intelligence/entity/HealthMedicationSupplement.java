package com.manacommunity.api.health.intelligence.entity;

import com.manacommunity.api.model.common.BaseAuditEntity;
import com.manacommunity.platform.privacy.PatientRecord;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "health_medication_supplement", schema = "manacommunity")
@Data
@EqualsAndHashCode(callSuper = false)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthMedicationSupplement extends BaseAuditEntity implements PatientRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_uuid", nullable = false, unique = true)
    @Builder.Default
    private UUID itemUuid = UUID.randomUUID();

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "resident_user_id", nullable = false)
    private Long residentUserId;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(name = "item_type", nullable = false, length = 24)
    @Builder.Default
    private String itemType = "MEDICATION";

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 120)
    private String dosage;

    @Column(length = 120)
    private String frequency;

    @Column(name = "schedule_time", length = 80)
    private String scheduleTime;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "prescribed_by", length = 150)
    private String prescribedBy;

    @Column(name = "linked_record_id")
    private Long linkedRecordId;

    @Column(name = "reminder_enabled", nullable = false)
    @Builder.Default
    private Boolean reminderEnabled = true;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Override
    public Long getPatientUserId() {
        return residentUserId;
    }

    @Override
    public Long getCommunityId() {
        return tenantId;
    }
}
