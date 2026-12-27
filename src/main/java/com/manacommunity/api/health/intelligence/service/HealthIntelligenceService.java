package com.manacommunity.api.health.intelligence.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.health.dto.HealthDtos.AppointmentDto;
import com.manacommunity.api.health.dto.HealthDtos.MedicalRecordDto;
import com.manacommunity.api.health.entity.HealthAppointment;
import com.manacommunity.api.health.entity.HealthCareJourney;
import com.manacommunity.api.health.entity.HealthMedicalRecord;
import com.manacommunity.api.health.entity.HealthPatient;
import com.manacommunity.api.health.enums.HealthEnums.AppointmentStatus;
import com.manacommunity.api.health.enums.HealthEnums.RecordType;
import com.manacommunity.api.health.intelligence.dto.HealthIntelligenceDtos.*;
import com.manacommunity.api.health.intelligence.entity.*;
import com.manacommunity.api.health.intelligence.repository.*;
import com.manacommunity.api.health.intelligence.service.ReportParserEngine.ParsedReport;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.health.repository.HealthCareJourneyRepository;
import com.manacommunity.api.health.repository.HealthMedicalRecordRepository;
import com.manacommunity.api.health.repository.HealthPatientRepository;
import com.manacommunity.platform.privacy.HealthDataAccess;
import com.manacommunity.platform.privacy.HealthDataAccessLogRepository;
import com.manacommunity.platform.privacy.HealthDataAccessLogger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class HealthIntelligenceService {

    public static final String AI_SAFETY_NOTICE =
            "Informational summary based only on your authorized Mana Health records. " +
            "This assistant does not diagnose conditions, prescribe medications, or replace clinical advice from a qualified healthcare professional.";

    private final BiomarkerDefinitionRepository definitionRepo;
    private final BiomarkerReferenceRangeRepository rangeRepo;
    private final HealthReportExtractionRepository extractionRepo;
    private final HealthBiomarkerObservationRepository observationRepo;
    private final HealthMedicationSupplementRepository medicationRepo;
    private final HealthRecordConsentGrantRepository consentRepo;
    private final HealthAiSessionRepository aiSessionRepo;
    private final HealthAiMessageRepository aiMessageRepo;
    private final HealthPatientRepository patientRepo;
    private final HealthMedicalRecordRepository medicalRecordRepo;
    private final HealthAppointmentRepository appointmentRepo;
    private final HealthCareJourneyRepository careJourneyRepo;
    private final ReportParserEngine parserEngine;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private HealthDataAccessLogger accessLogger;

    @Autowired(required = false)
    private HealthDataAccessLogRepository accessLogRepo;

    @Value("${mana.ai-concierge.url:}")
    private String aiConciergeUrl = "";

    @Value("${mana.ai-concierge.secret:}")
    private String aiConciergeSecret = "";

    private final HttpClient aiHttpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public HealthIntelligenceService(
            BiomarkerDefinitionRepository definitionRepo,
            BiomarkerReferenceRangeRepository rangeRepo,
            HealthReportExtractionRepository extractionRepo,
            HealthBiomarkerObservationRepository observationRepo,
            HealthMedicationSupplementRepository medicationRepo,
            HealthRecordConsentGrantRepository consentRepo,
            HealthAiSessionRepository aiSessionRepo,
            HealthAiMessageRepository aiMessageRepo,
            HealthPatientRepository patientRepo,
            HealthMedicalRecordRepository medicalRecordRepo,
            HealthAppointmentRepository appointmentRepo,
            HealthCareJourneyRepository careJourneyRepo,
            ReportParserEngine parserEngine,
            ObjectMapper objectMapper) {
        this.definitionRepo = definitionRepo;
        this.rangeRepo = rangeRepo;
        this.extractionRepo = extractionRepo;
        this.observationRepo = observationRepo;
        this.medicationRepo = medicationRepo;
        this.consentRepo = consentRepo;
        this.aiSessionRepo = aiSessionRepo;
        this.aiMessageRepo = aiMessageRepo;
        this.patientRepo = patientRepo;
        this.medicalRecordRepo = medicalRecordRepo;
        this.appointmentRepo = appointmentRepo;
        this.careJourneyRepo = careJourneyRepo;
        this.parserEngine = parserEngine;
        this.objectMapper = objectMapper;
    }

    // ── Health Overview ──────────────────────────────────────────────────────

    // Auto-creates a SELF HealthPatient profile on first visit, so this cannot be read-only.
    @Transactional
    public HealthOverviewDto getOverview(Long tenantId, Long callerUserId, boolean isAdmin, UUID requestedPatientId) {
        HealthPatient patient = resolveTargetPatient(tenantId, callerUserId, isAdmin, requestedPatientId);
        UUID patientId = patient.getPatientUuid();

        List<HealthMedicalRecord> records = medicalRecordRepo.findByTenantIdAndPatientIdOrderByRecordDateDesc(tenantId, patientId);
        List<HealthBiomarkerObservation> observations = observationRepo.findByTenantIdAndPatientIdOrderByObservedDateDescCreatedAtDesc(tenantId, patientId);
        List<HealthMedicationSupplement> meds = medicationRepo.findByTenantIdAndPatientIdOrderByIsActiveDescStartDateDesc(tenantId, patientId);
        List<HealthRecordConsentGrant> consents = consentRepo.findByTenantIdAndPatientIdAndRevokedFalseOrderByCreatedAtDesc(tenantId, patientId)
                .stream().filter(HealthIntelligenceService::isGrantCurrentlyValid).toList();
        List<HealthAppointment> appointments = appointmentRepo.findByTenantIdAndBookedByUserIdOrderBySlotDateDescSlotStartTimeDesc(tenantId, patient.getResidentUserId());
        List<HealthCareJourney> journeys = careJourneyRepo.findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(tenantId, patient.getResidentUserId());

        int upcomingCount = (int) appointments.stream()
                .filter(a -> a.getStatus() == AppointmentStatus.REQUESTED || a.getStatus() == AppointmentStatus.CONFIRMED)
                .filter(a -> a.getSlotDate() == null || !a.getSlotDate().isBefore(LocalDate.now()))
                .count();

        long distinctBiomarkers = observations.stream()
                .map(o -> o.getBiomarkerCode().toUpperCase(Locale.ROOT))
                .distinct().count();
        int activeMeds = (int) meds.stream().filter(m -> Boolean.TRUE.equals(m.getIsActive())).count();

        MedicalRecordDto latestRecordDto = records.isEmpty() ? null : mapMedicalRecord(records.get(0));

        // Latest observation per biomarker (top 6)
        Map<String, HealthBiomarkerObservation> latestByCode = new LinkedHashMap<>();
        for (HealthBiomarkerObservation obs : observations) {
            latestByCode.putIfAbsent(obs.getBiomarkerCode().toUpperCase(Locale.ROOT), obs);
        }
        List<BiomarkerObservationDto> recentMeasurements = latestByCode.values().stream()
                .limit(6)
                .map(this::mapObservation)
                .collect(Collectors.toList());

        List<OverviewNextStepDto> nextSteps = buildNextSteps(tenantId, patient, records, observations, journeys);

        return HealthOverviewDto.builder()
                .patientId(patientId)
                .patientName(patient.getFullName())
                .recordsCount(records.size())
                .upcomingAppointmentsCount(upcomingCount)
                .activeCareJourneysCount(journeys.size())
                .biomarkersTrackedCount((int) distinctBiomarkers)
                .activeMedicationsCount(activeMeds)
                .activeConsentsCount(consents.size())
                .latestRecord(latestRecordDto)
                .recentMeasurements(recentMeasurements)
                .nextSteps(nextSteps)
                .build();
    }

    private List<OverviewNextStepDto> buildNextSteps(
            Long tenantId,
            HealthPatient patient,
            List<HealthMedicalRecord> records,
            List<HealthBiomarkerObservation> observations,
            List<HealthCareJourney> journeys) {
        List<OverviewNextStepDto> steps = new ArrayList<>();
        long pendingExtractions = extractionRepo.findByTenantIdAndPatientIdOrderByCreatedAtDesc(tenantId, patient.getPatientUuid())
                .stream().filter(e -> "PENDING_VERIFICATION".equals(e.getStatus())).count();
        if (pendingExtractions > 0) {
            steps.add(OverviewNextStepDto.builder()
                    .id("verify-report")
                    .title("Verify extracted lab values")
                    .description(pendingExtractions + " uploaded report(s) waiting for your confirmation before saving to biomarker trends.")
                    .actionType("VERIFY_EXTRACTION")
                    .build());
        }
        if (records.isEmpty() || observations.isEmpty()) {
            steps.add(OverviewNextStepDto.builder()
                    .id("upload-report")
                    .title("Upload a health report")
                    .description("Upload PDF, CSV, or report text to structure biomarkers and track trends over time.")
                    .actionType("UPLOAD_REPORT")
                    .build());
        }
        if (!journeys.isEmpty()) {
            steps.add(OverviewNextStepDto.builder()
                    .id("care-journey")
                    .title("Review your care journey")
                    .description("Track prescriptions, diagnostic orders, and recommended follow-up visits.")
                    .actionType("CARE_JOURNEY")
                    .build());
        }
        steps.add(OverviewNextStepDto.builder()
                .id("ask-ai")
                .title("Ask your AI Health Assistant")
                .description("Get grounded explanations of your uploaded lab reports and historical changes.")
                .actionType("AI_ASSISTANT")
                .build());
        return steps;
    }

    // ── Biomarker Catalog ────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<BiomarkerCatalogItemDto> getBiomarkerCatalog(String category) {
        List<BiomarkerDefinition> defs = (category != null && !category.isBlank())
                ? definitionRepo.findByCategoryAndIsActiveTrueOrderByNameAsc(category.trim().toUpperCase(Locale.ROOT))
                : definitionRepo.findByIsActiveTrueOrderByCategoryAscNameAsc();
        if (defs.isEmpty()) return List.of();
        List<String> codes = defs.stream().map(BiomarkerDefinition::getCode).toList();
        Map<String, List<BiomarkerReferenceRange>> rangesByCode = rangeRepo.findByBiomarkerCodeIn(codes).stream()
                .collect(Collectors.groupingBy(BiomarkerReferenceRange::getBiomarkerCode));

        return defs.stream().map(d -> mapCatalogItem(d, rangesByCode.getOrDefault(d.getCode(), List.of()))).toList();
    }

    // ── Lab Report Extraction & User Verification ────────────────────────────

    public ReportExtractionDto extractFromBytes(
            Long tenantId, Long callerUserId, boolean isAdmin,
            UUID patientId, Long medicalRecordId, String labName, LocalDate reportDate,
            String filename, byte[] bytes) {
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, patientId);
        List<BiomarkerDefinition> catalog = definitionRepo.findByIsActiveTrueOrderByCategoryAscNameAsc();
        ParsedReport parsed = parserEngine.parseBytes(bytes, filename, catalog);
        return persistExtraction(tenantId, callerUserId, patient, medicalRecordId, filename, parsed.detectedMimeType(),
                labName != null && !labName.isBlank() ? labName.trim() : parsed.detectedLabName(),
                reportDate != null ? reportDate : parsed.detectedReportDate(),
                parsed);
    }

    public ReportExtractionDto extractFromText(
            Long tenantId, Long callerUserId, boolean isAdmin, ExtractReportRequest request) {
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, request.getPatientId());
        List<BiomarkerDefinition> catalog = definitionRepo.findByIsActiveTrueOrderByCategoryAscNameAsc();
        ParsedReport parsed = parserEngine.parseText(request.getRawText(), catalog);
        return persistExtraction(
                tenantId, callerUserId, patient, request.getMedicalRecordId(),
                request.getSourceFilename(),
                request.getSourceMimeType() != null ? request.getSourceMimeType() : "text/plain",
                request.getLabName() != null && !request.getLabName().isBlank() ? request.getLabName().trim() : parsed.detectedLabName(),
                request.getReportDate() != null ? request.getReportDate() : parsed.detectedReportDate(),
                parsed);
    }

    private ReportExtractionDto persistExtraction(
            Long tenantId, Long callerUserId, HealthPatient patient, Long medicalRecordId,
            String filename, String mimeType, String labName, LocalDate reportDate, ParsedReport parsed) {
        String json;
        try {
            json = objectMapper.writeValueAsString(parsed.measurements());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize extracted measurements", e);
        }
        HealthReportExtraction entity = extractionRepo.save(HealthReportExtraction.builder()
                .tenantId(tenantId)
                .residentUserId(patient.getResidentUserId())
                .patientId(patient.getPatientUuid())
                .medicalRecordId(medicalRecordId)
                .sourceFilename(filename)
                .sourceMimeType(mimeType)
                .labName(labName)
                .reportDate(reportDate != null ? reportDate : LocalDate.now())
                .rawText(parsed.extractedText())
                .extractedJson(json)
                .status("PENDING_VERIFICATION")
                .build());
        return mapExtractionDto(entity, parsed.measurements(), parsed.warnings());
    }

    @Transactional(readOnly = true)
    public List<ReportExtractionDto> listExtractions(Long tenantId, Long callerUserId, boolean isAdmin, UUID patientId) {
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, patientId);
        return extractionRepo.findByTenantIdAndPatientIdOrderByCreatedAtDesc(tenantId, patient.getPatientUuid())
                .stream()
                .map(e -> mapExtractionDto(e, deserializeMeasurements(e.getExtractedJson()), List.of()))
                .toList();
    }

    public List<BiomarkerObservationDto> verifyAndSaveExtraction(
            Long tenantId, Long callerUserId, boolean isAdmin, UUID extractionUuid, VerifyExtractionRequest request) {
        HealthReportExtraction extraction = extractionRepo.findByExtractionUuid(extractionUuid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Report extraction not found"));
        if (!tenantId.equals(extraction.getTenantId())) {
            throw new AccessDeniedException("Extraction belongs to another community");
        }
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, extraction.getPatientId());

        LocalDate obsDate = request.getReportDate() != null
                ? request.getReportDate()
                : (extraction.getReportDate() != null ? extraction.getReportDate() : LocalDate.now());
        String labName = request.getLabName() != null && !request.getLabName().isBlank()
                ? request.getLabName().trim() : extraction.getLabName();

        Long recordId = request.getMedicalRecordId() != null ? request.getMedicalRecordId() : extraction.getMedicalRecordId();
        if (recordId == null && request.isCreateMedicalRecordIfAbsent()) {
            String title = request.getRecordTitle() != null && !request.getRecordTitle().isBlank()
                    ? request.getRecordTitle().trim()
                    : (labName != null ? labName + " Lab Report" : "Uploaded Laboratory Report");
            HealthMedicalRecord created = medicalRecordRepo.save(HealthMedicalRecord.builder()
                    .tenantId(tenantId)
                    .patientId(patient.getPatientUuid())
                    .recordType(RecordType.LAB_REPORT)
                    .title(title)
                    .recordDate(obsDate)
                    .clinicalNotes("Verified " + request.getMeasurements().size() + " biomarker measurement(s)" + (labName != null ? " from " + labName : ""))
                    .documentFileUrl(request.getDocumentFileUrl())
                    .build());
            recordId = created.getId();
            extraction.setMedicalRecordId(recordId);
        }

        List<BiomarkerDefinition> catalog = definitionRepo.findByIsActiveTrueOrderByCategoryAscNameAsc();
        List<HealthBiomarkerObservation> saved = new ArrayList<>();
        for (ExtractedMeasurementDto m : request.getMeasurements()) {
            if (m.getNumericValue() == null) continue;
            BiomarkerDefinition def = matchOrLookupCatalog(m.getBiomarkerCode(), m.getBiomarkerName(), catalog);
            String code = def != null ? def.getCode() : ReportParserEngine.toCode(
                    m.getBiomarkerCode() != null ? m.getBiomarkerCode() : m.getBiomarkerName());
            String name = def != null ? def.getName() : (m.getBiomarkerName() != null ? m.getBiomarkerName() : code);
            String category = def != null ? def.getCategory() : (m.getCategory() != null ? m.getCategory() : "OTHER");
            String unit = m.getUnit() != null && !m.getUnit().isBlank()
                    ? m.getUnit().trim() : (def != null ? def.getDefaultUnit() : "unit");

            ReferenceResolution ref = resolveReferenceInterval(code, m.getLabReferenceLow(), m.getLabReferenceHigh(), m.getLabReferenceText(), labName, patient);
            String statusFlag = ReportParserEngine.computeStatus(m.getNumericValue(), ref.low(), ref.high());

            saved.add(observationRepo.save(HealthBiomarkerObservation.builder()
                    .tenantId(tenantId)
                    .residentUserId(patient.getResidentUserId())
                    .patientId(patient.getPatientUuid())
                    .medicalRecordId(recordId)
                    .extractionId(extraction.getId())
                    .biomarkerCode(code)
                    .biomarkerName(name)
                    .category(category)
                    .numericValue(m.getNumericValue())
                    .unit(unit)
                    .labReferenceLow(ref.low())
                    .labReferenceHigh(ref.high())
                    .labReferenceText(ref.text())
                    .referenceSource(ref.source())
                    .statusFlag(statusFlag)
                    .labName(labName)
                    .observedDate(obsDate)
                    .verifiedByResident(true)
                    .build()));
        }

        try {
            extraction.setExtractedJson(objectMapper.writeValueAsString(request.getMeasurements()));
        } catch (Exception ignored) {
            // keep existing json
        }
        extraction.setLabName(labName);
        extraction.setReportDate(obsDate);
        extraction.setStatus("CONFIRMED");
        extraction.setVerifiedByUserId(callerUserId);
        extraction.setVerifiedAt(LocalDateTime.now());
        extractionRepo.save(extraction);

        return saved.stream().map(this::mapObservation).toList();
    }

    // ── Biomarker Observations, Trends & Comparison ──────────────────────────

    public BiomarkerObservationDto addObservation(
            Long tenantId, Long callerUserId, boolean isAdmin, CreateBiomarkerObservationRequest req) {
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, req.getPatientId());
        List<BiomarkerDefinition> catalog = definitionRepo.findByIsActiveTrueOrderByCategoryAscNameAsc();
        BiomarkerDefinition def = matchOrLookupCatalog(req.getBiomarkerCode(), req.getBiomarkerName(), catalog);

        String code = def != null ? def.getCode() : ReportParserEngine.toCode(req.getBiomarkerCode());
        String name = def != null ? def.getName()
                : (req.getBiomarkerName() != null && !req.getBiomarkerName().isBlank() ? req.getBiomarkerName().trim() : req.getBiomarkerCode().trim());
        String category = def != null ? def.getCategory()
                : (req.getCategory() != null && !req.getCategory().isBlank() ? req.getCategory().trim().toUpperCase(Locale.ROOT) : "OTHER");

        ReferenceResolution ref = resolveReferenceInterval(
                code, req.getLabReferenceLow(), req.getLabReferenceHigh(), req.getLabReferenceText(), req.getLabName(), patient);
        String statusFlag = ReportParserEngine.computeStatus(req.getNumericValue(), ref.low(), ref.high());

        HealthBiomarkerObservation saved = observationRepo.save(HealthBiomarkerObservation.builder()
                .tenantId(tenantId)
                .residentUserId(patient.getResidentUserId())
                .patientId(patient.getPatientUuid())
                .medicalRecordId(req.getMedicalRecordId())
                .biomarkerCode(code)
                .biomarkerName(name)
                .category(category)
                .numericValue(req.getNumericValue())
                .unit(req.getUnit().trim())
                .labReferenceLow(ref.low())
                .labReferenceHigh(ref.high())
                .labReferenceText(ref.text())
                .referenceSource(ref.source())
                .statusFlag(statusFlag)
                .labName(req.getLabName() != null ? req.getLabName().trim() : null)
                .observedDate(req.getObservedDate() != null ? req.getObservedDate() : LocalDate.now())
                .verifiedByResident(true)
                .notes(req.getNotes())
                .build());
        return mapObservation(saved);
    }

    @HealthDataAccess(recordType = "BIOMARKER_OBSERVATION", purpose = "RESIDENT_TREND_VIEW")
    @Transactional(readOnly = true)
    public List<BiomarkerObservationDto> getObservations(
            Long tenantId, Long callerUserId, boolean isAdmin, UUID patientId, String category) {
        HealthPatient patient = assertCanAccessPatient(tenantId, callerUserId, isAdmin, patientId, "BIOMARKERS");
        List<HealthBiomarkerObservation> list = (category != null && !category.isBlank())
                ? observationRepo.findByTenantIdAndPatientIdAndCategoryOrderByObservedDateDescCreatedAtDesc(
                        tenantId, patient.getPatientUuid(), category.trim().toUpperCase(Locale.ROOT))
                : observationRepo.findByTenantIdAndPatientIdOrderByObservedDateDescCreatedAtDesc(tenantId, patient.getPatientUuid());
        return list.stream().map(this::mapObservation).toList();
    }

    @Transactional(readOnly = true)
    public BiomarkerTrendDto getBiomarkerTrend(
            Long tenantId, Long callerUserId, boolean isAdmin, UUID patientId, String biomarkerCode) {
        HealthPatient patient = assertCanAccessPatient(tenantId, callerUserId, isAdmin, patientId, "BIOMARKERS");
        String code = biomarkerCode.trim().toUpperCase(Locale.ROOT);
        List<HealthBiomarkerObservation> raw = observationRepo
                .findByTenantIdAndPatientIdAndBiomarkerCodeIgnoreCaseOrderByObservedDateAscCreatedAtAsc(
                        tenantId, patient.getPatientUuid(), code);
        List<BiomarkerObservationDto> points = raw.stream().map(this::mapObservation).toList();

        BiomarkerCatalogItemDto defDto = definitionRepo.findByCodeIgnoreCase(code)
                .map(d -> mapCatalogItem(d, rangeRepo.findByBiomarkerCodeOrderByRangeTierAscSexAsc(d.getCode())))
                .orElse(BiomarkerCatalogItemDto.builder()
                        .code(code)
                        .name(points.isEmpty() ? code : points.get(0).getBiomarkerName())
                        .category(points.isEmpty() ? "OTHER" : points.get(0).getCategory())
                        .defaultUnit(points.isEmpty() ? "" : points.get(0).getUnit())
                        .referenceRanges(List.of())
                        .build());

        BiomarkerObservationDto latest = points.isEmpty() ? null : points.get(points.size() - 1);
        BiomarkerObservationDto previous = points.size() >= 2 ? points.get(points.size() - 2) : null;

        BigDecimal delta = null;
        BigDecimal pct = null;
        String direction = "INSUFFICIENT_DATA";
        String explanation = points.isEmpty()
                ? "No verified readings recorded yet for this biomarker."
                : "Only one reading recorded; upload or add another report to view historical change.";

        if (latest != null && previous != null) {
            delta = latest.getNumericValue().subtract(previous.getNumericValue());
            if (previous.getNumericValue().compareTo(BigDecimal.ZERO) != 0) {
                pct = delta.multiply(BigDecimal.valueOf(100))
                        .divide(previous.getNumericValue(), 2, RoundingMode.HALF_UP);
            }
            direction = classifyDirection(latest, previous, delta);
            explanation = buildTrendSentence(latest, previous, delta, direction);
        }

        return BiomarkerTrendDto.builder()
                .patientId(patient.getPatientUuid())
                .definition(defDto)
                .points(points)
                .latest(latest)
                .previous(previous)
                .deltaFromPrevious(delta)
                .percentChange(pct)
                .trendDirection(direction)
                .trendExplanation(explanation)
                .build();
    }

    @Transactional(readOnly = true)
    public CompareReportsResponse compareReports(
            Long tenantId, Long callerUserId, boolean isAdmin, UUID patientId, LocalDate baselineDate, LocalDate comparisonDate) {
        HealthPatient patient = assertCanAccessPatient(tenantId, callerUserId, isAdmin, patientId, "BIOMARKERS");
        List<HealthBiomarkerObservation> baseObs = observationRepo
                .findByTenantIdAndPatientIdAndObservedDateOrderByBiomarkerNameAsc(tenantId, patient.getPatientUuid(), baselineDate);
        List<HealthBiomarkerObservation> compObs = observationRepo
                .findByTenantIdAndPatientIdAndObservedDateOrderByBiomarkerNameAsc(tenantId, patient.getPatientUuid(), comparisonDate);

        Map<String, HealthBiomarkerObservation> baseMap = new LinkedHashMap<>();
        for (HealthBiomarkerObservation o : baseObs) baseMap.putIfAbsent(o.getBiomarkerCode(), o);
        Map<String, HealthBiomarkerObservation> compMap = new LinkedHashMap<>();
        for (HealthBiomarkerObservation o : compObs) compMap.putIfAbsent(o.getBiomarkerCode(), o);

        Set<String> allCodes = new LinkedHashSet<>();
        allCodes.addAll(baseMap.keySet());
        allCodes.addAll(compMap.keySet());

        List<ReportComparisonRowDto> rows = new ArrayList<>();
        List<String> missingBase = new ArrayList<>();
        List<String> missingComp = new ArrayList<>();

        for (String code : allCodes) {
            HealthBiomarkerObservation b = baseMap.get(code);
            HealthBiomarkerObservation c = compMap.get(code);
            if (b == null) missingBase.add(c.getBiomarkerName());
            if (c == null) missingComp.add(b.getBiomarkerName());

            BigDecimal delta = (b != null && c != null) ? c.getNumericValue().subtract(b.getNumericValue()) : null;
            BigDecimal pct = (delta != null && b.getNumericValue().compareTo(BigDecimal.ZERO) != 0)
                    ? delta.multiply(BigDecimal.valueOf(100)).divide(b.getNumericValue(), 2, RoundingMode.HALF_UP) : null;
            String dir = (b != null && c != null)
                    ? classifyDirection(mapObservation(c), mapObservation(b), delta)
                    : "INCOMPLETE";

            HealthBiomarkerObservation ref = c != null ? c : b;
            rows.add(ReportComparisonRowDto.builder()
                    .biomarkerCode(code)
                    .biomarkerName(ref.getBiomarkerName())
                    .category(ref.getCategory())
                    .unit(ref.getUnit())
                    .baselineValue(b != null ? b.getNumericValue() : null)
                    .baselineStatus(b != null ? b.getStatusFlag() : null)
                    .comparisonValue(c != null ? c.getNumericValue() : null)
                    .comparisonStatus(c != null ? c.getStatusFlag() : null)
                    .delta(delta)
                    .percentChange(pct)
                    .direction(dir)
                    .build());
        }

        return CompareReportsResponse.builder()
                .patientId(patient.getPatientUuid())
                .baselineDate(baselineDate)
                .comparisonDate(comparisonDate)
                .rows(rows)
                .missingInBaseline(missingBase)
                .missingInComparison(missingComp)
                .build();
    }

    // ── Medications & Supplements ────────────────────────────────────────────

    @HealthDataAccess(recordType = "MEDICATION_SUPPLEMENT", purpose = "RESIDENT_MEDICATION_VIEW")
    @Transactional(readOnly = true)
    public List<MedicationSupplementDto> listMedications(
            Long tenantId, Long callerUserId, boolean isAdmin, UUID patientId) {
        HealthPatient patient = assertCanAccessPatient(tenantId, callerUserId, isAdmin, patientId, "MEDICATIONS");
        return medicationRepo.findByTenantIdAndPatientIdOrderByIsActiveDescStartDateDesc(tenantId, patient.getPatientUuid())
                .stream().map(this::mapMedication).toList();
    }

    public MedicationSupplementDto addMedication(
            Long tenantId, Long callerUserId, boolean isAdmin, CreateMedicationSupplementRequest req) {
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, req.getPatientId());
        String type = (req.getItemType() != null && req.getItemType().equalsIgnoreCase("SUPPLEMENT"))
                ? "SUPPLEMENT" : "MEDICATION";
        HealthMedicationSupplement saved = medicationRepo.save(HealthMedicationSupplement.builder()
                .tenantId(tenantId)
                .residentUserId(patient.getResidentUserId())
                .patientId(patient.getPatientUuid())
                .itemType(type)
                .name(req.getName().trim())
                .dosage(req.getDosage() != null ? req.getDosage().trim() : null)
                .frequency(req.getFrequency() != null ? req.getFrequency().trim() : null)
                .scheduleTime(req.getScheduleTime() != null ? req.getScheduleTime().trim() : null)
                .startDate(req.getStartDate() != null ? req.getStartDate() : LocalDate.now())
                .endDate(req.getEndDate())
                .prescribedBy(req.getPrescribedBy() != null ? req.getPrescribedBy().trim() : null)
                .linkedRecordId(req.getLinkedRecordId())
                .reminderEnabled(req.getReminderEnabled() == null || req.getReminderEnabled())
                .isActive(true)
                .notes(req.getNotes())
                .build());
        return mapMedication(saved);
    }

    public MedicationSupplementDto setMedicationActive(
            Long tenantId, Long callerUserId, boolean isAdmin, UUID itemUuid, boolean active) {
        HealthMedicationSupplement item = medicationRepo.findByItemUuid(itemUuid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Medication or supplement not found"));
        assertPatientOwner(tenantId, callerUserId, isAdmin, item.getPatientId());
        item.setIsActive(active);
        return mapMedication(medicationRepo.save(item));
    }

    // ── Granular Consent & Sharing + Audit ───────────────────────────────────

    @Transactional(readOnly = true)
    public List<ConsentGrantDto> listConsents(Long tenantId, Long callerUserId, boolean isAdmin, UUID patientId) {
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, patientId);
        return consentRepo.findByTenantIdAndPatientIdAndRevokedFalseOrderByCreatedAtDesc(tenantId, patient.getPatientUuid())
                .stream().map(this::mapConsent).toList();
    }

    @Transactional(readOnly = true)
    public List<ConsentGrantDto> listAllMyConsents(Long tenantId, Long callerUserId) {
        return consentRepo.findByTenantIdAndOwnerUserIdOrderByCreatedAtDesc(tenantId, callerUserId)
                .stream().map(this::mapConsent).toList();
    }

    public ConsentGrantDto grantConsent(
            Long tenantId, Long callerUserId, boolean isAdmin, CreateConsentGrantRequest req) {
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, req.getPatientId());
        List<String> scopes = req.getAllowedScopes().stream()
                .filter(Objects::nonNull)
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
        if (scopes.isEmpty()) {
            throw new IllegalArgumentException("Select at least one data scope to share.");
        }
        LocalDateTime now = LocalDateTime.now();
        int days = (req.getDurationDays() != null && req.getDurationDays() > 0) ? Math.min(req.getDurationDays(), 365) : 30;
        HealthRecordConsentGrant saved = consentRepo.save(HealthRecordConsentGrant.builder()
                .tenantId(tenantId)
                .patientId(patient.getPatientUuid())
                .ownerUserId(patient.getResidentUserId())
                .granteeUserId(req.getGranteeUserId())
                .granteeName(req.getGranteeName().trim())
                .granteeRole(req.getGranteeRole().trim().toUpperCase(Locale.ROOT))
                .allowedScopes(String.join(",", scopes))
                .purpose(req.getPurpose().trim())
                .validFrom(now)
                .validUntil(now.plusDays(days))
                .revoked(false)
                .build());
        return mapConsent(saved);
    }

    public ConsentGrantDto revokeConsent(Long tenantId, Long callerUserId, boolean isAdmin, UUID grantUuid) {
        HealthRecordConsentGrant grant = consentRepo.findByGrantUuid(grantUuid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Consent grant not found"));
        if (!tenantId.equals(grant.getTenantId())) {
            throw new AccessDeniedException("Consent grant belongs to another community");
        }
        if (!isAdmin && !Objects.equals(callerUserId, grant.getOwnerUserId())) {
            throw new AccessDeniedException("Only the record owner can revoke sharing consent");
        }
        grant.setRevoked(true);
        grant.setRevokedAt(LocalDateTime.now());
        return mapConsent(consentRepo.save(grant));
    }

    /** Provider/caregiver view: strictly enforces active grant + scope filtering + writes to health_data_access_log. */
    @Transactional(readOnly = true)
    public List<SharedPatientRecordsDto> listSharedForGrantee(Long tenantId, Long granteeUserId) {
        List<HealthRecordConsentGrant> grants = consentRepo
                .findByTenantIdAndGranteeUserIdAndRevokedFalseOrderByCreatedAtDesc(tenantId, granteeUserId)
                .stream().filter(HealthIntelligenceService::isGrantCurrentlyValid).toList();

        List<SharedPatientRecordsDto> out = new ArrayList<>();
        for (HealthRecordConsentGrant grant : grants) {
            Optional<HealthPatient> patientOpt = patientRepo.findByPatientUuid(grant.getPatientId());
            if (patientOpt.isEmpty()) continue;
            HealthPatient patient = patientOpt.get();
            Set<String> scopes = parseScopes(grant.getAllowedScopes());

            List<BiomarkerObservationDto> biomarkers = scopes.contains("BIOMARKERS")
                    ? observationRepo.findByTenantIdAndPatientIdOrderByObservedDateDescCreatedAtDesc(tenantId, grant.getPatientId())
                            .stream().map(this::mapObservation).toList()
                    : List.of();
            List<MedicationSupplementDto> meds = scopes.contains("MEDICATIONS")
                    ? medicationRepo.findByTenantIdAndPatientIdOrderByIsActiveDescStartDateDesc(tenantId, grant.getPatientId())
                            .stream().map(this::mapMedication).toList()
                    : List.of();
            List<MedicalRecordDto> recs = medicalRecordRepo.findByTenantIdAndPatientIdOrderByRecordDateDesc(tenantId, grant.getPatientId())
                    .stream()
                    .filter(r -> isRecordTypeAllowedByScopes(r.getRecordType(), scopes))
                    .map(HealthIntelligenceService::mapMedicalRecord)
                    .toList();

            if (accessLogger != null && !biomarkers.isEmpty()) {
                accessLogger.log(granteeUserId, biomarkers, "SHARED_HEALTH_RECORDS",
                        "CONSENT_GRANT:" + grant.getGrantUuid(), null);
            }

            out.add(SharedPatientRecordsDto.builder()
                    .grantUuid(grant.getGrantUuid())
                    .patientId(patient.getPatientUuid())
                    .patientName(patient.getFullName())
                    .grantedScopes(new ArrayList<>(scopes))
                    .purpose(grant.getPurpose())
                    .validUntil(grant.getValidUntil())
                    .biomarkers(biomarkers)
                    .medications(meds)
                    .medicalRecords(recs)
                    .build());
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<AccessLogEntryDto> getAccessLogs(Long callerUserId) {
        if (accessLogRepo == null) return List.of();
        return accessLogRepo.findTop100BySubjectUserIdOrderByAccessedAtDesc(callerUserId).stream()
                .map(e -> AccessLogEntryDto.builder()
                        .id(e.getId())
                        .accessorId(e.getAccessorId())
                        .accessorType(e.getAccessorType())
                        .recordType(e.getRecordType())
                        .recordId(e.getRecordId())
                        .accessPurpose(e.getAccessPurpose())
                        .accessedAt(e.getAccessedAt() != null ? e.getAccessedAt().toString() : null)
                        .build())
                .toList();
    }

    // ── Data Portability Export ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public HealthExportBundleDto exportHealthSummary(Long tenantId, Long callerUserId, boolean isAdmin, UUID patientId) {
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, patientId);
        List<MedicalRecordDto> recs = medicalRecordRepo.findByTenantIdAndPatientIdOrderByRecordDateDesc(tenantId, patient.getPatientUuid())
                .stream().map(HealthIntelligenceService::mapMedicalRecord).toList();
        List<BiomarkerObservationDto> obs = observationRepo.findByTenantIdAndPatientIdOrderByObservedDateDescCreatedAtDesc(tenantId, patient.getPatientUuid())
                .stream().map(this::mapObservation).toList();
        List<MedicationSupplementDto> meds = medicationRepo.findByTenantIdAndPatientIdOrderByIsActiveDescStartDateDesc(tenantId, patient.getPatientUuid())
                .stream().map(this::mapMedication).toList();
        List<ConsentGrantDto> grants = consentRepo.findByTenantIdAndPatientIdAndRevokedFalseOrderByCreatedAtDesc(tenantId, patient.getPatientUuid())
                .stream().map(this::mapConsent).toList();
        return HealthExportBundleDto.builder()
                .exportedAt(LocalDateTime.now().toString())
                .patientId(patient.getPatientUuid())
                .patientName(patient.getFullName())
                .medicalRecords(recs)
                .biomarkerObservations(obs)
                .medicationsAndSupplements(meds)
                .consentGrants(grants)
                .accessLogs(getAccessLogs(patient.getResidentUserId()))
                .build();
    }

    // ── AI Health Assistant (Permission-scoped & Source-cited) ───────────────

    public AiSessionDto createAiSession(Long tenantId, Long callerUserId, boolean isAdmin, CreateAiSessionRequest req) {
        if (Boolean.FALSE.equals(req.getAiConsentAcked())) {
            throw new IllegalArgumentException("Explicit AI health-context permission is required before starting an AI Health Assistant session.");
        }
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, req.getPatientId());
        String title = (req.getTitle() != null && !req.getTitle().isBlank())
                ? req.getTitle().trim() : "Health Assistant · " + patient.getFullName();
        HealthAiSession saved = aiSessionRepo.save(HealthAiSession.builder()
                .tenantId(tenantId)
                .residentUserId(callerUserId)
                .patientId(patient.getPatientUuid())
                .title(title)
                .aiConsentAcked(true)
                .build());
        return mapAiSession(saved);
    }

    @Transactional(readOnly = true)
    public List<AiSessionDto> listAiSessions(Long tenantId, Long callerUserId) {
        return aiSessionRepo.findByTenantIdAndResidentUserIdOrderByUpdatedAtDesc(tenantId, callerUserId)
                .stream().map(this::mapAiSession).toList();
    }

    @Transactional(readOnly = true)
    public List<AiMessageDto> getAiMessages(Long tenantId, Long callerUserId, boolean isAdmin, UUID sessionUuid) {
        HealthAiSession session = requireAiSessionOwner(tenantId, callerUserId, isAdmin, sessionUuid);
        return aiMessageRepo.findBySessionIdOrderByCreatedAtAsc(session.getId())
                .stream().map(this::mapAiMessage).toList();
    }

    public AiMessageDto askAiAssistant(
            Long tenantId, Long callerUserId, boolean isAdmin, UUID sessionUuid, AskAiRequest req) {
        HealthAiSession session = requireAiSessionOwner(tenantId, callerUserId, isAdmin, sessionUuid);
        if (!Boolean.TRUE.equals(session.getAiConsentAcked())) {
            throw new AccessDeniedException("AI processing permission has not been granted for this session.");
        }
        HealthPatient patient = assertPatientOwner(tenantId, callerUserId, isAdmin, session.getPatientId());

        aiMessageRepo.save(HealthAiMessage.builder()
                .sessionId(session.getId())
                .role("USER")
                .content(req.getMessage().trim())
                .build());

        // Retrieve ONLY authorized records for this patient
        List<HealthBiomarkerObservation> obs = observationRepo
                .findByTenantIdAndPatientIdOrderByObservedDateDescCreatedAtDesc(tenantId, patient.getPatientUuid());
        List<HealthMedicalRecord> recs = medicalRecordRepo
                .findByTenantIdAndPatientIdOrderByRecordDateDesc(tenantId, patient.getPatientUuid());
        List<HealthMedicationSupplement> meds = medicationRepo
                .findByTenantIdAndPatientIdOrderByIsActiveDescStartDateDesc(tenantId, patient.getPatientUuid());
        List<HealthAppointment> appts = appointmentRepo
                .findByTenantIdAndBookedByUserIdOrderBySlotDateDescSlotStartTimeDesc(tenantId, patient.getResidentUserId());

        AiSynthesisResult synthesis = tryRemoteAiConcierge(req.getMessage(), patient, obs, recs, meds)
                .orElseGet(() -> synthesizeGroundedReply(req.getMessage(), patient, obs, recs, meds, appts));
        String sourcesJson;
        try {
            sourcesJson = objectMapper.writeValueAsString(synthesis.sources());
        } catch (Exception e) {
            sourcesJson = "[]";
        }

        HealthAiMessage assistantMsg = aiMessageRepo.save(HealthAiMessage.builder()
                .sessionId(session.getId())
                .role("ASSISTANT")
                .content(synthesis.reply())
                .sourcesJson(sourcesJson)
                .missingDataNotes(synthesis.missingDataNotes())
                .safetyNotice(AI_SAFETY_NOTICE)
                .build());
        session.setUpdatedAt(LocalDateTime.now());
        aiSessionRepo.save(session);

        return mapAiMessage(assistantMsg);
    }

    private record AiSynthesisResult(String reply, List<AiSourceCitationDto> sources, String missingDataNotes) {}

    public void configureAiConciergeEndpoint(String url, String secret) {
        this.aiConciergeUrl = url != null ? url : "";
        this.aiConciergeSecret = secret != null ? secret : "";
    }

    private Optional<AiSynthesisResult> tryRemoteAiConcierge(
            String question,
            HealthPatient patient,
            List<HealthBiomarkerObservation> obs,
            List<HealthMedicalRecord> recs,
            List<HealthMedicationSupplement> meds) {
        if (aiConciergeUrl == null || aiConciergeUrl.isBlank()) {
            return Optional.empty();
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("resident_id", patient.getResidentUserId());
            payload.put("patient_id", patient.getPatientUuid().toString());
            payload.put("patient_name", patient.getFullName());
            payload.put("ai_consent_acked", true);
            payload.put("question", question);
            payload.put("biomarkers", obs.stream().map(o -> Map.of(
                    "biomarker_code", o.getBiomarkerCode(),
                    "biomarker_name", o.getBiomarkerName(),
                    "numeric_value", o.getNumericValue(),
                    "unit", o.getUnit(),
                    "observed_date", o.getObservedDate().toString(),
                    "lab_name", o.getLabName() != null ? o.getLabName() : "",
                    "reference_text", o.getLabReferenceText() != null ? o.getLabReferenceText() : "",
                    "status_flag", o.getStatusFlag() != null ? o.getStatusFlag() : "UNSPECIFIED"
            )).toList());
            payload.put("records", recs.stream().map(r -> Map.of(
                    "record_type", r.getRecordType().name(),
                    "title", r.getTitle(),
                    "record_date", r.getRecordDate().toString(),
                    "notes", r.getClinicalNotes() != null ? r.getClinicalNotes() : ""
            )).toList());
            payload.put("medications", meds.stream().map(m -> Map.of(
                    "item_type", m.getItemType(),
                    "name", m.getName(),
                    "dosage", m.getDosage() != null ? m.getDosage() : "",
                    "frequency", m.getFrequency() != null ? m.getFrequency() : "",
                    "start_date", m.getStartDate().toString()
            )).toList());

            String baseUrl = aiConciergeUrl.replaceAll("/+$", "");
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/v1/ai/health/assist"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)));
            if (aiConciergeSecret != null && !aiConciergeSecret.isBlank()) {
                reqBuilder.header("X-Service-Secret", aiConciergeSecret);
            }

            HttpResponse<String> response = aiHttpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                Map<String, Object> body = objectMapper.readValue(response.body(), new TypeReference<>() {});
                String reply = Objects.toString(body.get("reply"), "");
                if (!reply.isBlank()) {
                    List<AiSourceCitationDto> citations = objectMapper.convertValue(
                            body.getOrDefault("sources", List.of()),
                            new TypeReference<List<AiSourceCitationDto>>() {});
                    String missing = body.get("missing_data_notes") != null ? String.valueOf(body.get("missing_data_notes")) : null;
                    return Optional.of(new AiSynthesisResult(reply, citations, missing));
                }
            }
        } catch (Exception ignored) {
            // Fall back to deterministic grounded synthesis when AI concierge is unavailable
        }
        return Optional.empty();
    }

    private AiSynthesisResult synthesizeGroundedReply(
            String question,
            HealthPatient patient,
            List<HealthBiomarkerObservation> obs,
            List<HealthMedicalRecord> recs,
            List<HealthMedicationSupplement> meds,
            List<HealthAppointment> appts) {

        String q = question.toLowerCase(Locale.ROOT);
        List<AiSourceCitationDto> sources = new ArrayList<>();
        List<String> missingNotes = new ArrayList<>();
        StringBuilder reply = new StringBuilder();

        // Check if question targets a specific biomarker
        List<BiomarkerDefinition> catalog = definitionRepo.findByIsActiveTrueOrderByCategoryAscNameAsc();
        BiomarkerDefinition matchedBiomarker = ReportParserEngine.matchCatalog(question, catalog);

        if (matchedBiomarker != null) {
            List<HealthBiomarkerObservation> matching = obs.stream()
                    .filter(o -> o.getBiomarkerCode().equalsIgnoreCase(matchedBiomarker.getCode()))
                    .toList();
            if (matching.isEmpty()) {
                reply.append("I checked ").append(patient.getFullName()).append("'s authorized Mana Health records, ")
                        .append("and there are no verified ").append(matchedBiomarker.getName()).append(" measurements stored yet.\n\n");
                missingNotes.add("No uploaded or verified " + matchedBiomarker.getName() + " measurements found for this profile.");
            } else {
                HealthBiomarkerObservation latest = matching.get(0);
                reply.append("Here is the recorded ").append(matchedBiomarker.getName())
                        .append(" information for ").append(patient.getFullName()).append(":\n")
                        .append("- Latest measurement: ").append(latest.getNumericValue().stripTrailingZeros().toPlainString())
                        .append(" ").append(latest.getUnit()).append(" on ").append(latest.getObservedDate());
                if (latest.getLabName() != null) reply.append(" (").append(latest.getLabName()).append(")");
                reply.append("\n");
                if (latest.getLabReferenceText() != null) {
                    reply.append("- Reference interval: ").append(latest.getLabReferenceText())
                            .append(latest.getReferenceSource() != null ? " [" + latest.getReferenceSource() + "]" : "").append("\n");
                } else {
                    missingNotes.add("No laboratory reference interval was attached to the latest " + matchedBiomarker.getName() + " entry.");
                }
                if (matching.size() >= 2) {
                    HealthBiomarkerObservation prev = matching.get(1);
                    BigDecimal delta = latest.getNumericValue().subtract(prev.getNumericValue());
                    String dir = delta.signum() > 0 ? "Increased by " : (delta.signum() < 0 ? "Decreased by " : "Unchanged from ");
                    reply.append("- Previous measurement: ").append(prev.getNumericValue().stripTrailingZeros().toPlainString())
                            .append(" ").append(prev.getUnit()).append(" on ").append(prev.getObservedDate()).append("\n")
                            .append("- Change: ").append(dir)
                            .append(delta.signum() == 0 ? "previous value" : delta.abs().stripTrailingZeros().toPlainString() + " " + latest.getUnit())
                            .append("\n");
                    sources.add(AiSourceCitationDto.builder()
                            .sourceType("BIOMARKER_OBSERVATION").title(matchedBiomarker.getName() + " (Previous)")
                            .date(prev.getObservedDate().toString()).detail(prev.getLabName()).build());
                } else {
                    missingNotes.add("Only one " + matchedBiomarker.getName() + " measurement exists, so a historical change cannot be computed.");
                }
                if (matchedBiomarker.getEducationalSummary() != null) {
                    reply.append("\nWhat this measurement covers:\n").append(matchedBiomarker.getEducationalSummary());
                }
                sources.add(AiSourceCitationDto.builder()
                        .sourceType("BIOMARKER_OBSERVATION").title(matchedBiomarker.getName() + " (Latest)")
                        .date(latest.getObservedDate().toString()).detail(latest.getLabName()).build());
            }
        } else if (q.contains("medication") || q.contains("medicine") || q.contains("supplement") || q.contains("prescription")) {
            List<HealthMedicationSupplement> active = meds.stream().filter(m -> Boolean.TRUE.equals(m.getIsActive())).toList();
            if (active.isEmpty()) {
                reply.append("No active medications or supplements are recorded for ").append(patient.getFullName()).append(".");
                missingNotes.add("No active medication or supplement records found.");
            } else {
                reply.append("Active medications and supplements recorded for ").append(patient.getFullName()).append(":\n");
                for (HealthMedicationSupplement m : active) {
                    reply.append("- [").append(m.getItemType()).append("] ").append(m.getName());
                    if (m.getDosage() != null) reply.append(" · ").append(m.getDosage());
                    if (m.getFrequency() != null) reply.append(" · ").append(m.getFrequency());
                    reply.append(" (started ").append(m.getStartDate()).append(")\n");
                    sources.add(AiSourceCitationDto.builder()
                            .sourceType(m.getItemType()).title(m.getName())
                            .date(m.getStartDate().toString()).detail(m.getPrescribedBy()).build());
                }
            }
        } else if (q.contains("doctor") || q.contains("appointment") || q.contains("visit") || q.contains("prepare") || q.contains("question")) {
            reply.append("Doctor visit preparation summary for ").append(patient.getFullName()).append(":\n");
            if (!obs.isEmpty()) {
                reply.append("Recent verified biomarkers you can share:\n");
                obs.stream().limit(5).forEach(o -> {
                    reply.append("- ").append(o.getBiomarkerName()).append(": ")
                            .append(o.getNumericValue().stripTrailingZeros().toPlainString()).append(" ").append(o.getUnit())
                            .append(" (").append(o.getStatusFlag()).append(", ").append(o.getObservedDate()).append(")\n");
                    sources.add(AiSourceCitationDto.builder()
                            .sourceType("BIOMARKER_OBSERVATION").title(o.getBiomarkerName())
                            .date(o.getObservedDate().toString()).detail(o.getLabName()).build());
                });
            } else {
                missingNotes.add("No biomarker observations uploaded yet to include in doctor visit notes.");
            }
            if (!meds.isEmpty()) {
                reply.append("Current medications/supplements: ")
                        .append(meds.stream().filter(m -> Boolean.TRUE.equals(m.getIsActive()))
                                .map(HealthMedicationSupplement::getName).collect(Collectors.joining(", ")))
                        .append("\n");
            }
            reply.append("\nSuggested questions to discuss with your clinician:\n")
                    .append("1. How should my latest readings be interpreted against my personal clinical history?\n")
                    .append("2. Should any current medications or supplements be adjusted or re-tested, and when?");
        } else {
            // General overview grounded in records
            reply.append("Health summary for ").append(patient.getFullName()).append(":\n")
                    .append("- Stored health records: ").append(recs.size()).append("\n")
                    .append("- Verified biomarker measurements: ").append(obs.size()).append("\n")
                    .append("- Active medications & supplements: ")
                    .append(meds.stream().filter(m -> Boolean.TRUE.equals(m.getIsActive())).count()).append("\n");
            if (!recs.isEmpty()) {
                HealthMedicalRecord latestRec = recs.get(0);
                reply.append("- Latest uploaded record: ").append(latestRec.getTitle())
                        .append(" (").append(latestRec.getRecordDate()).append(")\n");
                sources.add(AiSourceCitationDto.builder()
                        .sourceType(latestRec.getRecordType().name()).title(latestRec.getTitle())
                        .date(latestRec.getRecordDate().toString()).build());
            } else {
                missingNotes.add("No uploaded medical records found yet.");
            }
            if (!obs.isEmpty()) {
                reply.append("\nLatest biomarker highlights:\n");
                obs.stream().limit(4).forEach(o -> {
                    reply.append("- ").append(o.getBiomarkerName()).append(": ")
                            .append(o.getNumericValue().stripTrailingZeros().toPlainString()).append(" ").append(o.getUnit())
                            .append(" [").append(o.getStatusFlag()).append("] on ").append(o.getObservedDate()).append("\n");
                    sources.add(AiSourceCitationDto.builder()
                            .sourceType("BIOMARKER_OBSERVATION").title(o.getBiomarkerName())
                            .date(o.getObservedDate().toString()).detail(o.getLabName()).build());
                });
            } else {
                missingNotes.add("No verified biomarker measurements found yet.");
            }
            if (!appts.isEmpty()) {
                HealthAppointment latestAppt = appts.get(0);
                sources.add(AiSourceCitationDto.builder()
                        .sourceType("APPOINTMENT").title("Appointment #" + latestAppt.getAppointmentUuid())
                        .date(latestAppt.getSlotDate() != null ? latestAppt.getSlotDate().toString() : null).build());
            }
        }

        reply.append("\nPlease review these results with your healthcare provider.");
        String missingStr = missingNotes.isEmpty() ? null : String.join(" ", missingNotes);
        return new AiSynthesisResult(reply.toString(), sources, missingStr);
    }

    // ── Helpers & Authorization ──────────────────────────────────────────────

    private HealthPatient resolveTargetPatient(Long tenantId, Long callerUserId, boolean isAdmin, UUID requestedPatientId) {
        if (requestedPatientId != null) {
            return assertPatientOwner(tenantId, callerUserId, isAdmin, requestedPatientId);
        }
        List<HealthPatient> family = patientRepo.findByTenantIdAndResidentUserIdAndIsActiveTrue(tenantId, callerUserId);
        if (!family.isEmpty()) {
            return family.stream()
                    .filter(p -> p.getRelationship() == com.manacommunity.api.health.enums.HealthEnums.FamilyRelationship.SELF)
                    .findFirst().orElse(family.get(0));
        }
        // Auto-create a SELF profile only when caller has none so the resident can immediately track their own health
        return patientRepo.save(HealthPatient.builder()
                .tenantId(tenantId)
                .residentUserId(callerUserId)
                .fullName("My Health Profile")
                .relationship(com.manacommunity.api.health.enums.HealthEnums.FamilyRelationship.SELF)
                .build());
    }

    private HealthPatient assertPatientOwner(Long tenantId, Long callerUserId, boolean isAdmin, UUID patientUuid) {
        HealthPatient patient = patientRepo.findByPatientUuid(patientUuid)
                .orElseThrow(() -> new AccessDeniedException("Patient profile not found or not accessible"));
        if (tenantId != null && !tenantId.equals(patient.getTenantId())) {
            throw new AccessDeniedException("Patient belongs to another community");
        }
        if (!isAdmin && (callerUserId == null || !callerUserId.equals(patient.getResidentUserId()))) {
            throw new AccessDeniedException("Cannot access another resident's health profile");
        }
        return patient;
    }

    private HealthPatient assertCanAccessPatient(
            Long tenantId, Long callerUserId, boolean isAdmin, UUID patientUuid, String scope) {
        HealthPatient patient = patientRepo.findByPatientUuid(patientUuid)
                .orElseThrow(() -> new AccessDeniedException("Patient profile not found or not accessible"));
        if (tenantId != null && !tenantId.equals(patient.getTenantId())) {
            throw new AccessDeniedException("Patient belongs to another community");
        }
        if (isAdmin || (callerUserId != null && callerUserId.equals(patient.getResidentUserId()))) {
            return patient;
        }
        boolean hasGrant = callerUserId != null && consentRepo
                .findByTenantIdAndPatientIdAndRevokedFalseOrderByCreatedAtDesc(tenantId, patientUuid).stream()
                .filter(g -> Objects.equals(callerUserId, g.getGranteeUserId()))
                .filter(HealthIntelligenceService::isGrantCurrentlyValid)
                .anyMatch(g -> parseScopes(g.getAllowedScopes()).contains(scope));
        if (!hasGrant) {
            throw new AccessDeniedException("Explicit resident consent is required to access " + scope + " records");
        }
        return patient;
    }

    private HealthAiSession requireAiSessionOwner(Long tenantId, Long callerUserId, boolean isAdmin, UUID sessionUuid) {
        HealthAiSession session = aiSessionRepo.findBySessionUuid(sessionUuid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "AI session not found"));
        if (!tenantId.equals(session.getTenantId())) {
            throw new AccessDeniedException("AI session belongs to another community");
        }
        if (!isAdmin && !Objects.equals(callerUserId, session.getResidentUserId())) {
            throw new AccessDeniedException("Cannot access another resident's AI health session");
        }
        return session;
    }

    private static boolean isGrantCurrentlyValid(HealthRecordConsentGrant g) {
        if (Boolean.TRUE.equals(g.getRevoked())) return false;
        LocalDateTime now = LocalDateTime.now();
        if (g.getValidFrom() != null && now.isBefore(g.getValidFrom())) return false;
        return g.getValidUntil() == null || !now.isAfter(g.getValidUntil());
    }

    private static Set<String> parseScopes(String scopes) {
        if (scopes == null || scopes.isBlank()) return Set.of();
        return Arrays.stream(scopes.split(","))
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    private static boolean isRecordTypeAllowedByScopes(RecordType type, Set<String> scopes) {
        return switch (type) {
            case LAB_REPORT -> scopes.contains("LAB_REPORTS");
            case PRESCRIPTION -> scopes.contains("PRESCRIPTIONS");
            case DISCHARGE_SUMMARY -> scopes.contains("DISCHARGE_SUMMARY") || scopes.contains("LAB_REPORTS");
            case ALLERGY, CONDITION, VACCINATION -> scopes.contains("LAB_REPORTS") || scopes.contains("PRESCRIPTIONS") || scopes.contains("WELLNESS");
        };
    }

    private record ReferenceResolution(BigDecimal low, BigDecimal high, String text, String source) {}

    private ReferenceResolution resolveReferenceInterval(
            String biomarkerCode, BigDecimal labLow, BigDecimal labHigh, String labText, String labName, HealthPatient patient) {
        if (labLow != null || labHigh != null) {
            String txt = labText != null && !labText.isBlank() ? labText.trim()
                    : ((labLow != null ? labLow.stripTrailingZeros().toPlainString() : "")
                       + " - " + (labHigh != null ? labHigh.stripTrailingZeros().toPlainString() : ""));
            String src = labName != null && !labName.isBlank() ? "Lab report (" + labName + ")" : "Uploaded laboratory report";
            return new ReferenceResolution(labLow, labHigh, txt, src);
        }
        List<BiomarkerReferenceRange> catalogRanges = rangeRepo.findByBiomarkerCodeOrderByRangeTierAscSexAsc(biomarkerCode);
        if (!catalogRanges.isEmpty()) {
            String sex = patient.getGender() != null ? patient.getGender().trim().toUpperCase(Locale.ROOT) : "ALL";
            BiomarkerReferenceRange best = catalogRanges.stream()
                    .filter(r -> r.getSex().equalsIgnoreCase(sex))
                    .findFirst()
                    .orElseGet(() -> catalogRanges.stream()
                            .filter(r -> "ALL".equalsIgnoreCase(r.getSex()))
                            .findFirst().orElse(catalogRanges.get(0)));
            String txt = (best.getLowValue() != null ? best.getLowValue().stripTrailingZeros().toPlainString() : "")
                    + " - " + (best.getHighValue() != null ? best.getHighValue().stripTrailingZeros().toPlainString() : "")
                    + " " + best.getUnit();
            return new ReferenceResolution(best.getLowValue(), best.getHighValue(), txt.trim(), best.getSourceName());
        }
        return new ReferenceResolution(null, null, labText, null);
    }

    private static BiomarkerDefinition matchOrLookupCatalog(String code, String name, List<BiomarkerDefinition> catalog) {
        if (code != null) {
            for (BiomarkerDefinition d : catalog) {
                if (d.getCode().equalsIgnoreCase(code.trim())) return d;
            }
        }
        if (name != null) {
            return ReportParserEngine.matchCatalog(name, catalog);
        }
        return null;
    }

    private static String classifyDirection(BiomarkerObservationDto latest, BiomarkerObservationDto previous, BigDecimal delta) {
        if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0) return "STABLE";
        boolean prevOut = "HIGH".equals(previous.getStatusFlag()) || "LOW".equals(previous.getStatusFlag());
        boolean latestNormal = "NORMAL".equals(latest.getStatusFlag());
        if (prevOut && latestNormal) return "IMPROVING";
        if ("NORMAL".equals(previous.getStatusFlag()) && ("HIGH".equals(latest.getStatusFlag()) || "LOW".equals(latest.getStatusFlag()))) {
            return "WORSENING";
        }
        if ("HIGH".equals(previous.getStatusFlag()) && "HIGH".equals(latest.getStatusFlag())) {
            return delta.signum() < 0 ? "IMPROVING" : "WORSENING";
        }
        if ("LOW".equals(previous.getStatusFlag()) && "LOW".equals(latest.getStatusFlag())) {
            return delta.signum() > 0 ? "IMPROVING" : "WORSENING";
        }
        return delta.signum() > 0 ? "INCREASED" : "DECREASED";
    }

    private static String buildTrendSentence(
            BiomarkerObservationDto latest, BiomarkerObservationDto previous, BigDecimal delta, String direction) {
        String sign = delta.signum() > 0 ? "+" : "";
        return String.format("%s changed from %s %s (%s) to %s %s (%s), a %s%s %s shift (%s).",
                latest.getBiomarkerName(),
                previous.getNumericValue().stripTrailingZeros().toPlainString(), previous.getUnit(), previous.getObservedDate(),
                latest.getNumericValue().stripTrailingZeros().toPlainString(), latest.getUnit(), latest.getObservedDate(),
                sign, delta.stripTrailingZeros().toPlainString(), latest.getUnit(),
                direction.toLowerCase(Locale.ROOT));
    }

    private List<ExtractedMeasurementDto> deserializeMeasurements(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<List<ExtractedMeasurementDto>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<AiSourceCitationDto> deserializeSources(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<AiSourceCitationDto>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private BiomarkerCatalogItemDto mapCatalogItem(BiomarkerDefinition d, List<BiomarkerReferenceRange> ranges) {
        return BiomarkerCatalogItemDto.builder()
                .code(d.getCode())
                .name(d.getName())
                .category(d.getCategory())
                .defaultUnit(d.getDefaultUnit())
                .fhirLoincCode(d.getFhirLoincCode())
                .educationalSummary(d.getEducationalSummary())
                .referenceRanges(ranges.stream().map(r -> BiomarkerReferenceRangeDto.builder()
                        .rangeTier(r.getRangeTier())
                        .sex(r.getSex())
                        .lowValue(r.getLowValue())
                        .highValue(r.getHighValue())
                        .unit(r.getUnit())
                        .sourceName(r.getSourceName())
                        .clinicalContext(r.getClinicalContext())
                        .build()).toList())
                .build();
    }

    private ReportExtractionDto mapExtractionDto(
            HealthReportExtraction e, List<ExtractedMeasurementDto> measurements, List<String> warnings) {
        return ReportExtractionDto.builder()
                .extractionUuid(e.getExtractionUuid())
                .patientId(e.getPatientId())
                .medicalRecordId(e.getMedicalRecordId())
                .sourceFilename(e.getSourceFilename())
                .sourceMimeType(e.getSourceMimeType())
                .labName(e.getLabName())
                .reportDate(e.getReportDate())
                .status(e.getStatus())
                .extractedMeasurements(measurements)
                .warnings(warnings)
                .createdAt(e.getCreatedAt())
                .verifiedAt(e.getVerifiedAt())
                .build();
    }

    private BiomarkerObservationDto mapObservation(HealthBiomarkerObservation o) {
        return BiomarkerObservationDto.builder()
                .patientUserId(o.getResidentUserId())
                .communityId(o.getTenantId())
                .id(o.getId())
                .observationUuid(o.getObservationUuid())
                .patientId(o.getPatientId())
                .medicalRecordId(o.getMedicalRecordId())
                .biomarkerCode(o.getBiomarkerCode())
                .biomarkerName(o.getBiomarkerName())
                .category(o.getCategory())
                .numericValue(o.getNumericValue())
                .unit(o.getUnit())
                .labReferenceLow(o.getLabReferenceLow())
                .labReferenceHigh(o.getLabReferenceHigh())
                .labReferenceText(o.getLabReferenceText())
                .referenceSource(o.getReferenceSource())
                .statusFlag(o.getStatusFlag())
                .labName(o.getLabName())
                .observedDate(o.getObservedDate())
                .verifiedByResident(o.getVerifiedByResident())
                .notes(o.getNotes())
                .build();
    }

    private MedicationSupplementDto mapMedication(HealthMedicationSupplement m) {
        return MedicationSupplementDto.builder()
                .patientUserId(m.getResidentUserId())
                .communityId(m.getTenantId())
                .id(m.getId())
                .itemUuid(m.getItemUuid())
                .patientId(m.getPatientId())
                .itemType(m.getItemType())
                .name(m.getName())
                .dosage(m.getDosage())
                .frequency(m.getFrequency())
                .scheduleTime(m.getScheduleTime())
                .startDate(m.getStartDate())
                .endDate(m.getEndDate())
                .prescribedBy(m.getPrescribedBy())
                .linkedRecordId(m.getLinkedRecordId())
                .reminderEnabled(m.getReminderEnabled())
                .isActive(m.getIsActive())
                .notes(m.getNotes())
                .build();
    }

    private ConsentGrantDto mapConsent(HealthRecordConsentGrant g) {
        return ConsentGrantDto.builder()
                .grantUuid(g.getGrantUuid())
                .patientId(g.getPatientId())
                .ownerUserId(g.getOwnerUserId())
                .granteeUserId(g.getGranteeUserId())
                .granteeName(g.getGranteeName())
                .granteeRole(g.getGranteeRole())
                .allowedScopes(new ArrayList<>(parseScopes(g.getAllowedScopes())))
                .purpose(g.getPurpose())
                .validFrom(g.getValidFrom())
                .validUntil(g.getValidUntil())
                .revoked(g.getRevoked())
                .revokedAt(g.getRevokedAt())
                .build();
    }

    private AiSessionDto mapAiSession(HealthAiSession s) {
        return AiSessionDto.builder()
                .sessionUuid(s.getSessionUuid())
                .patientId(s.getPatientId())
                .title(s.getTitle())
                .aiConsentAcked(s.getAiConsentAcked())
                .createdAt(s.getCreatedAt())
                .updatedAt(s.getUpdatedAt())
                .build();
    }

    private AiMessageDto mapAiMessage(HealthAiMessage m) {
        return AiMessageDto.builder()
                .id(m.getId())
                .role(m.getRole())
                .content(m.getContent())
                .sources(deserializeSources(m.getSourcesJson()))
                .missingDataNotes(m.getMissingDataNotes())
                .safetyNotice(m.getSafetyNotice())
                .createdAt(m.getCreatedAt())
                .build();
    }

    private static MedicalRecordDto mapMedicalRecord(HealthMedicalRecord r) {
        return MedicalRecordDto.builder()
                .id(r.getId())
                .patientId(r.getPatientId())
                .doctorId(r.getDoctorId())
                .recordType(r.getRecordType())
                .title(r.getTitle())
                .recordDate(r.getRecordDate())
                .clinicalNotes(r.getClinicalNotes())
                .documentFileUrl(r.getDocumentFileUrl())
                .build();
    }
}
