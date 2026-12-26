package com.manacommunity.api.cfbos.approval.service;

import com.manacommunity.api.cfbos.approval.dto.*;
import com.manacommunity.api.cfbos.approval.entity.*;
import com.manacommunity.api.cfbos.approval.event.ApprovalDecided;
import com.manacommunity.api.cfbos.approval.repository.*;
import com.manacommunity.api.cfbos.shared.enums.ApprovalState;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ApprovalWorkflowService {

    private final CfbosApprovalWorkflowRepository workflowRepository;
    private final ApprovalRequestRepository requestRepository;
    private final ApprovalActionRepository actionRepository;
    private final ApplicationEventPublisher events;

    @Transactional
    public ApprovalResponse submitRequest(SubmitApprovalRequest request) {
        if (request.getSubmittedBy() == null || request.getCommunityId() == null) {
            throw new CfbosException("An approval request needs the person who made it and their society.");
        }
        CfbosApprovalWorkflow workflow = workflowRepository.findByEntityTypeAndIsActiveTrue(request.getEntityType())
                .orElse(null);

        if (workflow == null || workflow.getSteps() == null || workflow.getSteps().isEmpty()) {
            throw new CfbosException(
                    "No active approval workflow is configured for entity type '" + request.getEntityType()
                    + "'. Configure a workflow before submitting approval requests.");
        }

        ApprovalStep firstStep = workflow.getSteps().get(0);
        boolean autoApprove = false;
        if (Boolean.TRUE.equals(firstStep.getIsAutoApprove()) ||
                (firstStep.getAutoApproveBelow() != null && request.getAmount() != null &&
                        request.getAmount().compareTo(firstStep.getAutoApproveBelow()) < 0)) {
            autoApprove = true;
        }

        ApprovalRequest approvalRequest = ApprovalRequest.builder()
                .workflow(workflow)
                .entityType(request.getEntityType())
                .entityId(request.getEntityId())
                .amount(request.getAmount())
                .submittedBy(request.getSubmittedBy())
                .communityId(request.getCommunityId())
                .submittedAt(LocalDateTime.now())
                .status(autoApprove ? ApprovalState.APPROVED : ApprovalState.PENDING)
                .remarks(request.getRemarks())
                .currentStep(1)
                .actions(new ArrayList<>())
                .build();

        approvalRequest = requestRepository.save(approvalRequest);

        if (autoApprove) {
            ApprovalAction action = ApprovalAction.builder()
                    .request(approvalRequest)
                    .stepOrder(1)
                    .action(ApprovalState.APPROVED)
                    .actorId(0L)
                    .actedAt(LocalDateTime.now())
                    .comments("System auto-approved below threshold")
                    .build();
            actionRepository.save(action);
            approvalRequest.getActions().add(action);
        }

        return toResponse(approvalRequest);
    }

    /**
     * Records one approver's decision on the current step. The approver must hold the step's role in the request's
     * society, must not be the person who asked, and decides only one step of a request.
     */
    @Transactional
    public ApprovalResponse processAction(ApprovalActionRequest decision, AppUser approver) {
        ApprovalState outcome = decision.getAction();
        if (outcome != ApprovalState.APPROVED && outcome != ApprovalState.REJECTED) {
            throw new CfbosException("Choose to approve or reject the request.");
        }
        if (outcome == ApprovalState.REJECTED && (decision.getComments() == null || decision.getComments().isBlank())) {
            throw new CfbosException("Give a reason for rejecting the request.");
        }
        ApprovalRequest request = requestRepository.findForDecision(decision.getRequestId())
                .filter(r -> AccessRules.inSociety(approver, r.getCommunityId()))
                .orElseThrow(() -> new CfbosResourceNotFoundException("ApprovalRequest", decision.getRequestId()));

        if (request.getStatus() != ApprovalState.PENDING) {
            throw new CfbosException("Approval request is not in PENDING state: " + request.getStatus());
        }
        requireMayDecide(approver, request);

        ApprovalAction action = ApprovalAction.builder()
                .request(request)
                .stepOrder(request.getCurrentStep())
                .action(outcome)
                .actorId(approver.getId())
                .actedAt(LocalDateTime.now())
                .comments(decision.getComments())
                .build();
        actionRepository.save(action);
        request.getActions().add(action);

        if (outcome == ApprovalState.REJECTED) {
            request.setStatus(ApprovalState.REJECTED);
        } else if (request.getCurrentStep() >= request.getWorkflow().getSteps().size()) {
            request.setStatus(ApprovalState.APPROVED);
        } else {
            request.setCurrentStep(request.getCurrentStep() + 1);
        }

        request = requestRepository.save(request);
        if (request.getStatus() != ApprovalState.PENDING) {
            events.publishEvent(new ApprovalDecided(request.getId(), request.getEntityType(), request.getEntityId(),
                    request.getStatus()));
        }
        return toResponse(request);
    }

    private static void requireMayDecide(AppUser approver, ApprovalRequest request) {
        if (approver.getId().equals(request.getSubmittedBy())) {
            throw new AccessDeniedException("You cannot decide a request you made.");
        }
        if (request.getActions().stream().anyMatch(a -> approver.getId().equals(a.getActorId()))) {
            throw new AccessDeniedException("You already approved an earlier step of this request.");
        }
        ApprovalStep step = currentStep(request);
        if (step == null) {
            throw new CfbosException("This request has no approval step left to decide.");
        }
        if (!AccessRules.isPlatformAdmin(approver) && !approver.hasRole(step.getApproverRole())) {
            throw new AccessDeniedException("This step is for the role " + step.getApproverRole() + ".");
        }
    }

    private static ApprovalStep currentStep(ApprovalRequest request) {
        List<ApprovalStep> steps = request.getWorkflow() != null ? request.getWorkflow().getSteps() : null;
        int index = request.getCurrentStep() - 1;
        return steps == null || index < 0 || index >= steps.size() ? null : steps.get(index);
    }

    /** The office sees its society's requests; anyone else sees their own and those with a step for their role. */
    private static boolean maySee(AppUser viewer, ApprovalRequest request) {
        if (!AccessRules.inSociety(viewer, request.getCommunityId())) {
            return false;
        }
        return AccessRules.isOffice(viewer) || viewer.getId().equals(request.getSubmittedBy())
                || (request.getWorkflow() != null && request.getWorkflow().getSteps().stream()
                        .anyMatch(step -> viewer.hasRole(step.getApproverRole())));
    }

    @Transactional(readOnly = true)
    public ApprovalResponse getRequestById(Long id, AppUser viewer) {
        return requestRepository.findById(id)
                .filter(request -> maySee(viewer, request))
                .map(this::toResponse)
                .orElseThrow(() -> new CfbosResourceNotFoundException("ApprovalRequest", id));
    }

    @Transactional(readOnly = true)
    public List<ApprovalResponse> getPendingRequests(AppUser viewer) {
        List<ApprovalRequest> pending;
        if (AccessRules.isPlatformAdmin(viewer)) {
            pending = requestRepository.findByStatus(ApprovalState.PENDING);
        } else if (viewer.getCommunity() == null) {
            pending = List.of();
        } else {
            pending = requestRepository.findByStatusAndCommunityId(ApprovalState.PENDING, viewer.getCommunity().getId());
        }
        return pending.stream().filter(request -> maySee(viewer, request)).map(this::toResponse).toList();
    }

    private ApprovalResponse toResponse(ApprovalRequest entity) {
        return ApprovalResponse.builder()
                .id(entity.getId())
                .workflowId(entity.getWorkflow() != null ? entity.getWorkflow().getId() : null)
                .workflowName(entity.getWorkflow() != null ? entity.getWorkflow().getName() : "Direct Approval")
                .entityType(entity.getEntityType())
                .entityId(entity.getEntityId())
                .currentStep(entity.getCurrentStep())
                .approverRole(entity.getStatus() == ApprovalState.PENDING && currentStep(entity) != null
                        ? currentStep(entity).getApproverRole() : null)
                .communityId(entity.getCommunityId())
                .status(entity.getStatus())
                .submittedBy(entity.getSubmittedBy())
                .submittedAt(entity.getSubmittedAt())
                .amount(entity.getAmount())
                .remarks(entity.getRemarks())
                .actions(entity.getActions() != null ? entity.getActions().stream()
                        .map(a -> ApprovalResponse.ActionRecord.builder()
                                .id(a.getId())
                                .stepOrder(a.getStepOrder())
                                .action(a.getAction())
                                .actorId(a.getActorId())
                                .actedAt(a.getActedAt())
                                .comments(a.getComments())
                                .build())
                        .collect(Collectors.toList()) : List.of())
                .build();
    }
}
