package com.manacommunity.api.health.intelligence.entity;

import com.manacommunity.api.model.common.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "health_report_extraction", schema = "manacommunity")
@Data
@EqualsAndHashCode(callSuper = false)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthReportExtraction extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "extraction_uuid", nullable = false, unique = true)
    @Builder.Default
    private UUID extractionUuid = UUID.randomUUID();

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "resident_user_id", nullable = false)
    private Long residentUserId;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(name = "medical_record_id")
    private Long medicalRecordId;

    @Column(name = "source_filename", length = 255)
    private String sourceFilename;

    @Column(name = "source_mime_type", length = 100)
    private String sourceMimeType;

    @Column(name = "lab_name", length = 200)
    private String labName;

    @Column(name = "report_date")
    private LocalDate reportDate;

    @Column(name = "raw_text", columnDefinition = "TEXT")
    private String rawText;

    @Column(name = "extracted_json", nullable = false, columnDefinition = "TEXT")
    private String extractedJson;

    @Column(nullable = false, length = 32)
    @Builder.Default
    private String status = "PENDING_VERIFICATION";

    @Column(name = "verified_by_user_id")
    private Long verifiedByUserId;

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;
}
