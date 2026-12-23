package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class HrShiftSwapService {

    private final HrShiftSwapRepository swapRepository;
    private final HrEmployeeRepository employeeRepository;
    private final HrEmployeeShiftRepository employeeShiftRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private HrNotifier notifier;

    @Transactional
    public HrShiftSwapRequest requestSwap(Long orgId, Long requesterEmployeeId, Long targetEmployeeId,
                                           LocalDate requesterDate, LocalDate targetDate, String reason) {
        if (Objects.equals(requesterEmployeeId, targetEmployeeId)) {
            throw new IllegalArgumentException("Cannot request a shift swap with yourself");
        }
        HrEmployee requester = employeeRepository.findByIdAndOrganizationId(requesterEmployeeId, orgId)
                .orElseThrow(() -> new jakarta.persistence.EntityNotFoundException("Requester not found in organization"));
        HrEmployee target = employeeRepository.findByIdAndOrganizationId(targetEmployeeId, orgId)
                .orElseThrow(() -> new jakarta.persistence.EntityNotFoundException("Target employee not found in organization"));

        employeeShiftRepository.findByEmployeeIdAndShiftDate(requesterEmployeeId, requesterDate)
                .orElseThrow(() -> new IllegalArgumentException("You don't have a shift on " + requesterDate));
        employeeShiftRepository.findByEmployeeIdAndShiftDate(targetEmployeeId, targetDate)
                .orElseThrow(() -> new IllegalArgumentException("Target employee doesn't have a shift on " + targetDate));

        HrShiftSwapRequest saved = swapRepository.save(HrShiftSwapRequest.builder()
                .organizationId(orgId)
                .requesterEmployee(requester)
                .targetEmployee(target)
                .requesterShiftDate(requesterDate)
                .targetShiftDate(targetDate)
                .reason(reason)
                .build());
        if (notifier != null) {
            notifier.notify(target, HrNotifier.Kind.HR_SWAP_REQUEST, "Shift swap request",
                    HrNotices.name(requester) + " wants to swap their shift on " + HrNotices.day(requesterDate)
                            + " for yours on " + HrNotices.day(targetDate) + ".", saved.getId());
        }
        return saved;
    }

    @Transactional
    public HrShiftSwapRequest colleagueRespond(Long swapId, boolean accepted, String rejectionReason) {
        return colleagueRespond(null, swapId, null, accepted, rejectionReason);
    }

    @Transactional
    public HrShiftSwapRequest colleagueRespond(
            Long orgId, Long swapId, Long responderEmployeeId, boolean accepted, String rejectionReason) {
        HrShiftSwapRequest swap = swapRepository.findById(swapId)
                .orElseThrow(() -> new jakarta.persistence.EntityNotFoundException("Swap request not found"));
        if (orgId != null && !Objects.equals(swap.getOrganizationId(), orgId)) {
            throw new AccessDeniedException("Swap request does not belong to this organization");
        }
        if (responderEmployeeId != null && !Objects.equals(swap.getTargetEmployee().getId(), responderEmployeeId)) {
            throw new AccessDeniedException("Only the target colleague can respond to this shift swap request");
        }
        if (!"PENDING_COLLEAGUE".equals(swap.getStatus())) {
            throw new IllegalStateException("Swap is not awaiting colleague response");
        }
        swap.setColleagueRespondedAt(LocalDateTime.now());
        swap.setStatus(accepted ? "PENDING_MANAGER" : "REJECTED");
        if (!accepted) swap.setRejectionReason(rejectionReason);
        HrShiftSwapRequest saved = swapRepository.save(swap);
        if (notifier != null) {
            HrEmployee requester = saved.getRequesterEmployee();
            String swapText = HrNotices.day(saved.getRequesterShiftDate()) + " ↔ " + HrNotices.day(saved.getTargetShiftDate());
            if (accepted) {
                notifier.notifyAll(notifier.approversFor(requester, false, List.of(saved.getTargetEmployee().getManaUserId())),
                        HrNotifier.Kind.HR_SWAP_APPROVAL, "Shift swap to approve",
                        HrNotices.name(requester) + " and " + HrNotices.name(saved.getTargetEmployee())
                                + " agreed to swap shifts (" + swapText + "). Approve it in the HR portal.", saved.getId());
            } else {
                notifier.notify(requester, HrNotifier.Kind.HR_SWAP_DECISION, "Shift swap declined",
                        HrNotices.name(saved.getTargetEmployee()) + " declined the swap (" + swapText + ")."
                                + HrNotices.remarks(rejectionReason), saved.getId());
            }
        }
        return saved;
    }

    @Transactional
    public HrShiftSwapRequest managerRespond(Long swapId, boolean approved, Long approverId, String reason) {
        return managerRespond(null, swapId, approved, approverId, reason);
    }

    @Transactional
    public HrShiftSwapRequest managerRespond(
            Long orgId, Long swapId, boolean approved, Long approverId, String reason) {
        HrShiftSwapRequest swap = swapRepository.findById(swapId)
                .orElseThrow(() -> new jakarta.persistence.EntityNotFoundException("Swap request not found"));
        if (orgId != null && !Objects.equals(swap.getOrganizationId(), orgId)) {
            throw new AccessDeniedException("Swap request does not belong to this organization");
        }
        if (Objects.equals(swap.getRequesterEmployee().getManaUserId(), approverId)) {
            throw new AccessDeniedException("Requester cannot manager-approve their own shift swap");
        }
        if (!"PENDING_MANAGER".equals(swap.getStatus())) {
            throw new IllegalStateException("Swap is not awaiting manager approval");
        }
        swap.setManagerRespondedAt(LocalDateTime.now());
        swap.setApprovedBy(approverId);
        swap.setStatus(approved ? "APPROVED" : "REJECTED");
        if (!approved) swap.setRejectionReason(reason);

        if (approved) {
            HrEmployeeShift requesterShift = employeeShiftRepository
                    .findByEmployeeIdAndShiftDate(swap.getRequesterEmployee().getId(), swap.getRequesterShiftDate())
                    .orElseThrow(() -> new IllegalStateException("Requester shift no longer exists"));
            HrEmployeeShift targetShift = employeeShiftRepository
                    .findByEmployeeIdAndShiftDate(swap.getTargetEmployee().getId(), swap.getTargetShiftDate())
                    .orElseThrow(() -> new IllegalStateException("Target shift no longer exists"));

            // Swap the employees on the shift assignments
            HrEmployee temp = requesterShift.getEmployee();
            requesterShift.setEmployee(targetShift.getEmployee());
            targetShift.setEmployee(temp);
            employeeShiftRepository.save(requesterShift);
            employeeShiftRepository.save(targetShift);
        }
        HrShiftSwapRequest saved = swapRepository.save(swap);
        if (notifier != null) {
            String swapText = HrNotices.day(saved.getRequesterShiftDate()) + " ↔ " + HrNotices.day(saved.getTargetShiftDate());
            String title = approved ? "Shift swap approved" : "Shift swap not approved";
            String body = (approved ? "Your shift swap (" + swapText + ") is approved." : "Your shift swap (" + swapText + ") was not approved.")
                    + (approved ? "" : HrNotices.remarks(reason));
            notifier.notifyAll(List.of(saved.getRequesterEmployee(), saved.getTargetEmployee()),
                    HrNotifier.Kind.HR_SWAP_DECISION, title, body, saved.getId());
        }
        return saved;
    }

    @Transactional(readOnly = true)
    public List<HrShiftSwapRequest> getMySwapRequests(Long employeeId) {
        return swapRepository.findByRequesterEmployeeId(employeeId);
    }

    @Transactional(readOnly = true)
    public List<HrShiftSwapRequest> getIncomingSwapRequests(Long employeeId) {
        return swapRepository.findByTargetEmployeeIdAndStatus(employeeId, "PENDING_COLLEAGUE");
    }

    @Transactional(readOnly = true)
    public List<HrShiftSwapRequest> getPendingManagerApprovals(Long orgId) {
        return swapRepository.findByOrganizationIdAndStatus(orgId, "PENDING_MANAGER");
    }
}
