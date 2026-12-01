package com.manacommunity.api.homeservice.service;

import com.manacommunity.api.homeservice.dto.HomeServiceBidRequest;
import com.manacommunity.api.homeservice.dto.HomeServiceRequirementRequest;
import com.manacommunity.api.homeservice.model.entity.HomeServiceRequirementEntity;
import com.manacommunity.api.homeservice.model.entity.RequirementWorkerResponseEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBidStatus;
import com.manacommunity.api.homeservice.model.enums.HomeServiceRequirementStatus;
import com.manacommunity.api.homeservice.repository.HomeServiceRequirementRepository;
import com.manacommunity.api.homeservice.repository.RequirementWorkerResponseRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.model.AppUser;
import org.springframework.security.access.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service("homeServiceRequirementService")
@RequiredArgsConstructor
public class HomeServiceRequirementService {
    private final HomeServiceRequirementRepository requirementRepository;
    private final RequirementWorkerResponseRepository responseRepository;
    private final HomeServiceWorkerRepository workerRepository;

    @Transactional
    public HomeServiceRequirementEntity createRequirement(HomeServiceRequirementRequest req, AppUser actor) {
        String communityId = String.valueOf(TenantContext.requireCommunityId());
        if (actor.getCommunity() == null || !communityId.equals(String.valueOf(actor.getCommunity().getId()))) throw new AccessDeniedException("Resident is outside the active community.");
        if (actor.getFlatNo() == null || actor.getFlatNo().isBlank()) throw new AccessDeniedException("A verified resident flat is required.");
        HomeServiceRequirementEntity entity = HomeServiceRequirementEntity.builder()
                .id(UUID.randomUUID().toString())
                .communityId(communityId)
                .residentUserId(String.valueOf(actor.getId()))
                .residentName(actor.getName())
                .flatNumber(actor.getFlatNo())
                .tower(actor.getTower())
                .categoryId(req.getCategoryId())
                .frequency(req.getFrequency())
                .preferredDays(req.getPreferredDays() != null ? String.join(",", req.getPreferredDays()) : null)
                .startDate(req.getStartDate())
                .preferredStartTime(req.getPreferredStartTime())
                .preferredEndTime(req.getPreferredEndTime())
                .budgetMin(req.getBudgetMin())
                .budgetMax(req.getBudgetMax())
                .description(req.getDescription())
                .status(HomeServiceRequirementStatus.OPEN)
                .responsesCount(0)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return requirementRepository.save(entity);
    }

    public List<HomeServiceRequirementEntity> getCommunityRequirements(String communityId) {
        return requirementRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);
    }

    @Transactional
    public RequirementWorkerResponseEntity submitBid(HomeServiceBidRequest req, AppUser actor) {
        String communityId = String.valueOf(TenantContext.requireCommunityId());
        HomeServiceRequirementEntity requirement = requirementRepository.findById(req.getRequestId())
                .orElseThrow(() -> new com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException("Requirement not found."));
        if (!communityId.equals(requirement.getCommunityId()) || requirement.getStatus() != HomeServiceRequirementStatus.OPEN) throw new AccessDeniedException("Requirement is unavailable in the active community.");
        var worker = workerRepository.findById(req.getWorkerId())
                .orElseThrow(() -> new com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException("Worker not found."));
        if (!communityId.equals(worker.getCommunityId()) || !String.valueOf(actor.getId()).equals(worker.getUserId())) throw new AccessDeniedException("Only a registered worker in this community can submit a bid.");
        if (req.getProposedPrice() == null || req.getProposedPrice().signum() <= 0) throw new IllegalArgumentException("A positive proposed price is required.");
        RequirementWorkerResponseEntity bid = RequirementWorkerResponseEntity.builder()
                .id(UUID.randomUUID().toString())
                .requestId(req.getRequestId())
                .workerId(req.getWorkerId())
                .workerName(worker.getDisplayName())
                .proposedPrice(req.getProposedPrice())
                .message(req.getMessage())
                .status(HomeServiceBidStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .build();

        bid = responseRepository.save(bid);

        requirementRepository.findById(req.getRequestId()).ifPresent(r -> {
            r.setResponsesCount((r.getResponsesCount() != null ? r.getResponsesCount() : 0) + 1);
            requirementRepository.save(r);
        });

        return bid;
    }

    public List<RequirementWorkerResponseEntity> getBidsForRequirement(String requestId, AppUser actor) {
        String communityId = String.valueOf(TenantContext.requireCommunityId());
        HomeServiceRequirementEntity requirement = requirementRepository.findById(requestId)
                .orElseThrow(() -> new com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException("Requirement not found."));
        String role = actor.getRole() == null ? "" : actor.getRole().replace("ROLE_", "").toUpperCase();
        boolean admin = role.equals("ADMIN") || role.equals("COMMUNITY_ADMIN") || role.equals("SUPER_ADMIN");
        if (!communityId.equals(requirement.getCommunityId()) || (!admin && !String.valueOf(actor.getId()).equals(requirement.getResidentUserId()))) {
            throw new AccessDeniedException("Only the requirement resident or an administrator can view bids.");
        }
        return responseRepository.findByRequestIdOrderByCreatedAtAsc(requestId);
    }
}
