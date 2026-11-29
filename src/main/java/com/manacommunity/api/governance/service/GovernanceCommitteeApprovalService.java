package com.manacommunity.api.governance.service;

import com.manacommunity.api.governance.entity.CommunityBylawConfig;
import com.manacommunity.api.governance.entity.GovernanceCommitteeApproval;
import com.manacommunity.api.governance.entity.GovernanceCommitteeSignoff;
import com.manacommunity.api.governance.repository.GovernanceCommitteeApprovalRepository;
import com.manacommunity.api.governance.repository.GovernanceCommitteeSignoffRepository;
import com.manacommunity.api.platform.audit.AuditJournalService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Multi-member management committee (MC) approval workflow with configurable quorum thresholds
 * derived from community bylaws and immutable audit logging on request and sign-off.
 */
@Service
@RequiredArgsConstructor
public class GovernanceCommitteeApprovalService {

    private final GovernanceCommitteeApprovalRepository approvalRepo;
    private final GovernanceCommitteeSignoffRepository signoffRepo;

    @Autowired(required = false)
    private CommunityBylawService bylawService;

    @Autowired(required = false)
    private AuditJournalService auditJournalService;

    public void setBylawService(CommunityBylawService bylawService) {
        this.bylawService = bylawService;
    }

    public void setAuditJournalService(AuditJournalService auditJournalService) {
        this.auditJournalService = auditJournalService;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listApprovals(Long communityId, String status) {
        List<GovernanceCommitteeApproval> items = (status != null && !status.isBlank())
                ? approvalRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, status)
                : approvalRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        return items.stream().map(a -> {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("approval", a);
            dto.put("signoffs", signoffRepo.findByApprovalIdOrderBySignedAtAsc(a.getId()));
            return dto;
        }).toList();
    }

    @Transactional
    public GovernanceCommitteeApproval createApproval(GovernanceCommitteeApproval req) {
        CommunityBylawConfig bylaws = (bylawService != null && req.getCommunityId() != null)
                ? bylawService.getEffectiveConfig(req.getCommunityId())
                : null;
        if (req.getRequiredApprovals() == null || req.getRequiredApprovals() <= 0) {
            req.setRequiredApprovals(bylaws != null && bylaws.getCommitteeMinApprovals() != null
                    ? bylaws.getCommitteeMinApprovals()
                    : 3);
        }
        req.setApprovalsCount(0);
        req.setRejectionsCount(0);
        req.setStatus("PENDING");
        req.setDecidedAt(null);
        GovernanceCommitteeApproval saved = approvalRepo.save(req);

        if (auditJournalService != null) {
            auditJournalService.recordBusiness(
                    "COMMITTEE_APPROVAL_REQUESTED",
                    "GovernanceCommitteeApproval",
                    String.valueOf(saved.getId()),
                    saved.getCommunityId(),
                    Map.of(
                            "requestType", saved.getRequestType(),
                            "title", saved.getTitle(),
                            "requiredApprovals", saved.getRequiredApprovals(),
                            "requestedBy", saved.getRequestedBy()));
        }
        return saved;
    }

    @Transactional
    public Map<String, Object> signoff(Long approvalId, Long memberUserId, String decision, String remarks) {
        GovernanceCommitteeApproval approval = approvalRepo.findById(approvalId)
                .orElseThrow(() -> new IllegalArgumentException("Approval request not found: " + approvalId));

        if (!"PENDING".equals(approval.getStatus())) {
            throw new IllegalStateException("Approval request is already finalized as " + approval.getStatus());
        }
        if (signoffRepo.existsByApprovalIdAndMemberUserId(approvalId, memberUserId)) {
            throw new IllegalStateException("Committee member has already signed off on this request");
        }

        String normalized = decision != null ? decision.trim().toUpperCase() : "APPROVE";
        if (!"APPROVE".equals(normalized) && !"REJECT".equals(normalized)) {
            throw new IllegalArgumentException("Decision must be APPROVE or REJECT");
        }

        GovernanceCommitteeSignoff signoff = signoffRepo.save(GovernanceCommitteeSignoff.builder()
                .approvalId(approvalId)
                .memberUserId(memberUserId)
                .decision(normalized)
                .remarks(remarks)
                .build());

        if ("APPROVE".equals(normalized)) {
            approval.setApprovalsCount(approval.getApprovalsCount() + 1);
            if (approval.getApprovalsCount() >= approval.getRequiredApprovals()) {
                approval.setStatus("APPROVED");
                approval.setDecidedAt(OffsetDateTime.now());
            }
        } else {
            approval.setRejectionsCount(approval.getRejectionsCount() + 1);
            if (approval.getRejectionsCount() >= approval.getRequiredApprovals()) {
                approval.setStatus("REJECTED");
                approval.setDecidedAt(OffsetDateTime.now());
            }
        }
        GovernanceCommitteeApproval updated = approvalRepo.save(approval);

        if (auditJournalService != null) {
            auditJournalService.recordBusiness(
                    "COMMITTEE_APPROVAL_SIGNOFF",
                    "GovernanceCommitteeApproval",
                    String.valueOf(approvalId),
                    updated.getCommunityId(),
                    Map.of(
                            "memberUserId", memberUserId,
                            "decision", normalized,
                            "resultingStatus", updated.getStatus(),
                            "approvalsCount", updated.getApprovalsCount(),
                            "rejectionsCount", updated.getRejectionsCount()));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("approval", updated);
        result.put("signoff", signoff);
        result.put("signoffs", signoffRepo.findByApprovalIdOrderBySignedAtAsc(approvalId));
        return result;
    }
}
