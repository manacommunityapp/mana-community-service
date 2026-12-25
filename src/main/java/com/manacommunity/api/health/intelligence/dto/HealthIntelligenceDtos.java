package com.manacommunity.api.health.intelligence.dto;

import com.manacommunity.platform.privacy.PatientRecord;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public class HealthIntelligenceDtos {

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class BiomarkerReferenceRangeDto {
        private String rangeTier;
        private String sex;
        private BigDecimal lowValue;
        private BigDecimal highValue;
        private String unit;
        private String sourceName;
        private String clinicalContext;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class BiomarkerCatalogItemDto {
        private String code;
        private String name;
        private String category;
        private String defaultUnit;
        private String fhirLoincCode;
        private String educationalSummary;
        private List<BiomarkerReferenceRangeDto> referenceRanges;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ExtractedMeasurementDto {
        private String biomarkerCode;
        private String biomarkerName;
        private String category;
        private BigDecimal numericValue;
        private String unit;
        private BigDecimal labReferenceLow;
        private BigDecimal labReferenceHigh;
        private String labReferenceText;
        private String statusFlag;
        private String confidence;
        private boolean needsVerification;
        private String rawLine;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ExtractReportRequest {
        @NotNull(message = "Choose a patient profile.")
        private UUID patientId;
        private Long medicalRecordId;
        @Size(max = 255)
        private String sourceFilename;
        @Size(max = 100)
        private String sourceMimeType;
        @Size(max = 200)
        private String labName;
        private LocalDate reportDate;
        @Size(max = 100000)
        private String rawText;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ReportExtractionDto {
        private UUID extractionUuid;
        private UUID patientId;
        private Long medicalRecordId;
        private String sourceFilename;
        private String sourceMimeType;
        private String labName;
        private LocalDate reportDate;
        private String status;
        private List<ExtractedMeasurementDto> extractedMeasurements;
        private List<String> warnings;
        private LocalDateTime createdAt;
        private LocalDateTime verifiedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class VerifyExtractionRequest {
        private String labName;
        private LocalDate reportDate;
        private Long medicalRecordId;
        private boolean createMedicalRecordIfAbsent;
        private String recordTitle;
        private String documentFileUrl;
        @NotNull
        private List<ExtractedMeasurementDto> measurements;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CreateBiomarkerObservationRequest {
        @NotNull(message = "Choose a patient profile.")
        private UUID patientId;
        private Long medicalRecordId;
        @NotBlank(message = "Biomarker code or name is required.")
        @Size(max = 64)
        private String biomarkerCode;
        @Size(max = 150)
        private String biomarkerName;
        @Size(max = 40)
        private String category;
        @NotNull(message = "Measured value is required.")
        private BigDecimal numericValue;
        @NotBlank(message = "Unit is required.")
        @Size(max = 32)
        private String unit;
        private BigDecimal labReferenceLow;
        private BigDecimal labReferenceHigh;
        @Size(max = 200)
        private String labReferenceText;
        @Size(max = 200)
        private String labName;
        private LocalDate observedDate;
        @Size(max = 2000)
        private String notes;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class BiomarkerObservationDto implements PatientRecord {
        @com.fasterxml.jackson.annotation.JsonIgnore
        private Long patientUserId;
        @com.fasterxml.jackson.annotation.JsonIgnore
        private Long communityId;
        private Long id;
        private UUID observationUuid;
        private UUID patientId;
        private Long medicalRecordId;
        private String biomarkerCode;
        private String biomarkerName;
        private String category;
        private BigDecimal numericValue;
        private String unit;
        private BigDecimal labReferenceLow;
        private BigDecimal labReferenceHigh;
        private String labReferenceText;
        private String referenceSource;
        private String statusFlag;
        private String labName;
        private LocalDate observedDate;
        private Boolean verifiedByResident;
        private String notes;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class BiomarkerTrendDto {
        private UUID patientId;
        private BiomarkerCatalogItemDto definition;
        private List<BiomarkerObservationDto> points;
        private BiomarkerObservationDto latest;
        private BiomarkerObservationDto previous;
        private BigDecimal deltaFromPrevious;
        private BigDecimal percentChange;
        private String trendDirection;
        private String trendExplanation;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ReportComparisonRowDto {
        private String biomarkerCode;
        private String biomarkerName;
        private String category;
        private String unit;
        private BigDecimal baselineValue;
        private String baselineStatus;
        private BigDecimal comparisonValue;
        private String comparisonStatus;
        private BigDecimal delta;
        private BigDecimal percentChange;
        private String direction;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CompareReportsResponse {
        private UUID patientId;
        private LocalDate baselineDate;
        private LocalDate comparisonDate;
        private List<ReportComparisonRowDto> rows;
        private List<String> missingInBaseline;
        private List<String> missingInComparison;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class MedicationSupplementDto implements PatientRecord {
        @com.fasterxml.jackson.annotation.JsonIgnore
        private Long patientUserId;
        @com.fasterxml.jackson.annotation.JsonIgnore
        private Long communityId;
        private Long id;
        private UUID itemUuid;
        private UUID patientId;
        private String itemType;
        private String name;
        private String dosage;
        private String frequency;
        private String scheduleTime;
        private LocalDate startDate;
        private LocalDate endDate;
        private String prescribedBy;
        private Long linkedRecordId;
        private Boolean reminderEnabled;
        private Boolean isActive;
        private String notes;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CreateMedicationSupplementRequest {
        @NotNull(message = "Choose a patient profile.")
        private UUID patientId;
        @Size(max = 24)
        private String itemType;
        @NotBlank(message = "Name is required.")
        @Size(max = 200)
        private String name;
        @Size(max = 120)
        private String dosage;
        @Size(max = 120)
        private String frequency;
        @Size(max = 80)
        private String scheduleTime;
        private LocalDate startDate;
        private LocalDate endDate;
        @Size(max = 150)
        private String prescribedBy;
        private Long linkedRecordId;
        private Boolean reminderEnabled;
        @Size(max = 2000)
        private String notes;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ConsentGrantDto {
        private UUID grantUuid;
        private UUID patientId;
        private Long ownerUserId;
        private Long granteeUserId;
        private String granteeName;
        private String granteeRole;
        private List<String> allowedScopes;
        private String purpose;
        private LocalDateTime validFrom;
        private LocalDateTime validUntil;
        private Boolean revoked;
        private LocalDateTime revokedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CreateConsentGrantRequest {
        @NotNull(message = "Choose a patient profile.")
        private UUID patientId;
        private Long granteeUserId;
        @NotBlank(message = "Enter recipient name.")
        @Size(max = 200)
        private String granteeName;
        @NotBlank(message = "Choose recipient role.")
        @Size(max = 40)
        private String granteeRole;
        @NotNull(message = "Select at least one data scope.")
        private List<String> allowedScopes;
        @NotBlank(message = "Specify sharing purpose.")
        @Size(max = 300)
        private String purpose;
        private Integer durationDays;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AccessLogEntryDto {
        private Long id;
        private Long accessorId;
        private String accessorType;
        private String recordType;
        private String recordId;
        private String accessPurpose;
        private String accessedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class SharedPatientRecordsDto {
        private UUID grantUuid;
        private UUID patientId;
        private String patientName;
        private List<String> grantedScopes;
        private String purpose;
        private LocalDateTime validUntil;
        private List<BiomarkerObservationDto> biomarkers;
        private List<MedicationSupplementDto> medications;
        private List<com.manacommunity.api.health.dto.HealthDtos.MedicalRecordDto> medicalRecords;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class OverviewNextStepDto {
        private String id;
        private String title;
        private String description;
        private String actionType;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class HealthOverviewDto {
        private UUID patientId;
        private String patientName;
        private int recordsCount;
        private int upcomingAppointmentsCount;
        private int activeCareJourneysCount;
        private int biomarkersTrackedCount;
        private int activeMedicationsCount;
        private int activeConsentsCount;
        private com.manacommunity.api.health.dto.HealthDtos.MedicalRecordDto latestRecord;
        private List<BiomarkerObservationDto> recentMeasurements;
        private List<OverviewNextStepDto> nextSteps;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CreateAiSessionRequest {
        @NotNull(message = "Choose a patient profile.")
        private UUID patientId;
        @Size(max = 200)
        private String title;
        private Boolean aiConsentAcked;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AskAiRequest {
        @NotBlank(message = "Enter a question.")
        @Size(max = 2000)
        private String message;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AiSourceCitationDto {
        private String sourceType;
        private String title;
        private String date;
        private String detail;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AiMessageDto {
        private Long id;
        private String role;
        private String content;
        private List<AiSourceCitationDto> sources;
        private String missingDataNotes;
        private String safetyNotice;
        private LocalDateTime createdAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AiSessionDto {
        private UUID sessionUuid;
        private UUID patientId;
        private String title;
        private Boolean aiConsentAcked;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class HealthExportBundleDto {
        private String exportedAt;
        private UUID patientId;
        private String patientName;
        private List<com.manacommunity.api.health.dto.HealthDtos.MedicalRecordDto> medicalRecords;
        private List<BiomarkerObservationDto> biomarkerObservations;
        private List<MedicationSupplementDto> medicationsAndSupplements;
        private List<ConsentGrantDto> consentGrants;
        private List<AccessLogEntryDto> accessLogs;
    }
}
