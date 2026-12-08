package com.manacommunity.api.adtech.service;

import com.manacommunity.api.adtech.dto.AdTechDtos.*;
import com.manacommunity.api.adtech.entity.*;
import com.manacommunity.api.adtech.repository.*;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Campaign authoring workflow, advertiser workspace, community inventory opt-in,
 * resident consent leads, offline activations, and reporting for Hyperlocal AdTech.
 */
@Service
@RequiredArgsConstructor
public class AdTechCampaignManagementService {

    private final AdCampaignRepository campaignRepository;
    private final AdCreativeRepository creativeRepository;
    private final AdImpressionRepository impressionRepository;
    private final AdClickRepository clickRepository;
    private final AdAdvertiserRepository advertiserRepository;
    private final AdPlacementRepository placementRepository;
    private final AdCommunityInventoryRepository inventoryRepository;
    private final AdCampaignLeadRepository leadRepository;
    private final AdCampaignActivationRepository activationRepository;
    private final AdCampaignAuditRepository auditRepository;
    private final VoucherClaimRepository voucherClaimRepository;
    private final VoucherRedemptionRepository voucherRedemptionRepository;
    private final AdPacingRedisService pacingRedisService;

    @Transactional(readOnly = true)
    public List<AdPlacementDto> listPlacements() {
        List<AdPlacementEntity> stored = placementRepository.findAllByOrderByPlacementIdAsc();
        if (!stored.isEmpty()) {
            return stored.stream().map(this::toPlacementDto).toList();
        }
        return List.of(
                new AdPlacementDto("community_feed", "Community Feed Banner", "IN_APP_WEB",
                        List.of("BANNER", "NATIVE", "VIDEO"),
                        "High-visibility card inside the resident community notice & social feed.",
                        1200, 400, 12000L, true),
                new AdPlacementDto("gate_pass_interstitial", "Gate Pass Confirmation", "MOBILE_GATE",
                        List.of("BANNER", "INTERSTITIAL"),
                        "Full-width card shown after visitor gate pass approval.",
                        1080, 540, 15000L, true)
        );
    }

