package com.manacommunity.api.identity.portability.service;

import com.manacommunity.api.identity.portability.dto.ImportResult;
import com.manacommunity.api.identity.portability.entity.CommunityFederationLink;
import com.manacommunity.api.identity.portability.entity.ResidentPortabilityToken;
import com.manacommunity.api.identity.portability.entity.ResidentReputationScore;
import com.manacommunity.api.identity.portability.repository.CommunityFederationLinkRepository;
import com.manacommunity.api.identity.portability.repository.ResidentPortabilityTokenRepository;
import com.manacommunity.api.identity.portability.repository.ResidentReputationScoreRepository;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.model.UserEngagementScore;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.repository.UserEngagementScoreRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ResidentPortabilityService {

    private static final Set<String> VALID_LINK_TYPES = Set.of(
            "IDENTITY_SHARE", "SPORTS_LEAGUE", "VENDOR_RATINGS",
            "SOCIAL_NETWORK", "VENDOR_EXCHANGE", "EDUCATION_CLUSTER", "FULL"
    );

    private final ResidentPortabilityTokenRepository tokenRepo;
    private final ResidentReputationScoreRepository reputationRepo;
    private final CommunityFederationLinkRepository federationRepo;
    private final AppUserRepository userRepo;

    @Autowired(required = false)
    private InvoiceRepository invoiceRepository;

    @Autowired(required = false)
    private UserEngagementScoreRepository engagementScoreRepository;

    public void setInvoiceRepository(InvoiceRepository invoiceRepository) {
        this.invoiceRepository = invoiceRepository;
    }

    public void setEngagementScoreRepository(UserEngagementScoreRepository engagementScoreRepository) {
        this.engagementScoreRepository = engagementScoreRepository;
    }

    // ── Portability token ────────────────────────────────────────────────────

    @Transactional
    public ResidentPortabilityToken generatePortabilityToken(Long residentId, Long communityId) {
        // Reuse unexpired token if one exists
        return tokenRepo
                .findTopByResidentIdAndSourceCommunityIdAndExpiresAtAfterOrderByCreatedAtDesc(
                        residentId, communityId, Instant.now())
                .orElseGet(() -> buildNewToken(residentId, communityId));
    }

    private ResidentPortabilityToken buildNewToken(Long residentId, Long communityId) {
        ResidentReputationScore rep = reputationRepo
                .findByResidentIdAndCommunityId(residentId, communityId)
                .orElseGet(() -> computeReputationScore(residentId, communityId));

        AppUser user = userRepo.findById(residentId).orElseThrow();

        boolean kycVerified = Boolean.TRUE.equals(user.getIsActive()) && "VERIFIED".equalsIgnoreCase(user.getKycStatus());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("residentId", residentId);
        payload.put("name", user.getFullName() != null ? user.getFullName() : user.getName());
        payload.put("verified", kycVerified);
        payload.put("kyc_verified", kycVerified);
        payload.put("reputationScore", rep.getScore());
        payload.put("reputation_score", rep.getScore());
        payload.put("tenureMonths", rep.getTenureMonths());
        payload.put("tenure_months", rep.getTenureMonths());
        payload.put("badges", rep.getBadges() != null ? rep.getBadges() : List.of());
        payload.put("paymentScore", rep.getPaymentScore());
        payload.put("payment_score", rep.getPaymentScore());
        payload.put("participationScore", rep.getParticipation());
        payload.put("participation_score", rep.getParticipation());
        payload.put("generated_at", Instant.now().toString());

        String rawToken = UUID.randomUUID().toString() + residentId + System.currentTimeMillis();
        String tokenHash = sha256(rawToken);

        return tokenRepo.save(ResidentPortabilityToken.builder()
                .residentId(residentId)
                .sourceCommunityId(communityId)
                .tokenHash(tokenHash)
                .exportPayload(payload)
                .expiresAt(Instant.now().plus(30, ChronoUnit.DAYS))
                .build());
    }

    @Transactional
    public ImportResult importResidentProfile(Long targetCommunityId, String tokenHash) {
        ResidentPortabilityToken token = tokenRepo
                .findByTokenHashAndExpiresAtAfterAndClaimedAtIsNull(tokenHash, Instant.now())
                .orElseThrow(() -> new IllegalArgumentException("Token not found, expired, or already claimed"));

        // Mark claimed
        token.setClaimedAt(Instant.now());
        token.setClaimedByCommunity(targetCommunityId);
        tokenRepo.save(token);

        Map<String, Object> payload = token.getExportPayload();
        boolean kycAutoVerified = Boolean.TRUE.equals(payload.get("kyc_verified"));
        Double repScore = payload.get("reputation_score") instanceof Number n ? n.doubleValue() : 50.0;

        // Seed reputation score in target community
        Long residentId = token.getResidentId();
        ResidentReputationScore targetRep = reputationRepo
                .findByResidentIdAndCommunityId(residentId, targetCommunityId)
                .orElseGet(() -> ResidentReputationScore.builder()
                        .residentId(residentId).communityId(targetCommunityId).build());

        targetRep.setScore(BigDecimal.valueOf(repScore).setScale(2, RoundingMode.HALF_UP));
        targetRep.setComputedAt(Instant.now());
        reputationRepo.save(targetRep);

        log.info("Imported resident {} profile into community {}: kycAutoVerified={}, repScore={}",
                residentId, targetCommunityId, kycAutoVerified, repScore);

        return ImportResult.builder()
                .residentId(residentId)
                .kycAutoVerified(kycAutoVerified)
                .reputationScoreCopied(repScore)
                .importedPayload(payload)
                .message("Resident profile imported successfully")
                .build();
    }

    public Optional<ResidentPortabilityToken> getMyToken(Long residentId, Long communityId) {
        return tokenRepo.findTopByResidentIdAndSourceCommunityIdAndExpiresAtAfterOrderByCreatedAtDesc(
                residentId, communityId, Instant.now());
    }

    // ── Reputation ───────────────────────────────────────────────────────────

    @Transactional
    public ResidentReputationScore computeReputationScore(Long residentId, Long communityId) {
        AppUser user = userRepo.findById(residentId).orElseThrow();

        // Tenure: months since account created (proxy for community join)
        long tenureMonths = user.getCreatedAt() != null
                ? Math.max(0L, ChronoUnit.MONTHS.between(user.getCreatedAt().toLocalDate(), LocalDate.now()))
                : 0L;

        // Participation score (0–100): up to 40 pts from tenure + up to 60 pts from real engagement activity
        int engagementPoints = 0;
        if (engagementScoreRepository != null && communityId != null) {
            engagementPoints = engagementScoreRepository.findByUserIdAndCommunityId(residentId, communityId)
                    .map(UserEngagementScore::getTotalPoints)
                    .orElse(0);
        }
        long tenureComponent = Math.min(tenureMonths * 2L, 40L);
        long engagementComponent = Math.min(engagementPoints / 5L, 60L);
        BigDecimal participation = BigDecimal.valueOf(Math.min(tenureComponent + engagementComponent, 100L))
                .setScale(2, RoundingMode.HALF_UP);

        // Payment score (0–100): computed from real resident invoices & payment timeliness
        InvoicePaymentMetrics metrics = computePaymentMetrics(residentId, communityId);
        BigDecimal paymentScore = metrics.paymentScore();

        // Composite: 60% payment + 40% participation
        BigDecimal composite = paymentScore.multiply(BigDecimal.valueOf(0.6))
                .add(participation.multiply(BigDecimal.valueOf(0.4)))
                .setScale(2, RoundingMode.HALF_UP);

        List<Map<String, Object>> badges = new ArrayList<>();
        String earnedAt = Instant.now().toString();
        if (tenureMonths >= 12) badges.add(Map.of("type", "LONG_TENURE", "label", "1 Year Resident", "earned_at", earnedAt, "earnedAt", earnedAt));
        if (tenureMonths >= 36) badges.add(Map.of("type", "FOUNDING_RESIDENT", "label", "3 Year Veteran", "earned_at", earnedAt, "earnedAt", earnedAt));
        if (metrics.totalInvoices() >= 3 && metrics.overdueCount() == 0 && paymentScore.compareTo(BigDecimal.valueOf(90)) >= 0) {
            badges.add(Map.of("type", "CONSISTENT_PAYER", "label", "Consistent Payer", "earned_at", earnedAt, "earnedAt", earnedAt));
        }
        if (engagementPoints >= 150) {
            badges.add(Map.of("type", "COMMUNITY_HELPER", "label", "Active Contributor", "earned_at", earnedAt, "earnedAt", earnedAt));
        }

        ResidentReputationScore score = reputationRepo
                .findByResidentIdAndCommunityId(residentId, communityId)
                .orElseGet(() -> ResidentReputationScore.builder()
                        .residentId(residentId).communityId(communityId).build());

        score.setScore(composite);
        score.setPaymentScore(paymentScore);
        score.setParticipation(participation);
        score.setTenureMonths((int) tenureMonths);
        score.setBadges(badges);
        score.setComputedAt(Instant.now());

        return reputationRepo.save(score);
    }

    public Optional<ResidentReputationScore> getMyScore(Long residentId, Long communityId) {
        return reputationRepo.findByResidentIdAndCommunityId(residentId, communityId);
    }

    @Scheduled(cron = "0 0 3 1 * *")
    public void recomputeAllScores() {
        log.info("Scheduled: recomputing all resident reputation scores");
        // Recompute per existing score records
        reputationRepo.findAll().forEach(r ->
                computeReputationScore(r.getResidentId(), r.getCommunityId()));
    }

    // ── Federation ───────────────────────────────────────────────────────────

    @Transactional
    public CommunityFederationLink initiateFederation(Long communityId, Long targetCommunityId,
                                                       String linkType, Long initiatedBy) {
        if (communityId == null || targetCommunityId == null) {
            throw new IllegalArgumentException("Both source and target community IDs are required");
        }
        if (Objects.equals(communityId, targetCommunityId)) {
            throw new IllegalArgumentException("A community cannot federate with itself");
        }
        String type = (linkType == null || linkType.isBlank())
                ? "IDENTITY_SHARE"
                : linkType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_LINK_TYPES.contains(type)) {
            throw new IllegalArgumentException("Unsupported federation linkType: " + linkType);
        }

        // Canonical ordering: smaller id always goes in communityIdA
        Long a = Math.min(communityId, targetCommunityId);
        Long b = Math.max(communityId, targetCommunityId);
        federationRepo.findByCommunityIdAAndCommunityIdBAndLinkType(a, b, type)
                .ifPresent(existing -> {
                    throw new IllegalStateException("Federation link already exists with status: " + existing.getStatus());
                });

        return federationRepo.save(CommunityFederationLink.builder()
                .communityIdA(a)
                .communityIdB(b)
                .linkType(type)
                .initiatedBy(initiatedBy)
                .initiatedByCommunityId(communityId)
                .build());
    }

    @Transactional
    public CommunityFederationLink approveFederation(Long linkId, Long approvedBy) {
        return approveFederation(linkId, null, approvedBy, true);
    }

    @Transactional
    public CommunityFederationLink approveFederation(
            Long linkId, Long approverCommunityId, Long approvedBy, boolean isSuperAdmin) {
        CommunityFederationLink link = federationRepo.findById(linkId)
                .orElseThrow(() -> new NoSuchElementException("Federation link not found: " + linkId));

        if (!isSuperAdmin) {
            if (approverCommunityId == null
                    || (!approverCommunityId.equals(link.getCommunityIdA()) && !approverCommunityId.equals(link.getCommunityIdB()))) {
                throw new AccessDeniedException("Only an admin of a participating community can approve this federation link");
            }
            if (link.getInitiatedByCommunityId() != null && approverCommunityId.equals(link.getInitiatedByCommunityId())) {
                throw new AccessDeniedException("Initiating community cannot self-approve a bilateral federation request");
            }
        }

        link.setStatus("ACTIVE");
        link.setApprovedBy(approvedBy);
        link.setApprovedAt(Instant.now());
        return federationRepo.save(link);
    }

    public List<CommunityFederationLink> getFederatedCommunities(Long communityId) {
        return federationRepo.findAllByCommunity(communityId);
    }

    public Set<Long> getActiveFederatedPartnerIds(Long communityId, Collection<String> allowedLinkTypes) {
        if (communityId == null) return Set.of();
        List<CommunityFederationLink> links = allowedLinkTypes == null || allowedLinkTypes.isEmpty()
                ? federationRepo.findActiveByCommunity(communityId)
                : federationRepo.findActiveByCommunityAndLinkTypes(communityId, allowedLinkTypes);
        Set<Long> partners = new LinkedHashSet<>();
        for (CommunityFederationLink link : links) {
            Long partner = communityId.equals(link.getCommunityIdA()) ? link.getCommunityIdB() : link.getCommunityIdA();
            if (partner != null && !partner.equals(communityId)) {
                partners.add(partner);
            }
        }
        return partners;
    }

    private record InvoicePaymentMetrics(BigDecimal paymentScore, int totalInvoices, int overdueCount) {}

    private InvoicePaymentMetrics computePaymentMetrics(Long residentId, Long communityId) {
        if (invoiceRepository == null || residentId == null) {
            return new InvoicePaymentMetrics(BigDecimal.valueOf(75.00).setScale(2, RoundingMode.HALF_UP), 0, 0);
        }
        List<Invoice> all = invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(residentId);
        List<Invoice> scoped = all.stream()
                .filter(inv -> !"CANCELLED".equalsIgnoreCase(inv.getStatus()))
                .filter(inv -> communityId == null || inv.getCommunity() == null || communityId.equals(inv.getCommunity().getId()))
                .toList();

        if (scoped.isEmpty()) {
            return new InvoicePaymentMetrics(BigDecimal.valueOf(75.00).setScale(2, RoundingMode.HALF_UP), 0, 0);
        }

        LocalDate today = LocalDate.now();
        int total = scoped.size();
        int paid = 0;
        int onTime = 0;
        int overduePastDue = 0;
        for (Invoice inv : scoped) {
            String status = inv.getStatus() != null ? inv.getStatus().toUpperCase(Locale.ROOT) : "";
            if ("PAID".equals(status)) {
                paid++;
                if (inv.getDueDate() == null || inv.getPaidAt() == null
                        || !inv.getPaidAt().toLocalDate().isAfter(inv.getDueDate())) {
                    onTime++;
                }
            } else if ("OVERDUE".equals(status)
                    || (("UNPAID".equals(status) || "PARTIAL".equals(status))
                    && inv.getDueDate() != null && inv.getDueDate().isBefore(today))) {
                overduePastDue++;
            }
        }

        double raw = ((paid * 85.0) + (onTime * 15.0)) / total - (overduePastDue * 10.0);
        double clamped = Math.max(0.0, Math.min(100.0, raw));
        return new InvoicePaymentMetrics(
                BigDecimal.valueOf(clamped).setScale(2, RoundingMode.HALF_UP),
                total,
                overduePastDue
        );
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 failed", e);
        }
    }
}
