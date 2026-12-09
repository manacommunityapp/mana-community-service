package com.manacommunity.api.hrm.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.hrm.entity.HrContractorAgency;
import com.manacommunity.api.hrm.entity.HrContractorPunch;
import com.manacommunity.api.hrm.entity.HrContractorPunch.Direction;
import com.manacommunity.api.hrm.entity.HrContractorWorker;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.repository.HrContractorAgencyRepository;
import com.manacommunity.api.hrm.repository.HrContractorPunchRepository;
import com.manacommunity.api.hrm.repository.HrContractorWorkerRepository;
import com.manacommunity.api.hrm.repository.HrOrganizationRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

/** Contractor agencies, their workers and their gate punches, always limited to the caller's own society. */
@Service
@Transactional
public class ContractorWorkforceService {

    /** An entry with no exit stops counting after this long: the exit was missed. */
    static final Duration LONGEST_SHIFT = Duration.ofHours(18);

    private final HrContractorAgencyRepository agencies;
    private final HrContractorWorkerRepository workers;
    private final HrContractorPunchRepository punches;
    private final HrOrganizationRepository organizations;
    private final TimeGuardEvaluatorService timeGuard;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.access.biometric.TrustedBiometricVerifier trustedVerifier;

    public ContractorWorkforceService(
            HrContractorAgencyRepository agencies,
            HrContractorWorkerRepository workers,
            HrContractorPunchRepository punches,
            HrOrganizationRepository organizations) {
        this(agencies, workers, punches, organizations, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ContractorWorkforceService(
            HrContractorAgencyRepository agencies,
            HrContractorWorkerRepository workers,
            HrContractorPunchRepository punches,
            HrOrganizationRepository organizations,
            @org.springframework.beans.factory.annotation.Autowired(required = false) TimeGuardEvaluatorService timeGuard) {
        this.agencies = agencies;
        this.workers = workers;
        this.punches = punches;
        this.organizations = organizations;
        this.timeGuard = timeGuard;
    }

    public record AgencyView(Long id, Long organizationId, String agencyName, String agencyCode, String contactPerson,
                             String phone, String email, String gstNumber, BigDecimal billingRatePerHour,
                             Integer maxHeadcountQuota, int activeHeadcount, String complianceStatus, boolean isActive) {
    }

    public record WorkerView(Long id, Long agencyId, String agencyName, String workerCode, String fullName, String phone,
                             String category, String deployedSite, String shiftName, boolean kycVerified,
                             boolean dpdpConsentSigned, boolean safetyTrainingPassed, String status, boolean onDuty,
                             LocalDateTime lastPunchTime, boolean biometricEnrolled) {
    }

    public record AgencyRequest(String agencyName, String agencyCode, String contactPerson, String phone, String email,
                                String gstNumber, BigDecimal billingRatePerHour, Integer maxHeadcountQuota,
                                String complianceStatus) {
    }

    public record WorkerRequest(Long agencyId, String workerCode, String fullName, String phone, String category,
                                String deployedSite, String shiftName, Boolean kycVerified, Boolean dpdpConsentSigned,
                                Boolean safetyTrainingPassed) {
    }

    public record Roster(List<AgencyView> agencies, List<WorkerView> workers) {
    }

    public record AgencyHours(Long agencyId, String agencyName, String billingPeriod, BigDecimal hours,
                              BigDecimal hourlyRate, BigDecimal amount, int unclosedShifts) {
    }

    // ── Office ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<AgencyView> agencies(AppUser user, Long orgId) {
        HrOrganization org = organization(user, orgId);
        Set<Long> onDuty = onDuty(org.getCommunityId());
        return agencies.findByOrganizationIdAndIsActiveTrue(org.getId()).stream()
                .map(a -> view(a, onDutyCount(a, onDuty)))
                .toList();
    }

    public AgencyView createAgency(AppUser user, Long orgId, AgencyRequest request) {
        HrOrganization org = organization(user, orgId);
        String name = required(request.agencyName(), "Agency name");
        String contact = required(request.contactPerson(), "Contact person");
        String phone = required(request.phone(), "Contact phone");
        String code = blank(request.agencyCode()) ? generated("AGY-") : request.agencyCode().trim();
        if (agencies.findByAgencyCode(code).isPresent()) {
            throw new InvalidInputException("That agency code is already in use.");
        }
        HrContractorAgency agency = HrContractorAgency.builder()
                .organizationId(org.getId()).communityId(org.getCommunityId())
                .agencyName(name).agencyCode(code).contactPerson(contact).phone(phone)
                .email(trimmed(request.email())).gstNumber(trimmed(request.gstNumber()))
                .billingRatePerHour(notNegative(request.billingRatePerHour()))
                .maxHeadcountQuota(request.maxHeadcountQuota() == null ? 0 : Math.max(0, request.maxHeadcountQuota()))
                .build();
        return view(agencies.save(agency), 0);
    }

    public AgencyView updateAgency(AppUser user, Long orgId, Long agencyId, AgencyRequest request) {
        HrOrganization org = organization(user, orgId);
        HrContractorAgency agency = agencyOf(org, agencyId);
        if (!blank(request.agencyName())) agency.setAgencyName(request.agencyName().trim());
        if (!blank(request.contactPerson())) agency.setContactPerson(request.contactPerson().trim());
        if (!blank(request.phone())) agency.setPhone(request.phone().trim());
        if (request.email() != null) agency.setEmail(trimmed(request.email()));
        if (request.maxHeadcountQuota() != null) agency.setMaxHeadcountQuota(Math.max(0, request.maxHeadcountQuota()));
        if (request.billingRatePerHour() != null) {
            agency.setBillingRatePerHour(notNegative(request.billingRatePerHour()));
        }
        if (!blank(request.complianceStatus())) agency.setComplianceStatus(request.complianceStatus().trim());
        agency.setUpdatedAt(LocalDateTime.now());
        return view(agencies.save(agency), onDutyCount(agency, onDuty(org.getCommunityId())));
    }

    @Transactional(readOnly = true)
    public List<WorkerView> workers(AppUser user, Long orgId, Long agencyId) {
        HrOrganization org = organization(user, orgId);
        List<HrContractorWorker> list = agencyId == null
                ? workers.findByOrganizationId(org.getId())
                : workers.findByAgencyId(agencyOf(org, agencyId).getId());
        Set<Long> onDuty = onDuty(org.getCommunityId());
        return list.stream()
                .filter(w -> w.getAgency() != null && org.getCommunityId().equals(w.getAgency().getCommunityId()))
                .map(w -> view(w, onDuty.contains(w.getId())))
                .toList();
    }

    public WorkerView createWorker(AppUser user, Long orgId, WorkerRequest request) {
        HrOrganization org = organization(user, orgId);
        if (request.agencyId() == null) {
            throw new InvalidInputException("Choose the worker's agency.");
        }
        HrContractorAgency agency = agencyOf(org, request.agencyId());
        String name = required(request.fullName(), "Worker name");
        String code = blank(request.workerCode()) ? generated("WRK-") : request.workerCode().trim();
        if (workers.findByWorkerCode(code).isPresent()) {
            throw new InvalidInputException("That worker code is already in use.");
        }
        HrContractorWorker worker = HrContractorWorker.builder()
                .agency(agency).organizationId(org.getId()).workerCode(code).fullName(name)
                .phone(trimmed(request.phone())).category(trimmed(request.category()))
                .deployedSite(trimmed(request.deployedSite())).shiftName(trimmed(request.shiftName()))
                .kycVerified(Boolean.TRUE.equals(request.kycVerified()))
                .dpdpConsentSigned(Boolean.TRUE.equals(request.dpdpConsentSigned()))
                .safetyTrainingPassed(Boolean.TRUE.equals(request.safetyTrainingPassed()))
                .build();
        return view(workers.save(worker), false);
    }

    /** Hours between recorded entry and exit in the month, priced at each agency's hourly rate. */
    @Transactional(readOnly = true)
    public List<AgencyHours> hours(AppUser user, Long orgId, YearMonth month) {
        HrOrganization org = organization(user, orgId);
        LocalDateTime from = month.atDay(1).atStartOfDay();
        LocalDateTime to = month.plusMonths(1).atDay(1).atStartOfDay();
        Map<Long, List<HrContractorPunch>> byWorker = new HashMap<>();
        // The exit of a shift begun late on the last day falls in the next month.
        for (HrContractorPunch p : punches.findByCommunityIdAndPunchedAtBetweenOrderByPunchedAtAscIdAsc(
                org.getCommunityId(), from, to.plus(LONGEST_SHIFT))) {
            byWorker.computeIfAbsent(p.getWorkerId(), k -> new ArrayList<>()).add(p);
        }
        LocalDateTime now = LocalDateTime.now();
        List<AgencyHours> result = new ArrayList<>();
        for (HrContractorAgency agency : agencies.findByOrganizationIdAndIsActiveTrue(org.getId())) {
            long minutes = 0;
            int unclosed = 0;
            for (HrContractorWorker worker : workers.findByAgencyId(agency.getId())) {
                LocalDateTime entered = null;
                for (HrContractorPunch p : byWorker.getOrDefault(worker.getId(), List.of())) {
                    if (p.getDirection() == Direction.IN) {
                        if (entered != null) unclosed++;
                        entered = p.getPunchedAt().isBefore(to) ? p.getPunchedAt() : null;
                    } else if (entered != null) {
                        Duration worked = Duration.between(entered, p.getPunchedAt());
                        if (worked.compareTo(LONGEST_SHIFT) <= 0) minutes += worked.toMinutes();
                        else unclosed++;
                        entered = null;
                    }
                }
                if (entered != null && Duration.between(entered, now).compareTo(LONGEST_SHIFT) > 0) unclosed++;
            }
            BigDecimal hours = BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
            BigDecimal rate = agency.getBillingRatePerHour() == null ? BigDecimal.ZERO : agency.getBillingRatePerHour();
            result.add(new AgencyHours(agency.getId(), agency.getAgencyName(), month.toString(), hours, rate,
                    hours.multiply(rate).setScale(2, RoundingMode.HALF_UP), unclosed));
        }
        return result;
    }

    // ── Gate ─────────────────────────────────────────────────────────────

    /** Who is on the rolls and who is inside. The guard gets no phone numbers or rates. */
    @Transactional(readOnly = true)
    public Roster roster(AppUser user) {
        Long communityId = communityOf(user);
        Set<Long> onDuty = onDuty(communityId);
        List<AgencyView> agencyViews = new ArrayList<>();
        List<WorkerView> workerViews = new ArrayList<>();
        for (HrContractorAgency a : agencies.findByCommunityId(communityId)) {
            if (!Boolean.TRUE.equals(a.getIsActive())) continue;
            int present = 0;
            for (HrContractorWorker w : workers.findByAgencyId(a.getId())) {
                boolean in = onDuty.contains(w.getId());
                if (in) present++;
                workerViews.add(new WorkerView(w.getId(), a.getId(), a.getAgencyName(), w.getWorkerCode(),
                        w.getFullName(), null, w.getCategory(), w.getDeployedSite(), w.getShiftName(),
                        Boolean.TRUE.equals(w.getKycVerified()), Boolean.TRUE.equals(w.getDpdpConsentSigned()),
                        Boolean.TRUE.equals(w.getSafetyTrainingPassed()), w.getStatus(), in, w.getLastPunchTime(),
                        w.getEmbeddingVectorB64() != null && !w.getEmbeddingVectorB64().isBlank()));
            }
            agencyViews.add(new AgencyView(a.getId(), a.getOrganizationId(), a.getAgencyName(), a.getAgencyCode(),
                    null, null, null, null, null, a.getMaxHeadcountQuota(), present, a.getComplianceStatus(), true));
        }
        return new Roster(agencyViews, workerViews);
    }

    /** Records entry or exit. Workers already in that state are left alone, so a repeated tap changes nothing. */
    public Roster punch(AppUser user, List<Long> workerIds, Direction direction) {
        Long communityId = communityOf(user);
        if (workerIds == null || workerIds.isEmpty() || direction == null) {
            throw new InvalidInputException("Choose the workers and whether they are coming in or going out.");
        }
        Set<Long> onDuty = onDuty(communityId);
        LocalDateTime now = LocalDateTime.now();
        for (Long id : new LinkedHashSet<>(workerIds)) {
            HrContractorWorker worker = workers.findById(id)
                    .filter(w -> w.getAgency() != null && communityId.equals(w.getAgency().getCommunityId()))
                    .orElseThrow(() -> new InvalidInputException("That worker is not on your society's rolls."));
            if (onDuty.contains(id) == (direction == Direction.IN)) continue;
            punches.save(HrContractorPunch.builder().communityId(communityId).workerId(id)
                    .direction(direction).punchedAt(now).punchedBy(user.getId()).build());
            worker.setLastPunchTime(now);
            workers.save(worker);
            if (direction == Direction.IN) {
                onDuty.add(id);
                if (timeGuard != null) {
                    int activeAfter = onDutyCount(worker.getAgency(), onDuty);
                    timeGuard.evaluateContractorQuota(worker.getAgency(), worker, activeAfter, "GUARD_CREW_GATE");
                }
            } else {
                onDuty.remove(id);
            }
        }
        return roster(user);
    }

    public WorkerView enrollWorkerFace(AppUser user, Long orgId, Long workerId, String faceImageBase64, boolean dpdpConsentSigned) {
        HrOrganization org = organization(user, orgId);
        if (!dpdpConsentSigned) {
            throw new InvalidInputException("DPDP Act 2023 s.6 explicit consent must be signed before capturing worker biometrics.");
        }
        if (trustedVerifier == null || !trustedVerifier.isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Trusted biometric extractor is not configured");
        }
        if (blank(faceImageBase64)) {
            throw new InvalidInputException("A frontal face photo is required.");
        }
        HrContractorWorker worker = workers.findById(workerId)
                .filter(w -> w.getAgency() != null && org.getId().equals(w.getOrganizationId())
                        && org.getCommunityId().equals(w.getAgency().getCommunityId()))
                .orElseThrow(() -> new InvalidInputException("That worker is not on your society's rolls."));

        var ext = trustedVerifier.extractEmbedding(faceImageBase64);
        if (!ext.faceDetected() || !ext.live() || !ext.success() || ext.embedding().isEmpty()) {
            throw new InvalidInputException(ext.message() != null && !ext.message().isBlank()
                    ? ext.message() : "Face liveness or detection failed.");
        }
        try {
            String vectorJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(ext.embedding());
            worker.setEmbeddingVectorB64(vectorJson);
            worker.setFaceEmbeddingHash(ext.embeddingHash());
            worker.setDpdpConsentSigned(true);
            HrContractorWorker saved = workers.save(worker);
            return view(saved, onDuty(org.getCommunityId()).contains(saved.getId()));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize contractor biometric template", e);
        }
    }

    /** Records a kiosk-verified biometric IN or OUT punch for an enrolled contractor worker. */
    public Optional<HrContractorWorker> recordBiometricPunch(Long communityId, Long workerId, Direction direction, LocalDateTime at, String gateLocation) {
        Optional<HrContractorWorker> opt = workers.findById(workerId)
                .filter(w -> w.getAgency() != null && communityId.equals(w.getAgency().getCommunityId()));
        if (opt.isEmpty()) return Optional.empty();

        HrContractorWorker worker = opt.get();
        Set<Long> onDuty = onDuty(communityId);
        if (onDuty.contains(worker.getId()) != (direction == Direction.IN)) {
            LocalDateTime when = at != null ? at : LocalDateTime.now();
            punches.save(HrContractorPunch.builder()
                    .communityId(communityId)
                    .workerId(worker.getId())
                    .direction(direction)
                    .punchedAt(when)
                    .punchedBy(0L)
                    .build());
            worker.setLastPunchTime(when);
            workers.save(worker);
            if (direction == Direction.IN) {
                onDuty.add(worker.getId());
                if (timeGuard != null) {
                    timeGuard.evaluateContractorQuota(worker.getAgency(), worker, onDutyCount(worker.getAgency(), onDuty), gateLocation);
                }
            }
        }
        return Optional.of(worker);
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    /** Workers whose latest punch is a recent entry. */
    private Set<Long> onDuty(Long communityId) {
        LocalDateTime now = LocalDateTime.now();
        Map<Long, Direction> latest = new HashMap<>();
        for (HrContractorPunch p : punches.findByCommunityIdAndPunchedAtBetweenOrderByPunchedAtAscIdAsc(
                communityId, now.minus(LONGEST_SHIFT), now.plusMinutes(1))) {
            latest.put(p.getWorkerId(), p.getDirection());
        }
        Set<Long> in = new HashSet<>();
        latest.forEach((worker, direction) -> {
            if (direction == Direction.IN) in.add(worker);
        });
        return in;
    }

    private int onDutyCount(HrContractorAgency agency, Set<Long> onDuty) {
        return (int) workers.findByAgencyId(agency.getId()).stream().filter(w -> onDuty.contains(w.getId())).count();
    }

    private HrOrganization organization(AppUser user, Long orgId) {
        HrOrganization org = organizations.findById(orgId).orElse(null);
        if (org == null || org.getCommunityId() == null
                || !(user.hasRole("SUPER_ADMIN") || org.getCommunityId().equals(communityOf(user)))) {
            throw new AccessDeniedException("This organisation is not part of your society.");
        }
        return org;
    }

    private HrContractorAgency agencyOf(HrOrganization org, Long agencyId) {
        return agencies.findById(agencyId)
                .filter(a -> org.getId().equals(a.getOrganizationId()) && org.getCommunityId().equals(a.getCommunityId()))
                .orElseThrow(() -> new InvalidInputException("That agency is not on your society's rolls."));
    }

    private static Long communityOf(AppUser user) {
        if (user.getCommunity() == null) {
            throw new InvalidInputException("You are not linked to a community");
        }
        return user.getCommunity().getId();
    }

    private static AgencyView view(HrContractorAgency a, int onDuty) {
        return new AgencyView(a.getId(), a.getOrganizationId(), a.getAgencyName(), a.getAgencyCode(),
                a.getContactPerson(), a.getPhone(), a.getEmail(), a.getGstNumber(), a.getBillingRatePerHour(),
                a.getMaxHeadcountQuota(), onDuty, a.getComplianceStatus(), Boolean.TRUE.equals(a.getIsActive()));
    }

    private static WorkerView view(HrContractorWorker w, boolean onDuty) {
        HrContractorAgency a = w.getAgency();
        return new WorkerView(w.getId(), a.getId(), a.getAgencyName(), w.getWorkerCode(), w.getFullName(), w.getPhone(),
                w.getCategory(), w.getDeployedSite(), w.getShiftName(), Boolean.TRUE.equals(w.getKycVerified()),
                Boolean.TRUE.equals(w.getDpdpConsentSigned()), Boolean.TRUE.equals(w.getSafetyTrainingPassed()),
                w.getStatus(), onDuty, w.getLastPunchTime(),
                w.getEmbeddingVectorB64() != null && !w.getEmbeddingVectorB64().isBlank());
    }

    private static String generated(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String trimmed(String value) {
        return blank(value) ? null : value.trim();
    }

    private static String required(String value, String label) {
        if (blank(value)) {
            throw new InvalidInputException(label + " is required.");
        }
        return value.trim();
    }

    private static BigDecimal notNegative(BigDecimal value) {
        if (value == null) return BigDecimal.ZERO;
        if (value.signum() < 0) {
            throw new InvalidInputException("The hourly rate cannot be negative.");
        }
        return value;
    }
}
