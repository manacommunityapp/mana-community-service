package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.repository.*;
import jakarta.persistence.EntityNotFoundException;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class HrExpenseService {

    private final HrExpenseClaimRepository claimRepository;
    private final HrExpenseItemRepository itemRepository;
    private final HrTravelRequestRepository travelRepository;
    private final HrEmployeeRepository employeeRepository;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private HrNotifier notifier;

    @Transactional
    public HrExpenseClaim createClaim(Long orgId, Long employeeId, HrExpenseClaim claim, List<HrExpenseItem> items) {
        HrEmployee emp = employeeRepository.findById(employeeId)
            .orElseThrow(() -> new EntityNotFoundException("Employee not found"));
        claim.setOrganizationId(orgId);
        claim.setEmployee(emp);
        HrExpenseClaim saved = claimRepository.save(claim);
        BigDecimal total = BigDecimal.ZERO;
        for (HrExpenseItem item : items) {
            item.setExpenseClaim(saved);
            itemRepository.save(item);
            if (item.getAmount() != null) {
                total = total.add(item.getAmount());
            }
        }
        saved.setTotalAmount(total.setScale(2, RoundingMode.HALF_UP));
        return claimRepository.save(saved);
    }

    @Transactional
    public HrExpenseClaim submitClaim(Long orgId, Long claimId) {
        return submitClaim(orgId, claimId, null);
    }

    @Transactional
    public HrExpenseClaim submitClaim(Long orgId, Long claimId, Long actorEmployeeId) {
        HrExpenseClaim claim = claimRepository.findById(claimId)
            .orElseThrow(() -> new EntityNotFoundException("Expense claim not found"));
        if (!claim.getOrganizationId().equals(orgId)) throw new AccessDeniedException("Access denied");
        if (actorEmployeeId != null && claim.getEmployee() != null
                && !claim.getEmployee().getId().equals(actorEmployeeId)) {
            throw new AccessDeniedException("You can only submit your own expense claims");
        }
        if (!"DRAFT".equals(claim.getStatus())) throw new IllegalStateException("Only DRAFT claims can be submitted");
        claim.setStatus("SUBMITTED");
        HrExpenseClaim saved = claimRepository.save(claim);
        if (notifier != null && saved.getEmployee() != null) {
            notifier.notifyAll(notifier.approversFor(saved.getEmployee(), false, null), HrNotifier.Kind.HR_EXPENSE_SUBMITTED,
                    "Expense claim from " + HrNotices.name(saved.getEmployee()),
                    "\"" + saved.getClaimTitle() + "\" for " + HrNotices.rupees(saved.getTotalAmount()) + " is waiting for your approval in the HR portal.",
                    saved.getId());
        }
        return saved;
    }

    @Transactional
    public HrExpenseClaim approveClaim(Long orgId, Long claimId, BigDecimal approvedAmount, Long approvedBy) {
        HrExpenseClaim claim = claimRepository.findById(claimId)
            .orElseThrow(() -> new EntityNotFoundException("Claim not found"));
        if (!claim.getOrganizationId().equals(orgId)) throw new AccessDeniedException("Access denied");
        verifyNotSelfAction(claim.getEmployee(), approvedBy, "approve their own expense claims");
        if (claim.getEmployee() != null) {
            if (!"SUBMITTED".equals(claim.getStatus())) {
                throw new IllegalStateException("Only SUBMITTED expense claims can be approved");
            }
        } else if ("APPROVED".equals(claim.getStatus()) || "REJECTED".equals(claim.getStatus())
                || "REIMBURSED".equals(claim.getStatus())) {
            throw new IllegalStateException("Expense claim is already finalized");
        }
        claim.setStatus("APPROVED");
        claim.setApprovedAmount(approvedAmount != null ? approvedAmount.setScale(2, RoundingMode.HALF_UP) : claim.getTotalAmount());
        claim.setApprovedBy(approvedBy);
        claim.setApprovedAt(LocalDateTime.now());
        HrExpenseClaim saved = claimRepository.save(claim);
        // Only the society's own staff claims belong in the society's books (an HR organisation id is not a
        // society id; a salon or shop in the society keeps its own accounts).
        Long societyId = societyCommunityId(saved);
        if (eventPublisher != null && societyId != null
                && saved.getApprovedAmount() != null && saved.getApprovedAmount().compareTo(BigDecimal.ZERO) > 0) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(societyId)
                    .sourceModule(SourceModule.EXPENSE)
                    .sourceDocumentType("HR_EXPENSE_CLAIM")
                    .sourceDocumentId(saved.getId())
                    .postingType(FinancialPostingCommand.PostingType.EXPENSE_INCURRED)
                    .baseAmount(saved.getApprovedAmount())
                    .entryDate(saved.getClaimDate() != null ? saved.getClaimDate() : LocalDate.now())
                    .narration("HR expense claim approved: " + saved.getClaimTitle())
                    .build()));
        }
        if (notifier != null) {
            notifier.notify(saved.getEmployee(), HrNotifier.Kind.HR_EXPENSE_DECISION, "Expense claim approved",
                    "\"" + saved.getClaimTitle() + "\" is approved for " + HrNotices.rupees(saved.getApprovedAmount())
                            + ". It will be paid with your next salary.", saved.getId());
        }
        return saved;
    }

    @Transactional
    public HrExpenseClaim rejectClaim(Long orgId, Long claimId, String reason, Long rejectedBy) {
        HrExpenseClaim claim = claimRepository.findById(claimId)
            .orElseThrow(() -> new EntityNotFoundException("Claim not found"));
        if (!claim.getOrganizationId().equals(orgId)) throw new AccessDeniedException("Access denied");
        verifyNotSelfAction(claim.getEmployee(), rejectedBy, "reject their own expense claims");
        if (!"SUBMITTED".equals(claim.getStatus())) {
            throw new IllegalStateException("Only SUBMITTED expense claims can be rejected");
        }
        claim.setStatus("REJECTED");
        claim.setRejectionReason(reason);
        claim.setApprovedBy(rejectedBy);
        claim.setApprovedAt(LocalDateTime.now());
        HrExpenseClaim saved = claimRepository.save(claim);
        if (notifier != null) {
            notifier.notify(saved.getEmployee(), HrNotifier.Kind.HR_EXPENSE_DECISION, "Expense claim not approved",
                    "\"" + saved.getClaimTitle() + "\" was not approved." + HrNotices.remarks(reason), saved.getId());
        }
        return saved;
    }

    public Page<HrExpenseClaim> getMyClaims(Long employeeId, Pageable pageable) {
        return claimRepository.findByEmployeeId(employeeId, pageable);
    }

    public Page<HrExpenseClaim> getPendingClaims(Long orgId, Pageable pageable) {
        return claimRepository.findByOrganizationIdAndStatus(orgId, "SUBMITTED", pageable);
    }

    public List<HrExpenseItem> getItems(Long claimId) {
        return itemRepository.findByExpenseClaimId(claimId);
    }

    @Transactional
    public HrTravelRequest createTravelRequest(Long orgId, Long employeeId, HrTravelRequest request) {
        HrEmployee emp = employeeRepository.findById(employeeId)
            .orElseThrow(() -> new EntityNotFoundException("Employee not found"));
        request.setId(null);
        request.setOrganizationId(orgId);
        request.setEmployee(emp);
        request.setStatus("PENDING");
        request.setApprovedBy(null);
        return travelRepository.save(request);
    }

    @Transactional
    public HrTravelRequest approveTravelRequest(Long orgId, Long requestId, Long approvedBy) {
        HrTravelRequest req = travelRepository.findById(requestId)
            .orElseThrow(() -> new EntityNotFoundException("Travel request not found"));
        if (!req.getOrganizationId().equals(orgId)) throw new AccessDeniedException("Access denied");
        verifyNotSelfAction(req.getEmployee(), approvedBy, "approve their own travel requests");
        if (!"PENDING".equals(req.getStatus())) {
            throw new IllegalStateException("Only PENDING travel requests can be approved");
        }
        req.setStatus("APPROVED");
        req.setApprovedBy(approvedBy);
        req.setApprovedAt(LocalDateTime.now());
        HrTravelRequest saved = travelRepository.save(req);
        if (notifier != null) {
            notifier.notify(saved.getEmployee(), HrNotifier.Kind.HR_TRAVEL_DECISION, "Travel request approved",
                    "Your trip to " + saved.getDestination() + " is approved.", saved.getId());
        }
        return saved;
    }

    @Transactional
    public HrTravelRequest rejectTravelRequest(Long orgId, Long requestId, String reason, Long rejectedBy) {
        HrTravelRequest req = travelRepository.findById(requestId)
            .orElseThrow(() -> new EntityNotFoundException("Travel request not found"));
        if (!req.getOrganizationId().equals(orgId)) throw new AccessDeniedException("Access denied");
        verifyNotSelfAction(req.getEmployee(), rejectedBy, "reject their own travel requests");
        if (!"PENDING".equals(req.getStatus())) {
            throw new IllegalStateException("Only PENDING travel requests can be rejected");
        }
        req.setStatus("REJECTED");
        req.setRejectionReason(reason);
        req.setApprovedBy(rejectedBy);
        req.setApprovedAt(LocalDateTime.now());
        HrTravelRequest saved = travelRepository.save(req);
        if (notifier != null) {
            notifier.notify(saved.getEmployee(), HrNotifier.Kind.HR_TRAVEL_DECISION, "Travel request not approved",
                    "Your trip to " + saved.getDestination() + " was not approved." + HrNotices.remarks(reason), saved.getId());
        }
        return saved;
    }

    private static Long societyCommunityId(HrExpenseClaim claim) {
        if (claim.getEmployee() == null || claim.getEmployee().getOrganization() == null) return null;
        var org = claim.getEmployee().getOrganization();
        return org.getOrganizationType() == com.manacommunity.api.hrm.enums.HrOrganizationType.APARTMENT_ASSOCIATION
                ? org.getCommunityId() : null;
    }

    private void verifyNotSelfAction(HrEmployee owner, Long actorEmployeeId, String actionDescription) {
        if (owner != null && owner.getId() != null && owner.getId().equals(actorEmployeeId)) {
            throw new AccessDeniedException("Employees cannot " + actionDescription);
        }
    }

    public Page<HrTravelRequest> getMyTravelRequests(Long employeeId, Pageable pageable) {
        return travelRepository.findByEmployeeId(employeeId, pageable);
    }

    public Page<HrTravelRequest> getPendingTravelRequests(Long orgId, Pageable pageable) {
        return travelRepository.findByOrganizationIdAndStatus(orgId, "PENDING", pageable);
    }
}