    @Transactional
    public AdCampaignDto createCampaign(CreateCampaignRequest req, Long actorId) {
        if (req == null || req.name() == null || req.name().isBlank()) {
            throw new InvalidInputException("Campaign name is required.");
        }
        if (req.totalBudgetPaise() <= 0 || req.cpmPaise() <= 0) {
            throw new InvalidInputException("totalBudgetPaise and cpmPaise must be positive.");
        }
        if (req.creative() == null || req.creative().assetUrl() == null || req.creative().assetUrl().isBlank()
                || req.creative().ctaUrl() == null || req.creative().ctaUrl().isBlank()) {
            throw new InvalidInputException("Primary creative assetUrl and ctaUrl are required.");
        }

        UUID campaignUuid = UUID.randomUUID();
        UUID advertiserUuid = parseOptionalUuid(req.advertiserId(), "advertiserId");
        String brandName = "Mana Partner";
        String brandId = "mana-partner";
        if (advertiserUuid != null) {
            AdAdvertiserEntity adv = advertiserRepository.findByAdvertiserId(advertiserUuid)
                    .orElseThrow(() -> new ResourceNotFoundException("Advertiser", req.advertiserId()));
            brandName = adv.getBrandName();
            brandId = adv.getAdvertiserId().toString();
        }

        Instant startAt = parseInstantOrNow(req.startAt());
        Instant endAt = req.endAt() != null && !req.endAt().isBlank()
                ? parseInstantOrNow(req.endAt())
                : startAt.plusSeconds(30L * 86400);

        AdCampaignEntity campaign = new AdCampaignEntity();
        campaign.setCampaignId(campaignUuid);
        campaign.setAdvertiserId(advertiserUuid);
        campaign.setBrandId(brandId);
        campaign.setBrandName(brandName);
        campaign.setName(req.name().trim());
        campaign.setTotalBudgetPaise(req.totalBudgetPaise());
        campaign.setSpentPaise(0L);
        campaign.setCpmPaise(req.cpmPaise());
        campaign.setDailyCapPaise(req.dailyCapPaise());
        campaign.setFreqCapPerDay(req.freqCapPerDay() > 0 ? req.freqCapPerDay() : 3);
        campaign.setTargeting(req.targeting() != null
                ? req.targeting()
                : new CampaignTargetingDto(List.of(), List.of(), List.of(), List.of(), List.of()));
        campaign.setStatus("DRAFT");
        campaign.setObjective(req.objective() != null && !req.objective().isBlank() ? req.objective().trim() : "AWARENESS");
        campaign.setBriefSummary(req.briefSummary());
        campaign.setStartAt(startAt);
        campaign.setEndAt(endAt);
        campaign.setCreatedBy(actorId != null ? actorId : 0L);
        campaign.setUpdatedBy(actorId != null ? actorId : 0L);
        campaignRepository.save(campaign);

        AdCreativeEntity creative = new AdCreativeEntity();
        creative.setCreativeId(UUID.randomUUID());
        creative.setCampaignId(campaignUuid);
        creative.setCreativeType(req.creative().type() != null ? req.creative().type() : "BANNER");
        creative.setAssetUrl(req.creative().assetUrl().trim());
        creative.setCtaUrl(req.creative().ctaUrl().trim());
        creative.setCtaText(req.creative().ctaText());
        creative.setHeadline(req.creative().headline());
        creative.setBodyText(req.creative().bodyText());
        creative.setBrandLogoUrl(req.creative().brandLogoUrl());
        creative.setWeight(req.creative().weight() > 0 ? req.creative().weight() : 100);
        creative.setWidthPx(req.creative().widthPx());
        creative.setHeightPx(req.creative().heightPx());
        creativeRepository.save(creative);

        recordAudit(campaignUuid, "CREATED", actorId, null, "DRAFT", "Campaign authored with primary creative");

        return new AdCampaignDto(
                campaignUuid.toString(),
                advertiserUuid != null ? advertiserUuid.toString() : null,
                brandId,
                brandName,
                campaign.getName(),
                campaign.getTotalBudgetPaise(),
                campaign.getSpentPaise(),
                campaign.getCpmPaise(),
                campaign.getStartAt().toString(),
                campaign.getEndAt().toString(),
                campaign.getStatus(),
                campaign.getObjective(),
                campaign.getBriefSummary(),
                campaign.getDailyCapPaise(),
                campaign.getFreqCapPerDay(),
                campaign.getTargeting(),
                List.of(toCreativeDto(creative, brandName))
        );
    }

    @Transactional
    public void submitCampaign(String campaignId, Long actorId) {
        AdCampaignEntity campaign = requireCampaign(campaignId);
        String previous = campaign.getStatus();
        campaign.setStatus("IN_REVIEW");
        campaign.setUpdatedBy(actorId != null ? actorId : 0L);
        campaignRepository.save(campaign);
        recordAudit(campaign.getCampaignId(), "SUBMITTED_FOR_REVIEW", actorId, previous, "IN_REVIEW", null);
    }

    @Transactional
    public void approveCampaign(String campaignId, Long actorId) {
        AdCampaignEntity campaign = requireCampaign(campaignId);
        String previous = campaign.getStatus();
        campaign.setStatus("ACTIVE");
        campaign.setUpdatedBy(actorId != null ? actorId : 0L);
        campaignRepository.save(campaign);
        pacingRedisService.unhaltCampaign(campaign.getCampaignId().toString());
        recordAudit(campaign.getCampaignId(), "APPROVED_AND_ACTIVATED", actorId, previous, "ACTIVE", null);
    }

    @Transactional
    public void returnForChanges(String campaignId, String reason, Long actorId) {
        if (reason == null || reason.isBlank()) {
            throw new InvalidInputException("A reason is required when returning a campaign for changes.");
        }
        AdCampaignEntity campaign = requireCampaign(campaignId);
        String previous = campaign.getStatus();
        campaign.setStatus("DRAFT");
        campaign.setUpdatedBy(actorId != null ? actorId : 0L);
        campaignRepository.save(campaign);
        recordAudit(campaign.getCampaignId(), "RETURNED_FOR_CHANGES", actorId, previous, "DRAFT", reason.trim());
    }

