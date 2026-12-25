package com.manacommunity.api.health.intelligence.entity;

import com.manacommunity.api.model.common.BaseAuditEntity;
import com.manacommunity.platform.privacy.PatientRecord;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "health_biomarker_observation", schema = "manacommunity")
@Data
@EqualsAndHashCode(callSuper = false)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthBiomarkerObservation extends BaseAuditEntity implements PatientRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "observation_uuid", nullable = false, unique = true)
    @Builder.Default
    private UUID observationUuid = UUID.randomUUID();

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "resident_user_id", nullable = false)
    private Long residentUserId;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(name = "medical_record_id")
    private Long medicalRecordId;

    @Column(name = "extraction_id")
    private Long extractionId;

    @Column(name = "biomarker_code", nullable = false, length = 64)
    private String biomarkerCode;

    @Column(name = "biomarker_name", nullable = false, length = 150)
    private String biomarkerName;

    @Column(nullable = false, length = 40)
    private String category;

    @Column(name = "numeric_value", nullable = false, precision = 14, scale = 4)
    private BigDecimal numericValue;

    @Column(nullable = false, length = 32)
    private String unit;

    @Column(name = "lab_reference_low", precision = 14, scale = 4)
    private BigDecimal labReferenceLow;

    @Column(name = "lab_reference_high", precision = 14, scale = 4)
    private BigDecimal labReferenceHigh;

    @Column(name = "lab_reference_text", length = 200)
    private String labReferenceText;

    @Column(name = "reference_source", length = 200)
    private String referenceSource;

    @Column(name = "status_flag", nullable = false, length = 32)
    @Builder.Default
    private String statusFlag = "UNSPECIFIED";

    @Column(name = "lab_name", length = 200)
    private String labName;

    @Column(name = "observed_date", nullable = false)
    private LocalDate observedDate;

    @Column(name = "verified_by_resident", nullable = false)
    @Builder.Default
    private Boolean verifiedByResident = true;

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
