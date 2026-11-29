package com.manacommunity.api.staff.termination.service;

import com.manacommunity.api.staff.enums.TerminationStepType;
import com.manacommunity.api.staff.termination.entity.TerminationRequest;
import com.manacommunity.api.staff.termination.entity.TerminationStep;
import com.manacommunity.api.staff.termination.repository.TerminationRequestRepository;
import com.manacommunity.api.staff.termination.repository.TerminationStepRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class TerminationSagaService {

    private final TerminationRequestRepository requestRepository;
    private final TerminationStepRepository stepRepository;
    private final AccessRevocationService accessRevocationService;

    @Transactional
    public TerminationRequest initiate(Long staffId, Long communityId, String reason,
                                        LocalDate effectiveDate, boolean noticeServed,
                                        Long initiatedBy) {
        TerminationRequest request = new TerminationRequest();
        request.setStaffId(staffId);
        request.setCommunityId(communityId);
        request.setReason(reason);
        request.setEffectiveDate(effectiveDate);
        request.setNoticeServed(noticeServed);
        request.setInitiatedBy(initiatedBy);
        request.setStatus("DRAFT");
        request.setCreatedAt(LocalDateTime.now());
        request = requestRepository.save(request);

        for (TerminationStepType stepType : TerminationStepType.values()) {
            TerminationStep step = new TerminationStep();
            step.setRequestId(request.getId());
            step.setStepType(stepType);
            step.setStatus("PENDING");
            stepRepository.save(step);
        }
        return request;
    }

    @Transactional
    public void executeAccessRevocation(Long requestId) {
        TerminationRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Request not found: " + requestId));
        accessRevocationService.revokeAccess(request.getStaffId());
        completeStep(requestId, TerminationStepType.ACCESS_REVOCATION, null);
    }

    @Transactional
    public BigDecimal calculateFinalSettlement(Long requestId,
                                                BigDecimal pendingSalary,
                                                BigDecimal leaveEncashment,
                                                BigDecimal advances,
                                                BigDecimal damages) {
        final BigDecimal settlement = pendingSalary.add(leaveEncashment).subtract(advances).subtract(damages).max(BigDecimal.ZERO);
        requestRepository.findById(requestId).ifPresent(r -> {
            r.setFinalSettlementAmount(settlement);
            requestRepository.save(r);
        });
        completeStep(requestId, TerminationStepType.FINANCIAL_SETTLEMENT, null);
        return settlement;
    }

    @Transactional
    public void completeAssetRecovery(Long requestId, Long completedBy, String notes) {
        completeStep(requestId, TerminationStepType.ASSET_RECOVERY, completedBy);
    }

    @Transactional
    public void notifyVendor(Long requestId, Long completedBy) {
        completeStep(requestId, TerminationStepType.VENDOR_NOTIFICATION, completedBy);
        log.info("Vendor notified for termination request {} (SLA: 48h)", requestId);
    }

    @Transactional
    public void complete(Long requestId, Long completedBy) {
        completeStep(requestId, TerminationStepType.AUDIT_RECORD, completedBy);
        requestRepository.findById(requestId).ifPresent(r -> {
            r.setStatus("COMPLETED");
            r.setCompletedAt(LocalDateTime.now());
            requestRepository.save(r);
        });
    }

    private void completeStep(Long requestId, TerminationStepType stepType, Long completedBy) {
        stepRepository.findByRequestIdAndStepType(requestId, stepType).ifPresent(step -> {
            step.setStatus("COMPLETED");
            step.setCompletedBy(completedBy);
            step.setCompletedAt(LocalDateTime.now());
            stepRepository.save(step);
        });
    }
}