    @Transactional(readOnly = true)
    public CampaignReportDto getCampaignReport(String campaignId) {
        AdCampaignEntity campaign = requireCampaign(campaignId);
        UUID uuid = campaign.getCampaignId();

        List<AdImpressionEntity> impressions = impressionRepository.findByCampaignId(uuid);
        List<AdClickEntity> clicks = clickRepository.findByCampaignId(uuid);
        List<AdCampaignLeadEntity> leads = leadRepository.findByCampaignIdOrderByCreatedAtDesc(uuid);
        List<AdCampaignActivationEntity> activations = activationRepository.findByCampaignIdOrderByStartsAtAsc(uuid);
        List<VoucherClaimEntity> claims = voucherClaimRepository.findByCid(uuid.toString());
        Set<String> claimVids = claims.stream().map(VoucherClaimEntity::getVid).collect(Collectors.toSet());
        long redemptions = claimVids.isEmpty() ? 0L : voucherRedemptionRepository.findAllById(claimVids).size();

        long totalImpressions = impressions.size();
        long viewable = impressions.stream().filter(AdImpressionEntity::isViewable).count();
        long uniqueReach = impressions.stream().map(AdImpressionEntity::getUserId).distinct().count();
        long totalClicks = clicks.size();
        double ctr = totalImpressions > 0 ? (double) totalClicks * 100.0 / totalImpressions : 0.0;
        double avgFreq = uniqueReach > 0 ? (double) totalImpressions / uniqueReach : 0.0;
        long totalAttendance = activations.stream()
                .mapToLong(a -> a.getActualAttendance() != null ? a.getActualAttendance() : 0)
                .sum();

        Map<UUID, AdImpressionEntity> impressionById = impressions.stream()
                .collect(Collectors.toMap(AdImpressionEntity::getImpressionId, i -> i, (a, b) -> a));

        Map<String, List<AdImpressionEntity>> grouped = impressions.stream()
                .collect(Collectors.groupingBy(i -> i.getPlacementId() + "::" + i.getSocietyId()));

        List<CampaignBreakdownDto> breakdowns = new ArrayList<>();
        for (Map.Entry<String, List<AdImpressionEntity>> entry : grouped.entrySet()) {
            String[] parts = entry.getKey().split("::", 2);
            String placementId = parts[0];
            String communityId = parts.length > 1 ? parts[1] : "unknown";
            List<AdImpressionEntity> groupImps = entry.getValue();
            Set<UUID> groupImpIds = groupImps.stream().map(AdImpressionEntity::getImpressionId).collect(Collectors.toSet());
            long groupClicks = clicks.stream().filter(c -> groupImpIds.contains(c.getImpressionId())).count();
            long groupLeads = leads.stream()
                    .filter(l -> l.getImpressionId() != null && groupImpIds.contains(l.getImpressionId()))
                    .count();
            long groupClaims = claims.stream().filter(c -> communityId.equals(c.getSid())).count();
            long groupSpend = groupImps.stream().mapToLong(AdImpressionEntity::getCostPaise).sum();
            breakdowns.add(new CampaignBreakdownDto(
                    placementId,
                    communityId,
                    groupImps.size(),
                    groupImps.stream().map(AdImpressionEntity::getUserId).distinct().count(),
                    groupImps.stream().filter(AdImpressionEntity::isViewable).count(),
                    groupClicks,
                    groupLeads,
                    groupClaims,
                    0L,
                    groupSpend
            ));
        }

        // unused lookup retained for potential future enrichment
        assert impressionById != null;

        return new CampaignReportDto(
                uuid.toString(),
                totalImpressions,
                uniqueReach,
                totalClicks,
                claims.size(),
                redemptions,
                campaign.getSpentPaise(),
                Math.round(ctr * 100.0) / 100.0,
                viewable,
                Math.round(avgFreq * 100.0) / 100.0,
                leads.size(),
                activations.size(),
                totalAttendance,
                breakdowns
        );
    }

    @Transactional(readOnly = true)
    public List<CampaignAuditEntryDto> getCampaignAudit(String campaignId) {
        AdCampaignEntity campaign = requireCampaign(campaignId);
        return auditRepository.findByCampaignIdOrderByOccurredAtDesc(campaign.getCampaignId())
                .stream()
                .map(a -> new CampaignAuditEntryDto(
                        a.getAction(),
                        a.getActorId(),
                        a.getPreviousStatus(),
                        a.getNewStatus(),
                        a.getDetail(),
                        a.getOccurredAt().toString()))
                .toList();
    }

