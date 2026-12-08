package com.manacommunity.api.adtech.dto;

import java.util.List;
import java.util.Map;

public final class AdTechDtos {

    private AdTechDtos() {}

    public record CampaignTargetingDto(
            List<String> cities,
            List<String> flatTypes,
            List<String> segments,
            List<String> societyIds,
            List<String> placements
    ) {
        public CampaignTargetingDto(List<String> cities, List<String> flatTypes, List<String> segments, List<String> societyIds) {
            this(cities, flatTypes, segments, societyIds, List.of());
        }
    }

    public record AdCreativeDto(
            String creativeId,
            String campaignId,
            String type,
            String assetUrl,
            String ctaUrl,
            String ctaText,
            int weight,
            Integer widthPx,
            Integer heightPx,
            String brandName,
            String brandLogoUrl,
            String headline,
            String bodyText
    ) {}

    public record AdCampaignDto(
            String campaignId,
            String advertiserId,
            String brandId,
            String brandName,
            String name,
            long totalBudgetPaise,
            long spentPaise,
            long cpmPaise,
            String startAt,
            String endAt,
            String status,
            String objective,
            String briefSummary,
            Long dailyCapPaise,
            int freqCapPerDay,
            CampaignTargetingDto targeting,
            List<AdCreativeDto> creatives
    ) {
        public AdCampaignDto(
                String campaignId, String brandId, String brandName, String name,
                long totalBudgetPaise, long spentPaise, long cpmPaise,
                String startAt, String endAt, String status, Long dailyCapPaise,
                int freqCapPerDay, CampaignTargetingDto targeting, List<AdCreativeDto> creatives) {
            this(campaignId, null, brandId, brandName, name, totalBudgetPaise, spentPaise, cpmPaise,
                    startAt, endAt, status, "AWARENESS", null, dailyCapPaise, freqCapPerDay, targeting, creatives);
        }
    }

    public record AdRequestDto(
            String userId,
            String societyId,
            String city,
            String flatType,
            String placementId,
            Map<String, Object> appContext
    ) {}

    public record AdResponseDto(
            String impressionId,
            String campaignId,
            String objective,
            AdCreativeDto creative,
            String impressionTrackUrl,
            String clickTrackUrl,
            int freqCapRemaining,
            Long budgetPacingDelayMs
    ) {
        public AdResponseDto(String impressionId, String campaignId, AdCreativeDto creative,
                             String impressionTrackUrl, String clickTrackUrl,
                             int freqCapRemaining, Long budgetPacingDelayMs) {
            this(impressionId, campaignId, "AWARENESS", creative, impressionTrackUrl, clickTrackUrl, freqCapRemaining, budgetPacingDelayMs);
        }
    }

    public record ImpressionEventDto(
            String impressionId,
            String campaignId,
            String userId,
            String societyId,
            String placementId,
            String firedAt,
            Boolean viewable
    ) {
        public ImpressionEventDto(String impressionId, String campaignId, String userId,
                                  String societyId, String placementId, String firedAt) {
            this(impressionId, campaignId, userId, societyId, placementId, firedAt, Boolean.TRUE);
        }
    }

    public record ClickEventDto(
            String impressionId,
            String campaignId
    ) {}

    public record BudgetPacingStateDto(
            String campaignId,
            long totalBudgetPaise,
            long spentPaise,
            long remainingPaise,
            double utilizationPct,
            boolean isHalted,
            String lastUpdatedAt
    ) {}

    public record AdPlacementDto(
            String placementId,
            String name,
            String channel,
            List<String> supportedCreativeTypes,
            String description,
            int widthPx,
            int heightPx,
            long minimumCpmPaise,
            boolean residentActionSafe
    ) {}

    public record CreateCampaignCreativeDto(
            String type,
            String assetUrl,
            String ctaUrl,
            String ctaText,
            String headline,
            String bodyText,
            String brandLogoUrl,
            int weight,
            Integer widthPx,
            Integer heightPx
    ) {}

    public record CreateCampaignRequest(
            String advertiserId,
            String name,
            long totalBudgetPaise,
            long cpmPaise,
            Long dailyCapPaise,
            int freqCapPerDay,
            String startAt,
            String endAt,
            String objective,
            String briefSummary,
            CampaignTargetingDto targeting,
            CreateCampaignCreativeDto creative
    ) {}

    public record ReturnForChangesRequest(String reason) {}

    public record CampaignBreakdownDto(
            String placementId,
            String communityId,
            long impressions,
            long uniqueReach,
            long viewableImpressions,
            long clicks,
            long leads,
            long voucherClaims,
            long voucherRedemptions,
            long spentPaise
    ) {}

    public record CampaignReportDto(
            String campaignId,
            long impressions,
            long uniqueReach,
            long clicks,
            long voucherClaims,
            long voucherRedemptions,
            long spentPaise,
            double clickThroughRate,
            long viewableImpressions,
            double averageFrequency,
            long leads,
            long offlineActivations,
            long activationAttendance,
            List<CampaignBreakdownDto> breakdowns
    ) {}

    public record CreateAdvertiserRequest(
            String companyName,
            String brandName,
            String contactName,
            String contactEmail,
            String contactPhone,
            String websiteUrl,
            String businessCategory,
            String notes
    ) {}

    public record AdvertiserStatusUpdateRequest(String status, String notes) {}

    public record AdvertiserDto(
            String advertiserId,
            String companyName,
            String brandName,
            String contactName,
            String contactEmail,
            String contactPhone,
            String websiteUrl,
            String businessCategory,
            String status,
            String notes,
            String createdAt
    ) {}

    public record CommunityInventoryDto(
            Long communityId,
            String placementId,
            String participationStatus,
            Long minimumCpmPaise,
            String availableFrom,
            String availableUntil
    ) {}

    public record CommunityInventoryRequest(
            String placementId,
            String availableFrom,
            String availableUntil
    ) {}

    public record CommunityInventoryDecisionRequest(
            String status,
            Long minimumCpmPaise
    ) {}

    public record CampaignAuditEntryDto(
            String action,
            Long actorId,
            String previousStatus,
            String newStatus,
            String detail,
            String occurredAt
    ) {}

    public record SubmitLeadRequest(
            String impressionId,
            Boolean consentToContact,
            String note
    ) {}

    public record UpdateLeadStatusRequest(String status) {}

    public record CampaignLeadDto(
            String leadId,
            String campaignId,
            Long residentId,
            Long communityId,
            String status,
            String createdAt
    ) {}

    public record CreateActivationRequest(
            Long communityId,
            String activationType,
            String title,
            String startsAt,
            String endsAt,
            Integer expectedAttendance,
            String operationalNotes
    ) {}

    public record UpdateActivationRequest(
            String status,
            Integer actualAttendance,
            String operationalNotes
    ) {}

    public record CampaignActivationDto(
            String activationId,
            String campaignId,
            Long communityId,
            String activationType,
            String title,
            String startsAt,
            String endsAt,
            Integer expectedAttendance,
            Integer actualAttendance,
            String status,
            String operationalNotes
    ) {}
}
