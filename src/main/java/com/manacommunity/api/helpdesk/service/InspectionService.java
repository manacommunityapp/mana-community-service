package com.manacommunity.api.helpdesk.service;

import com.manacommunity.api.helpdesk.entity.*;
import com.manacommunity.api.helpdesk.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class InspectionService {

    private static final long QR_TOKEN_TTL_HOURS = 72;

    private final ChecklistTemplateRepository templateRepository;
    private final InspectionChecklistRepository checklistRepository;
    private final QrInspectionTokenRepository tokenRepository;
    private final AssetRepository assetRepository;

    // ---- Template management ---- //

    @Transactional
    public ChecklistTemplate saveTemplate(ChecklistTemplate template) {
        return templateRepository.save(template);
    }

    public List<ChecklistTemplate> listTemplates(Long communityId) {
        return templateRepository.findByCommunityIdAndIsActiveTrue(communityId);
    }

    // ---- QR token ---- //

    /**
     * Generates a fresh QR inspection token for the given asset.
     * The token encodes the asset and optionally pre-selects a checklist template.
     */
    @Transactional
    public QrInspectionToken generateQrToken(Long assetId, Long templateId) {
        assetRepository.findById(assetId)
                .orElseThrow(() -> new IllegalArgumentException("Asset not found: " + assetId));

        QrInspectionToken token = QrInspectionToken.builder()
                .token(UUID.randomUUID().toString().replace("-", ""))
                .assetId(assetId)
                .templateId(templateId)
                .expiresAt(LocalDateTime.now().plusHours(QR_TOKEN_TTL_HOURS))
                .build();
        return tokenRepository.save(token);
    }

    /**
     * Resolves a QR scan: validates the token, creates an InspectionChecklist, marks token used.
     * The technician then fills in responses via {@link #submitResponse}.
     */
    @Transactional
    public InspectionChecklist resolveQrScan(String rawToken, Long technicianId) {
        QrInspectionToken token = tokenRepository.findByToken(rawToken)
                .orElseThrow(() -> new IllegalArgumentException("Invalid QR token"));

        if (token.isExpired()) {
            throw new IllegalStateException("QR token has expired");
        }
        if (token.isUsed()) {
            throw new IllegalStateException("QR token has already been used");
        }

        Asset asset = assetRepository.findById(token.getAssetId())
                .orElseThrow(() -> new IllegalArgumentException("Asset not found"));

        ChecklistTemplate template = null;
        if (token.getTemplateId() != null) {
            template = templateRepository.findById(token.getTemplateId())
                    .orElse(null);
        }
        if (template == null) {
            // Fall back to any active template for this asset
            List<ChecklistTemplate> candidates = templateRepository
                    .findByCommunityIdAndAssetId(asset.getCommunityId(), asset.getId());
            if (!candidates.isEmpty()) template = candidates.get(0);
        }
        if (template == null) {
            throw new IllegalStateException("No checklist template found for asset: " + asset.getAssetTag());
        }

        InspectionChecklist checklist = InspectionChecklist.builder()
                .communityId(asset.getCommunityId())
                .template(template)
                .technicianId(technicianId)
                .status(InspectionChecklist.ChecklistStatus.IN_PROGRESS)
                .startedAt(LocalDateTime.now())
                .build();
        checklist = checklistRepository.save(checklist);

        token.setUsedAt(LocalDateTime.now());
        token.setChecklistId(checklist.getId());
        tokenRepository.save(token);

        log.info("QR scan resolved: asset={}, checklist={}, tech={}", asset.getAssetTag(), checklist.getId(), technicianId);
        return checklist;
    }

    // ---- Response submission ---- //

    @Transactional
    public ChecklistItemResponse submitResponse(Long checklistId, Long templateItemId,
                                                 String responseValue, String remarks,
                                                 String photoUrl) {
        InspectionChecklist checklist = checklistRepository.findById(checklistId)
                .orElseThrow(() -> new IllegalArgumentException("Checklist not found: " + checklistId));

        if (checklist.getStatus() == InspectionChecklist.ChecklistStatus.COMPLETED
                || checklist.getStatus() == InspectionChecklist.ChecklistStatus.FAILED) {
            throw new IllegalStateException("Checklist is already closed");
        }

        boolean passed = !"FAIL".equalsIgnoreCase(responseValue) && !"NO".equalsIgnoreCase(responseValue);

        ChecklistItemResponse response = ChecklistItemResponse.builder()
                .checklist(checklist)
                .templateItemId(templateItemId)
                .responseValue(responseValue)
                .passed(passed)
                .remarks(remarks)
                .photoUrl(photoUrl)
                .build();

        checklist.getResponses().add(response);
        checklistRepository.save(checklist);
        return response;
    }

    /**
     * Closes the checklist. Status is FAILED if any mandatory item did not pass.
     */
    @Transactional
    public InspectionChecklist complete(Long checklistId, String overallRemarks) {
        InspectionChecklist checklist = checklistRepository.findById(checklistId)
                .orElseThrow(() -> new IllegalArgumentException("Checklist not found: " + checklistId));

        boolean anyFail = checklist.getResponses().stream()
                .anyMatch(r -> Boolean.FALSE.equals(r.getPassed()));

        checklist.setStatus(anyFail
                ? InspectionChecklist.ChecklistStatus.FAILED
                : InspectionChecklist.ChecklistStatus.COMPLETED);
        checklist.setCompletedAt(LocalDateTime.now());
        checklist.setOverallRemarks(overallRemarks);

        log.info("Checklist {} closed with status {}", checklistId, checklist.getStatus());
        return checklistRepository.save(checklist);
    }

    public List<InspectionChecklist> listForCommunity(Long communityId) {
        return checklistRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);
    }
}