    @Transactional
    public AdvertiserDto createAdvertiser(CreateAdvertiserRequest req) {
        if (req == null || req.companyName() == null || req.companyName().isBlank()
                || req.brandName() == null || req.brandName().isBlank()
                || req.contactName() == null || req.contactName().isBlank()
                || req.contactEmail() == null || req.contactEmail().isBlank()) {
            throw new InvalidInputException("companyName, brandName, contactName and contactEmail are required.");
        }
        AdAdvertiserEntity entity = new AdAdvertiserEntity();
        entity.setAdvertiserId(UUID.randomUUID());
        entity.setCompanyName(req.companyName().trim());
        entity.setBrandName(req.brandName().trim());
        entity.setContactName(req.contactName().trim());
        entity.setContactEmail(req.contactEmail().trim());
        entity.setContactPhone(req.contactPhone() != null ? req.contactPhone().trim() : "");
        entity.setWebsiteUrl(req.websiteUrl());
        entity.setBusinessCategory(req.businessCategory());
        entity.setNotes(req.notes());
        entity.setStatus("PROSPECT");
        entity.setCreatedAt(Instant.now());
        return toAdvertiserDto(advertiserRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<AdvertiserDto> listAdvertisers() {
        return advertiserRepository.findAllByOrderByCreatedAtDesc()
                .stream()
                .map(this::toAdvertiserDto)
                .toList();
    }

    @Transactional
    public AdvertiserDto updateAdvertiserStatus(String advertiserId, String status, String notes) {
        UUID uuid = parseRequiredUuid(advertiserId, "advertiserId");
        AdAdvertiserEntity entity = advertiserRepository.findByAdvertiserId(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("Advertiser", advertiserId));
        if (status != null && !status.isBlank()) {
            entity.setStatus(status.trim().toUpperCase(Locale.ROOT));
        }
        if (notes != null) {
            entity.setNotes(notes);
        }
        return toAdvertiserDto(advertiserRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<CommunityInventoryDto> listCommunityInventory(String placementId, Long scopedCommunityId) {
        String effectivePlacement = (placementId == null || placementId.isBlank()) ? "community_feed" : placementId.trim();
        return inventoryRepository.findByPlacementIdOrderByCommunityIdAsc(effectivePlacement)
                .stream()
                .filter(inv -> scopedCommunityId == null || scopedCommunityId.equals(inv.getCommunityId()))
                .map(this::toInventoryDto)
                .toList();
    }

    @Transactional
    public CommunityInventoryDto requestCommunityPlacement(Long communityId, CommunityInventoryRequest req) {
        if (communityId == null) {
            throw new InvalidInputException("communityId could not be resolved for the active user.");
        }
        String placementId = (req != null && req.placementId() != null && !req.placementId().isBlank())
                ? req.placementId().trim()
                : "community_feed";
        AdCommunityInventoryEntity entity = inventoryRepository
                .findByCommunityIdAndPlacementId(communityId, placementId)
                .orElseGet(() -> {
                    AdCommunityInventoryEntity created = new AdCommunityInventoryEntity();
                    created.setCommunityId(communityId);
                    created.setPlacementId(placementId);
                    return created;
                });
        entity.setParticipationStatus("PENDING");
        entity.setAvailableFrom(req != null && req.availableFrom() != null && !req.availableFrom().isBlank()
                ? parseInstantOrNow(req.availableFrom()) : null);
        entity.setAvailableUntil(req != null && req.availableUntil() != null && !req.availableUntil().isBlank()
                ? parseInstantOrNow(req.availableUntil()) : null);
        entity.setUpdatedAt(Instant.now());
        return toInventoryDto(inventoryRepository.save(entity));
    }

    @Transactional
    public CommunityInventoryDto decideCommunityPlacement(
            Long communityId, String placementId, CommunityInventoryDecisionRequest req) {
        AdCommunityInventoryEntity entity = inventoryRepository
                .findByCommunityIdAndPlacementId(communityId, placementId)
                .orElseGet(() -> {
                    AdCommunityInventoryEntity created = new AdCommunityInventoryEntity();
                    created.setCommunityId(communityId);
                    created.setPlacementId(placementId);
                    return created;
                });
        if (req != null && req.status() != null && !req.status().isBlank()) {
            entity.setParticipationStatus(req.status().trim().toUpperCase(Locale.ROOT));
        }
        if (req != null && req.minimumCpmPaise() != null) {
            entity.setMinimumCpmPaise(req.minimumCpmPaise());
        }
        entity.setUpdatedAt(Instant.now());
        return toInventoryDto(inventoryRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<CampaignLeadDto> listCampaignLeads(String campaignId) {
        AdCampaignEntity campaign = requireCampaign(campaignId);
        return leadRepository.findByCampaignIdOrderByCreatedAtDesc(campaign.getCampaignId())
                .stream()
                .map(this::toLeadDto)
                .toList();
    }

    @Transactional
    public CampaignLeadDto submitLead(String campaignId, AppUser resident, SubmitLeadRequest req) {
        AdCampaignEntity campaign = requireCampaign(campaignId);
        if (req == null || !Boolean.TRUE.equals(req.consentToContact())) {
            throw new InvalidInputException("Explicit resident consentToContact is required to submit a lead.");
        }
        if (resident.getCommunity() == null) {
            throw new InvalidInputException("Resident must belong to a community.");
        }
        AdCampaignLeadEntity lead = new AdCampaignLeadEntity();
        lead.setLeadId(UUID.randomUUID());
        lead.setCampaignId(campaign.getCampaignId());
        lead.setImpressionId(parseOptionalUuid(req.impressionId(), "impressionId"));
        lead.setResidentId(resident.getId());
        lead.setCommunityId(resident.getCommunity().getId());
        lead.setConsentToContact(true);
        lead.setNote(req.note());
        lead.setStatus("NEW");
        lead.setCreatedAt(Instant.now());
        return toLeadDto(leadRepository.save(lead));
    }

    @Transactional
    public CampaignLeadDto updateLeadStatus(String leadId, String status) {
        UUID uuid = parseRequiredUuid(leadId, "leadId");
        AdCampaignLeadEntity lead = leadRepository.findByLeadId(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("CampaignLead", leadId));
        if (status == null || status.isBlank()) {
            throw new InvalidInputException("Lead status is required.");
        }
        lead.setStatus(status.trim().toUpperCase(Locale.ROOT));
        return toLeadDto(leadRepository.save(lead));
    }

    @Transactional
    public CampaignActivationDto createActivation(String campaignId, CreateActivationRequest req, Long actorId) {
        AdCampaignEntity campaign = requireCampaign(campaignId);
        if (req == null || req.communityId() == null || req.title() == null || req.title().isBlank()) {
            throw new InvalidInputException("communityId and title are required to schedule an activation.");
        }
        AdCampaignActivationEntity entity = new AdCampaignActivationEntity();
        entity.setActivationId(UUID.randomUUID());
        entity.setCampaignId(campaign.getCampaignId());
        entity.setCommunityId(req.communityId());
        entity.setActivationType(req.activationType() != null && !req.activationType().isBlank()
                ? req.activationType().trim() : "SAMPLING");
        entity.setTitle(req.title().trim());
        entity.setStartsAt(parseInstantOrNow(req.startsAt()));
        entity.setEndsAt(req.endsAt() != null && !req.endsAt().isBlank()
                ? parseInstantOrNow(req.endsAt())
                : entity.getStartsAt().plusSeconds(3600L));
        entity.setExpectedAttendance(req.expectedAttendance());
        entity.setStatus("SCHEDULED");
        entity.setOperationalNotes(req.operationalNotes());
        entity.setCreatedAt(Instant.now());
        AdCampaignActivationEntity saved = activationRepository.save(entity);
        recordAudit(campaign.getCampaignId(), "ACTIVATION_SCHEDULED", actorId, null, saved.getStatus(), saved.getTitle());
        return toActivationDto(saved);
    }

    @Transactional(readOnly = true)
    public List<CampaignActivationDto> listActivations(String campaignId) {
        AdCampaignEntity campaign = requireCampaign(campaignId);
        return activationRepository.findByCampaignIdOrderByStartsAtAsc(campaign.getCampaignId())
                .stream()
                .map(this::toActivationDto)
                .toList();
    }

    @Transactional
    public CampaignActivationDto updateActivation(String activationId, UpdateActivationRequest req) {
        UUID uuid = parseRequiredUuid(activationId, "activationId");
        AdCampaignActivationEntity entity = activationRepository.findByActivationId(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("CampaignActivation", activationId));
        if (req.status() != null && !req.status().isBlank()) {
            entity.setStatus(req.status().trim().toUpperCase(Locale.ROOT));
        }
        if (req.actualAttendance() != null) {
            entity.setActualAttendance(req.actualAttendance());
        }
        if (req.operationalNotes() != null) {
            entity.setOperationalNotes(req.operationalNotes());
        }
        return toActivationDto(activationRepository.save(entity));
    }

    private AdCampaignEntity requireCampaign(String campaignId) {
        UUID uuid = parseRequiredUuid(campaignId, "campaignId");
        return campaignRepository.findByCampaignIdAndDeletedFalse(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("AdCampaign", campaignId));
    }

    private void recordAudit(UUID campaignId, String action, Long actorId,
                             String previousStatus, String newStatus, String detail) {
        AdCampaignAuditEntity audit = new AdCampaignAuditEntity();
        audit.setCampaignId(campaignId);
        audit.setAction(action);
        audit.setActorId(actorId);
        audit.setPreviousStatus(previousStatus);
        audit.setNewStatus(newStatus);
        audit.setDetail(detail);
        audit.setOccurredAt(Instant.now());
        auditRepository.save(audit);
    }

    private AdPlacementDto toPlacementDto(AdPlacementEntity p) {
        List<String> types = Arrays.stream(p.getSupportedCreativeTypes().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        return new AdPlacementDto(
                p.getPlacementId(),
                p.getName(),
                p.getChannel(),
                types,
                p.getDescription(),
                p.getWidthPx(),
                p.getHeightPx(),
                p.getMinimumCpmPaise(),
                p.isResidentActionSafe()
        );
    }

    private AdCreativeDto toCreativeDto(AdCreativeEntity c, String brandName) {
        return new AdCreativeDto(
                c.getCreativeId().toString(),
                c.getCampaignId().toString(),
                c.getCreativeType(),
                c.getAssetUrl(),
                c.getCtaUrl(),
                c.getCtaText(),
                c.getWeight(),
                c.getWidthPx(),
                c.getHeightPx(),
                brandName,
                c.getBrandLogoUrl(),
                c.getHeadline(),
                c.getBodyText()
        );
    }

    private AdvertiserDto toAdvertiserDto(AdAdvertiserEntity a) {
        return new AdvertiserDto(
                a.getAdvertiserId().toString(),
                a.getCompanyName(),
                a.getBrandName(),
                a.getContactName(),
                a.getContactEmail(),
                a.getContactPhone(),
                a.getWebsiteUrl(),
                a.getBusinessCategory(),
                a.getStatus(),
                a.getNotes(),
                a.getCreatedAt().toString()
        );
    }

    private CommunityInventoryDto toInventoryDto(AdCommunityInventoryEntity inv) {
        return new CommunityInventoryDto(
                inv.getCommunityId(),
                inv.getPlacementId(),
                inv.getParticipationStatus(),
                inv.getMinimumCpmPaise(),
                inv.getAvailableFrom() != null ? inv.getAvailableFrom().toString() : null,
                inv.getAvailableUntil() != null ? inv.getAvailableUntil().toString() : null
        );
    }

    private CampaignLeadDto toLeadDto(AdCampaignLeadEntity l) {
        return new CampaignLeadDto(
                l.getLeadId().toString(),
                l.getCampaignId().toString(),
                l.getResidentId(),
                l.getCommunityId(),
                l.getStatus(),
                l.getCreatedAt().toString()
        );
    }

    private CampaignActivationDto toActivationDto(AdCampaignActivationEntity a) {
        return new CampaignActivationDto(
                a.getActivationId().toString(),
                a.getCampaignId().toString(),
                a.getCommunityId(),
                a.getActivationType(),
                a.getTitle(),
                a.getStartsAt().toString(),
                a.getEndsAt().toString(),
                a.getExpectedAttendance(),
                a.getActualAttendance(),
                a.getStatus(),
                a.getOperationalNotes()
        );
    }

    private UUID parseRequiredUuid(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidInputException(field + " is required.");
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("Invalid UUID for " + field + ": " + raw);
        }
    }

    private UUID parseOptionalUuid(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parseRequiredUuid(raw, field);
    }

    private Instant parseInstantOrNow(String iso) {
        if (iso == null || iso.isBlank()) {
            return Instant.now();
        }
        try {
            return Instant.parse(iso.trim());
        } catch (Exception ignored) {
            return Instant.now();
        }
    }
}
