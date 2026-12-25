package com.manacommunity.api.health;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.health.entity.HealthMedicalRecord;
import com.manacommunity.api.health.entity.HealthPatient;
import com.manacommunity.api.health.enums.HealthEnums.FamilyRelationship;
import com.manacommunity.api.health.enums.HealthEnums.RecordType;
import com.manacommunity.api.health.intelligence.dto.HealthIntelligenceDtos.*;
import com.manacommunity.api.health.intelligence.entity.*;
import com.manacommunity.api.health.intelligence.repository.*;
import com.manacommunity.api.health.intelligence.service.HealthIntelligenceService;
import com.manacommunity.api.health.intelligence.service.ReportParserEngine;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.health.repository.HealthCareJourneyRepository;
import com.manacommunity.api.health.repository.HealthMedicalRecordRepository;
import com.manacommunity.api.health.repository.HealthPatientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HealthIntelligenceTest {

    @Mock private BiomarkerDefinitionRepository definitionRepo;
    @Mock private BiomarkerReferenceRangeRepository rangeRepo;
    @Mock private HealthReportExtractionRepository extractionRepo;
    @Mock private HealthBiomarkerObservationRepository observationRepo;
    @Mock private HealthMedicationSupplementRepository medicationRepo;
    @Mock private HealthRecordConsentGrantRepository consentRepo;
    @Mock private HealthAiSessionRepository aiSessionRepo;
    @Mock private HealthAiMessageRepository aiMessageRepo;
    @Mock private HealthPatientRepository patientRepo;
    @Mock private HealthMedicalRecordRepository medicalRecordRepo;
    @Mock private HealthAppointmentRepository appointmentRepo;
    @Mock private HealthCareJourneyRepository careJourneyRepo;

    private HealthIntelligenceService service;
    private ReportParserEngine parserEngine;
    private UUID patientUuid;
    private HealthPatient patient;
    private List<BiomarkerDefinition> catalog;

    @BeforeEach
    void setup() {
        parserEngine = new ReportParserEngine();
        service = new HealthIntelligenceService(
                definitionRepo, rangeRepo, extractionRepo, observationRepo,
                medicationRepo, consentRepo, aiSessionRepo, aiMessageRepo,
                patientRepo, medicalRecordRepo, appointmentRepo, careJourneyRepo,
                parserEngine, new ObjectMapper());

        patientUuid = UUID.randomUUID();
        patient = HealthPatient.builder()
                .id(10L)
                .tenantId(1L)
                .residentUserId(7L)
                .patientUuid(patientUuid)
                .fullName("Ananya Rao")
                .relationship(FamilyRelationship.SELF)
                .build();

        catalog = List.of(
                BiomarkerDefinition.builder()
                        .code("HBA1C").name("HbA1c (Glycated Hemoglobin)").aliases("hba1c,a1c")
                        .category("METABOLIC").defaultUnit("%")
                        .educationalSummary("Average blood glucose over 2 to 3 months.").build(),
                BiomarkerDefinition.builder()
                        .code("VITAMIN_D").name("25-Hydroxy Vitamin D").aliases("vitamin d,vit d")
                        .category("VITAMINS_MINERALS").defaultUnit("ng/mL")
                        .educationalSummary("Reflects body vitamin D stores.").build()
        );
    }

    @Test
    void extractsLabReportTextAndFlagsUncertainItemsWithoutInventingValues() {
        when(patientRepo.findByPatientUuid(patientUuid)).thenReturn(Optional.of(patient));
        when(definitionRepo.findByIsActiveTrueOrderByCategoryAscNameAsc()).thenReturn(catalog);
        when(extractionRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        ExtractReportRequest req = ExtractReportRequest.builder()
                .patientId(patientUuid)
                .rawText("City Diagnostics Laboratory\n2026-12-20\nHbA1c: 5.6 % (4.0 - 5.6)\nVitamin D: 32 ng/mL (30 - 100)")
                .build();

        ReportExtractionDto dto = service.extractFromText(1L, 7L, false, req);

        assertThat(dto.getStatus()).isEqualTo("PENDING_VERIFICATION");
        assertThat(dto.getLabName()).isEqualTo("City Diagnostics Laboratory");
        assertThat(dto.getReportDate()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(dto.getExtractedMeasurements()).hasSize(2);
        assertThat(dto.getExtractedMeasurements().get(0).getBiomarkerCode()).isEqualTo("HBA1C");
        assertThat(dto.getExtractedMeasurements().get(0).getNumericValue()).isEqualByComparingTo("5.6");
        assertThat(dto.getExtractedMeasurements().get(1).getBiomarkerCode()).isEqualTo("VITAMIN_D");
        assertThat(dto.getExtractedMeasurements().get(1).getNumericValue()).isEqualByComparingTo("32");
    }

    @Test
    void calculatesTrendAndFlagsImprovingBiomarkerWithSourceAttribution() {
        when(patientRepo.findByPatientUuid(patientUuid)).thenReturn(Optional.of(patient));
        when(definitionRepo.findByCodeIgnoreCase("VITAMIN_D")).thenReturn(Optional.of(catalog.get(1)));
        when(rangeRepo.findByBiomarkerCodeOrderByRangeTierAscSexAsc("VITAMIN_D")).thenReturn(List.of(
                BiomarkerReferenceRange.builder()
                        .biomarkerCode("VITAMIN_D").rangeTier("CLINICAL_TARGET").sex("ALL")
                        .lowValue(new BigDecimal("30")).highValue(new BigDecimal("100"))
                        .unit("ng/mL").sourceName("Endocrine Society Reference Interval").build()
        ));
        when(observationRepo.findByTenantIdAndPatientIdAndBiomarkerCodeIgnoreCaseOrderByObservedDateAscCreatedAtAsc(1L, patientUuid, "VITAMIN_D"))
                .thenReturn(List.of(
                        HealthBiomarkerObservation.builder()
                                .id(1L).tenantId(1L).residentUserId(7L).patientId(patientUuid)
                                .biomarkerCode("VITAMIN_D").biomarkerName("25-Hydroxy Vitamin D")
                                .category("VITAMINS_MINERALS").numericValue(new BigDecimal("24"))
                                .unit("ng/mL").statusFlag("LOW").observedDate(LocalDate.of(2026, 9, 15)).build(),
                        HealthBiomarkerObservation.builder()
                                .id(2L).tenantId(1L).residentUserId(7L).patientId(patientUuid)
                                .biomarkerCode("VITAMIN_D").biomarkerName("25-Hydroxy Vitamin D")
                                .category("VITAMINS_MINERALS").numericValue(new BigDecimal("32"))
                                .unit("ng/mL").statusFlag("NORMAL").observedDate(LocalDate.of(2026, 12, 20)).build()
                ));

        BiomarkerTrendDto trend = service.getBiomarkerTrend(1L, 7L, false, patientUuid, "VITAMIN_D");

        assertThat(trend.getDeltaFromPrevious()).isEqualByComparingTo("8");
        assertThat(trend.getTrendDirection()).isEqualTo("IMPROVING");
        assertThat(trend.getDefinition().getReferenceRanges()).hasSize(1);
        assertThat(trend.getDefinition().getReferenceRanges().get(0).getSourceName())
                .isEqualTo("Endocrine Society Reference Interval");
    }

    @Test
    void enforcesOwnershipAndConsentScopeIsolation() {
        when(patientRepo.findByPatientUuid(patientUuid)).thenReturn(Optional.of(patient));
        when(consentRepo.findByTenantIdAndPatientIdAndRevokedFalseOrderByCreatedAtDesc(1L, patientUuid))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.getObservations(1L, 99L, false, patientUuid, null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void sharedGranteeOnlyReceivesConsentedScopes() {
        UUID grantUuid = UUID.randomUUID();
        when(consentRepo.findByTenantIdAndGranteeUserIdAndRevokedFalseOrderByCreatedAtDesc(1L, 55L))
                .thenReturn(List.of(HealthRecordConsentGrant.builder()
                        .grantUuid(grantUuid).tenantId(1L).patientId(patientUuid).ownerUserId(7L)
                        .granteeUserId(55L).granteeName("Dr. Mehta").granteeRole("DOCTOR")
                        .allowedScopes("BIOMARKERS,LAB_REPORTS").purpose("Follow-up review")
                        .revoked(false).build()));
        when(patientRepo.findByPatientUuid(patientUuid)).thenReturn(Optional.of(patient));
        when(observationRepo.findByTenantIdAndPatientIdOrderByObservedDateDescCreatedAtDesc(1L, patientUuid))
                .thenReturn(List.of(HealthBiomarkerObservation.builder()
                        .id(1L).tenantId(1L).residentUserId(7L).patientId(patientUuid)
                        .biomarkerCode("HBA1C").biomarkerName("HbA1c").category("METABOLIC")
                        .numericValue(new BigDecimal("5.6")).unit("%").statusFlag("NORMAL")
                        .observedDate(LocalDate.of(2026, 12, 20)).build()));
        when(medicalRecordRepo.findByTenantIdAndPatientIdOrderByRecordDateDesc(1L, patientUuid))
                .thenReturn(List.of(
                        HealthMedicalRecord.builder().id(11L).tenantId(1L).patientId(patientUuid)
                                .recordType(RecordType.LAB_REPORT).title("Lipid Panel").recordDate(LocalDate.of(2026, 12, 20)).build(),
                        HealthMedicalRecord.builder().id(12L).tenantId(1L).patientId(patientUuid)
                                .recordType(RecordType.PRESCRIPTION).title("Private Rx").recordDate(LocalDate.of(2026, 12, 20)).build()
                ));

        List<SharedPatientRecordsDto> shared = service.listSharedForGrantee(1L, 55L);

        assertThat(shared).hasSize(1);
        assertThat(shared.get(0).getBiomarkers()).hasSize(1);
        assertThat(shared.get(0).getMedications()).isEmpty();
        assertThat(shared.get(0).getMedicalRecords()).extracting(r -> r.getTitle()).containsExactly("Lipid Panel");
    }

    @Test
    void aiAssistantRequiresConsentAndCitesSourcesWithSafetyDisclaimer() {
        UUID sessionUuid = UUID.randomUUID();
        assertThatThrownBy(() -> service.createAiSession(1L, 7L, false,
                CreateAiSessionRequest.builder().patientId(patientUuid).aiConsentAcked(false).build()))
                .isInstanceOf(IllegalArgumentException.class);

        when(aiSessionRepo.findBySessionUuid(sessionUuid)).thenReturn(Optional.of(
                HealthAiSession.builder().id(5L).sessionUuid(sessionUuid).tenantId(1L)
                        .residentUserId(7L).patientId(patientUuid).aiConsentAcked(true).build()));
        when(patientRepo.findByPatientUuid(patientUuid)).thenReturn(Optional.of(patient));
        when(definitionRepo.findByIsActiveTrueOrderByCategoryAscNameAsc()).thenReturn(catalog);
        when(observationRepo.findByTenantIdAndPatientIdOrderByObservedDateDescCreatedAtDesc(1L, patientUuid))
                .thenReturn(List.of(
                        HealthBiomarkerObservation.builder()
                                .id(2L).tenantId(1L).residentUserId(7L).patientId(patientUuid)
                                .biomarkerCode("VITAMIN_D").biomarkerName("25-Hydroxy Vitamin D")
                                .category("VITAMINS_MINERALS").numericValue(new BigDecimal("32"))
                                .unit("ng/mL").labName("Metro Lab").observedDate(LocalDate.of(2026, 12, 20)).build(),
                        HealthBiomarkerObservation.builder()
                                .id(1L).tenantId(1L).residentUserId(7L).patientId(patientUuid)
                                .biomarkerCode("VITAMIN_D").biomarkerName("25-Hydroxy Vitamin D")
                                .category("VITAMINS_MINERALS").numericValue(new BigDecimal("24"))
                                .unit("ng/mL").labName("Metro Lab").observedDate(LocalDate.of(2026, 9, 15)).build()
                ));
        when(medicalRecordRepo.findByTenantIdAndPatientIdOrderByRecordDateDesc(1L, patientUuid)).thenReturn(List.of());
        when(medicationRepo.findByTenantIdAndPatientIdOrderByIsActiveDescStartDateDesc(1L, patientUuid)).thenReturn(List.of());
        when(appointmentRepo.findByTenantIdAndBookedByUserIdOrderBySlotDateDescSlotStartTimeDesc(1L, 7L)).thenReturn(List.of());
        when(aiMessageRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(aiSessionRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        AiMessageDto msg = service.askAiAssistant(1L, 7L, false, sessionUuid,
                AskAiRequest.builder().message("Explain my Vitamin D change").build());

        assertThat(msg.getContent()).contains("32 ng/mL").contains("24 ng/mL").contains("Increased by 8 ng/mL");
        assertThat(msg.getSources()).hasSize(2);
        assertThat(msg.getSafetyNotice()).contains("does not diagnose");
    }

    @Test
    void aiAssistantFallsBackCleanlyWhenRemoteConciergeUnavailable() {
        UUID sessionUuid = UUID.randomUUID();
        service.configureAiConciergeEndpoint("http://127.0.0.1:1", "secret");
        when(aiSessionRepo.findBySessionUuid(sessionUuid)).thenReturn(Optional.of(
                HealthAiSession.builder().id(6L).sessionUuid(sessionUuid).tenantId(1L)
                        .residentUserId(7L).patientId(patientUuid).aiConsentAcked(true).build()));
        when(patientRepo.findByPatientUuid(patientUuid)).thenReturn(Optional.of(patient));
        when(definitionRepo.findByIsActiveTrueOrderByCategoryAscNameAsc()).thenReturn(catalog);
        when(observationRepo.findByTenantIdAndPatientIdOrderByObservedDateDescCreatedAtDesc(1L, patientUuid)).thenReturn(List.of());
        when(medicalRecordRepo.findByTenantIdAndPatientIdOrderByRecordDateDesc(1L, patientUuid)).thenReturn(List.of());
        when(medicationRepo.findByTenantIdAndPatientIdOrderByIsActiveDescStartDateDesc(1L, patientUuid)).thenReturn(List.of());
        when(appointmentRepo.findByTenantIdAndBookedByUserIdOrderBySlotDateDescSlotStartTimeDesc(1L, 7L)).thenReturn(List.of());
        when(aiMessageRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(aiSessionRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        AiMessageDto msg = service.askAiAssistant(1L, 7L, false, sessionUuid,
                AskAiRequest.builder().message("Summarize my records").build());

        assertThat(msg.getContent()).contains("Ananya Rao");
        assertThat(msg.getSafetyNotice()).contains("does not diagnose");
    }
}
