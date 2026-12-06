package com.manacommunity.api.governance.service;

import com.manacommunity.api.governance.entity.CommunityBylawConfig;
import com.manacommunity.api.governance.repository.CommunityBylawConfigRepository;
import com.manacommunity.api.platform.audit.AuditJournalService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Manages community-specific governance bylaws and configurable voting/quorum/approval defaults.
 * All mutations increment the bylaw version and emit an immutable audit journal entry.
 */
@Service
@RequiredArgsConstructor
public class CommunityBylawService {

    private final CommunityBylawConfigRepository bylawRepo;

    @Autowired(required = false)
    private AuditJournalService auditJournalService;

    public void setAuditJournalService(AuditJournalService auditJournalService) {
        this.auditJournalService = auditJournalService;
    }

    /**
     * Returns persisted bylaws for a community or creates default rules on first read.
     */
    @Transactional
    public CommunityBylawConfig getOrCreateDefault(Long communityId) {
        return bylawRepo.findByCommunityId(communityId)
                .orElseGet(() -> bylawRepo.save(defaultConfigFor(communityId)));
    }

    /**
     * Non-mutating lookup returning either the stored bylaw config or in-memory defaults.
     */
    @Transactional(readOnly = true)
    public CommunityBylawConfig getEffectiveConfig(Long communityId) {
        if (communityId == null) {
            return defaultConfigFor(0L);
        }
        return bylawRepo.findByCommunityId(communityId)
                .orElseGet(() -> defaultConfigFor(communityId));
    }

    /**
     * Updates configurable bylaw parameters for a community, bumps version, and records an audit event.
     */
    @Transactional
    public CommunityBylawConfig updateBylaws(Long communityId, Long actorUserId, CommunityBylawConfig patch) {
        CommunityBylawConfig existing = bylawRepo.findByCommunityId(communityId)
                .orElseGet(() -> defaultConfigFor(communityId));

        if (patch.getDefaultQuorumPct() != null) existing.setDefaultQuorumPct(patch.getDefaultQuorumPct());
        if (patch.getAgmNoticeDaysPrior() != null) existing.setAgmNoticeDaysPrior(patch.getAgmNoticeDaysPrior());
        if (patch.getDefaulterCutoffDays() != null) existing.setDefaulterCutoffDays(patch.getDefaulterCutoffDays());
        if (patch.getAmenityBlockOverdueDays() != null) {
            existing.setAmenityBlockOverdueDays(Math.max(0, patch.getAmenityBlockOverdueDays()));
        }
        if (patch.getHelpdeskBlockOverdueDays() != null) {
            existing.setHelpdeskBlockOverdueDays(Math.max(0, patch.getHelpdeskBlockOverdueDays()));
        }
        if (patch.getMaxProxiesPerHolder() != null) existing.setMaxProxiesPerHolder(patch.getMaxProxiesPerHolder());
        if (patch.getDefaultVotingMode() != null && !patch.getDefaultVotingMode().isBlank()) {
            existing.setDefaultVotingMode(patch.getDefaultVotingMode());
        }
        if (patch.getOwnersOnlyVoting() != null) existing.setOwnersOnlyVoting(patch.getOwnersOnlyVoting());
        if (patch.getSimpleMajorityPct() != null) existing.setSimpleMajorityPct(patch.getSimpleMajorityPct());
        if (patch.getSpecialResolutionPct() != null) existing.setSpecialResolutionPct(patch.getSpecialResolutionPct());
        if (patch.getCommitteeApprovalRequiredAbove() != null) {
            existing.setCommitteeApprovalRequiredAbove(patch.getCommitteeApprovalRequiredAbove());
        }
        if (patch.getCommitteeMinApprovals() != null) existing.setCommitteeMinApprovals(patch.getCommitteeMinApprovals());
        if (patch.getSecretBallotRequiredForElections() != null) {
            existing.setSecretBallotRequiredForElections(patch.getSecretBallotRequiredForElections());
        }
        if (patch.getNominationWindowDays() != null) existing.setNominationWindowDays(patch.getNominationWindowDays());
        if (patch.getVotingWindowDays() != null) existing.setVotingWindowDays(patch.getVotingWindowDays());
        if (patch.getQuietHoursStart() != null) existing.setQuietHoursStart(patch.getQuietHoursStart());
        if (patch.getQuietHoursEnd() != null) existing.setQuietHoursEnd(patch.getQuietHoursEnd());
        if (patch.getPetRules() != null) existing.setPetRules(patch.getPetRules());
        if (patch.getRenovationRules() != null) existing.setRenovationRules(patch.getRenovationRules());
        if (patch.getParkingRules() != null) existing.setParkingRules(patch.getParkingRules());
        if (patch.getCustomRulesJson() != null) existing.setCustomRulesJson(patch.getCustomRulesJson());

        existing.setVersion((existing.getVersion() != null ? existing.getVersion() : 1) + 1);
        existing.setUpdatedBy(actorUserId);

        CommunityBylawConfig saved = bylawRepo.save(existing);
        recordAudit("BYLAW_UPDATED", saved.getId(), communityId, Map.of(
                "version", saved.getVersion(),
                "defaultQuorumPct", saved.getDefaultQuorumPct(),
                "defaultVotingMode", saved.getDefaultVotingMode(),
                "defaulterCutoffDays", saved.getDefaulterCutoffDays(),
                "maxProxiesPerHolder", saved.getMaxProxiesPerHolder(),
                "updatedBy", actorUserId != null ? actorUserId : 0L
        ));
        return saved;
    }

    private CommunityBylawConfig defaultConfigFor(Long communityId) {
        return CommunityBylawConfig.builder()
                .communityId(communityId)
                .defaultQuorumPct(new BigDecimal("25.00"))
                .agmNoticeDaysPrior(14)
                .defaulterCutoffDays(90)
                .maxProxiesPerHolder(2)
                .defaultVotingMode(VotingEligibilityService.MODE_ONE_FLAT_ONE_VOTE)
                .ownersOnlyVoting(true)
                .simpleMajorityPct(new BigDecimal("50.00"))
                .specialResolutionPct(new BigDecimal("66.67"))
                .committeeApprovalRequiredAbove(new BigDecimal("50000.00"))
                .committeeMinApprovals(3)
                .secretBallotRequiredForElections(true)
                .nominationWindowDays(7)
                .votingWindowDays(3)
                .quietHoursStart("22:00")
                .quietHoursEnd("07:00")
                .petRules("Pets must be leashed in common areas; owners clean up immediately.")
                .renovationRules("Structural changes require prior MC NOC; noisy work permitted 09:00-18:00 Mon-Sat.")
                .parkingRules("1 designated slot per flat; guest parking limited to 12 hours.")
                .version(1)
                .build();
    }

    private void recordAudit(String action, Long entityId, Long communityId, Map<String, Object> details) {
        if (auditJournalService != null) {
            auditJournalService.recordBusiness(
                    action, "CommunityBylawConfig", entityId != null ? entityId.toString() : "0",
                    communityId, new LinkedHashMap<>(details));
        }
    }
}
