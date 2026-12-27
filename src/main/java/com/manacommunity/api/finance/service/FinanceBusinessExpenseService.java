package com.manacommunity.api.finance.service;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.approval.dto.ApprovalActionRequest;
import com.manacommunity.api.cfbos.approval.dto.ApprovalProgress;
import com.manacommunity.api.cfbos.approval.dto.ApprovalResponse;
import com.manacommunity.api.cfbos.approval.event.ApprovalDecided;
import com.manacommunity.api.cfbos.approval.service.ApprovalWorkflowService;
import com.manacommunity.api.cfbos.shared.enums.ApprovalState;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.dto.FinanceBusinessExpenseDto;
import com.manacommunity.api.finance.entity.FinanceBusinessExpense;
import com.manacommunity.api.finance.entity.FinanceLineItem;
import com.manacommunity.api.finance.repository.FinanceBusinessExpenseRepository;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Business logic for business expenses / bills (Expense → Business Expenses menu). */
@Service
@RequiredArgsConstructor
public class FinanceBusinessExpenseService {

    /** The name these expenses go by in the approval steps. */
    public static final String APPROVAL_TYPE = "BUSINESS_EXPENSE";

    static final String STATUS_PENDING_APPROVAL = "Pending approval";
    static final String STATUS_REJECTED = "Rejected";
    private static final String CODE_PREFIX = "EXP";
    private static final String STATUS_PAID = "Paid";

    private final FinanceBusinessExpenseRepository repo;
    private final ApprovalWorkflowService approvals;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public List<FinanceBusinessExpenseDto> getAll(String status, Long explicitCommunityId, AppUser viewer) {
        Long communityId = ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId);
        List<FinanceBusinessExpense> docs = (status != null && !status.isBlank())
                ? repo.findByCommunityIdAndStatusOrderByDocDateDesc(communityId, status)
                : repo.findByCommunityIdOrderByDocDateDesc(communityId);
        List<Long> requestIds = docs.stream().filter(FinanceBusinessExpenseService::unapproved)
                .map(FinanceBusinessExpense::getApprovalRequestId).filter(Objects::nonNull).toList();
        Map<Long, ApprovalProgress> progress = requestIds.isEmpty() ? Map.of() : approvals.progressOf(requestIds, viewer);
        return docs.stream()
                .map(doc -> toDto(doc, doc.getApprovalRequestId() == null ? null : progress.get(doc.getApprovalRequestId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public FinanceBusinessExpenseDto get(Long id, Long explicitCommunityId, AppUser viewer) {
        Long communityId = ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId);
        return view(require(id, communityId), viewer);
    }

    @Transactional
    public FinanceBusinessExpenseDto create(FinanceBusinessExpenseDto dto, Long explicitCommunityId, AppUser actor) {
        Long communityId = ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId);
        FinanceBusinessExpense doc = FinanceBusinessExpense.builder()
                .communityId(communityId)
                .code(dto.getCode())
                .status(dto.getStatus())
                .vendorId(dto.getVendorId())
                .vendorName(dto.getVendorName())
                .docDate(dto.getDocDate() != null ? dto.getDocDate() : LocalDate.now())
                .dueDate(dto.getDueDate())
                .notes(dto.getNotes())
                .terms(dto.getTerms())
                .taxInclusive(dto.isTaxInclusive())
                .currency(dto.getCurrency())
                .subtotal(dto.getSubtotal())
                .discount(dto.getDiscount())
                .tax(dto.getTax())
                .otherCharges(dto.getOtherCharges())
                .grandTotal(dto.getGrandTotal())
                .lines(new ArrayList<>())
                .build();
        applyLines(doc, dto);

        FinanceBusinessExpense saved = repo.save(doc);
        if (saved.getCode() == null || saved.getCode().isBlank()) {
            saved.setCode(CODE_PREFIX + "/" + String.format("%03d", saved.getId()));
            saved = repo.save(saved);
        }
        askOrPost(saved, actor);
        return view(saved, actor);
    }

    @Transactional
    public FinanceBusinessExpenseDto update(Long id, FinanceBusinessExpenseDto dto, Long explicitCommunityId, AppUser actor) {
        Long communityId = ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId);
        FinanceBusinessExpense doc = require(id, communityId);
        boolean askAgain = unapproved(doc);
        if (askAgain) {
            // Earlier approvals were for the old details, so it starts again.
            approvals.withdraw(doc.getApprovalRequestId(), actor);
        } else if (needsApproval(doc) && !sameAmount(doc.getGrandTotal(), dto.getGrandTotal())) {
            throw new InvalidInputException("The amount of an approved expense cannot be changed. Record the difference as a new expense.");
        }
        doc.setStatus(askAgain && isApprovalStatus(dto.getStatus()) ? doc.getStatusOnceApproved() : dto.getStatus());
        doc.setVendorId(dto.getVendorId());
        doc.setVendorName(dto.getVendorName());
        if (dto.getDocDate() != null) doc.setDocDate(dto.getDocDate());
        doc.setDueDate(dto.getDueDate());
        doc.setNotes(dto.getNotes());
        doc.setTerms(dto.getTerms());
        doc.setTaxInclusive(dto.isTaxInclusive());
        doc.setCurrency(dto.getCurrency());
        doc.setSubtotal(dto.getSubtotal());
        doc.setDiscount(dto.getDiscount());
        doc.setTax(dto.getTax());
        doc.setOtherCharges(dto.getOtherCharges());
        doc.setGrandTotal(dto.getGrandTotal());
        if (dto.getCode() != null && !dto.getCode().isBlank()) doc.setCode(dto.getCode());
        doc.getLines().clear();
        applyLines(doc, dto);
        FinanceBusinessExpense saved = repo.save(doc);
        if (askAgain) {
            askOrPost(saved, actor);
        } else {
            publishExpensePostings(saved);
        }
        return view(saved, actor);
    }

    /** Records one approver's decision. The last one comes back through onApprovalDecided. */
    @Transactional
    public FinanceBusinessExpenseDto decide(Long id, ApprovalState decision, String reason, Long explicitCommunityId, AppUser actor) {
        FinanceBusinessExpense doc = require(id, ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId));
        if (!unapproved(doc)) {
            throw new InvalidInputException("This expense is not waiting for approval.");
        }
        approvals.processAction(ApprovalActionRequest.builder()
                .requestId(doc.getApprovalRequestId()).action(decision).comments(reason).build(), actor);
        return view(doc, actor);
    }

    @EventListener
    @Transactional
    public void onApprovalDecided(ApprovalDecided decided) {
        if (!APPROVAL_TYPE.equals(decided.entityType())) {
            return;
        }
        // Only the request the expense is waiting for decides it, not an earlier one or another naming the same expense.
        repo.findById(decided.entityId())
                .filter(doc -> decided.requestId().equals(doc.getApprovalRequestId()))
                .ifPresent(doc -> {
                    if (decided.outcome() == ApprovalState.APPROVED) {
                        doc.setStatus(doc.getStatusOnceApproved());
                        publishExpensePostings(doc);
                    } else {
                        doc.setStatus(STATUS_REJECTED);
                    }
                });
    }

    /** Puts an expense in the books, or first asks the people the society chose to approve it. */
    private void askOrPost(FinanceBusinessExpense doc, AppUser recordedBy) {
        Optional<ApprovalResponse> request = approvals.askIfNeeded(APPROVAL_TYPE, doc.getId(), doc.getCommunityId(),
                doc.getGrandTotal(), doc.getCode(), recordedBy.getId());
        doc.setApprovalRequestId(request.map(ApprovalResponse::getId).orElse(null));
        if (request.isPresent() && request.get().getStatus() == ApprovalState.PENDING) {
            doc.setStatusOnceApproved(doc.getStatus());
            doc.setStatus(STATUS_PENDING_APPROVAL);
        } else {
            publishExpensePostings(doc);
        }
    }

    private boolean needsApproval(FinanceBusinessExpense doc) {
        return doc.getApprovalRequestId() != null || approvals.activeWorkflow(APPROVAL_TYPE, doc.getCommunityId()).isPresent();
    }

    private static boolean unapproved(FinanceBusinessExpense doc) {
        return doc.getApprovalRequestId() != null && isApprovalStatus(doc.getStatus());
    }

    private static boolean isApprovalStatus(String status) {
        return STATUS_PENDING_APPROVAL.equals(status) || STATUS_REJECTED.equals(status);
    }

    private static boolean sameAmount(BigDecimal before, BigDecimal after) {
        return before == null || after == null ? before == after : before.compareTo(after) == 0;
    }

    private void publishExpensePostings(FinanceBusinessExpense saved) {
        if (eventPublisher == null || saved.getCommunityId() == null || saved.getId() == null
                || saved.getGrandTotal() == null || saved.getGrandTotal().signum() <= 0) {
            return;
        }
        BigDecimal tax = saved.getTax() != null && saved.getTax().signum() > 0 ? saved.getTax() : BigDecimal.ZERO;
        BigDecimal base = saved.getGrandTotal().subtract(tax);
        if (base.signum() < 0) {
            base = saved.getGrandTotal();
            tax = BigDecimal.ZERO;
        }
        String label = saved.getCode() != null ? saved.getCode() : "EXP-" + saved.getId();
        eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                .communityId(saved.getCommunityId())
                .sourceModule(SourceModule.EXPENSE)
                .sourceDocumentType("FINANCE_BUSINESS_EXPENSE_INCURRED")
                .sourceDocumentId(saved.getId())
                .postingType(FinancialPostingCommand.PostingType.EXPENSE_INCURRED)
                .baseAmount(base)
                .taxAmount(tax)
                .entryDate(saved.getDocDate() != null ? saved.getDocDate() : LocalDate.now())
                .narration("Business expense recorded: " + label)
                .build()));

        if (STATUS_PAID.equalsIgnoreCase(saved.getStatus())) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(saved.getCommunityId())
                    .sourceModule(SourceModule.EXPENSE)
                    .sourceDocumentType("FINANCE_BUSINESS_EXPENSE_PAID")
                    .sourceDocumentId(saved.getId())
                    .postingType(FinancialPostingCommand.PostingType.EXPENSE_PAID)
                    .baseAmount(saved.getGrandTotal())
                    .entryDate(LocalDate.now())
                    .narration("Business expense paid: " + label)
                    .build()));
        }
    }

    @Transactional
    public void delete(Long id, Long explicitCommunityId) {
        Long communityId = ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId);
        FinanceBusinessExpense doc = require(id, communityId);
        if (doc.getApprovalRequestId() != null) {
            approvals.cancel(doc.getApprovalRequestId());
        }
        repo.delete(doc);
    }

    // ── Mapping ──────────────────────────────────────────────────────────────

    private FinanceBusinessExpense require(Long id, Long communityId) {
        return repo.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("FinanceBusinessExpense", id));
    }

    private void applyLines(FinanceBusinessExpense doc, FinanceBusinessExpenseDto dto) {
        if (dto.getItems() == null) return;
        for (FinanceBusinessExpenseDto.Line l : dto.getItems()) {
            boolean empty = (l.getItem() == null || l.getItem().isBlank())
                    && (l.getQty() == null || l.getQty() == 0);
            if (empty) continue;
            doc.getLines().add(FinanceLineItem.builder()
                    .item(l.getItem())
                    .description(l.getDescription())
                    .qty(l.getQty() != null ? l.getQty() : 0)
                    .cost(l.getCost() != null ? l.getCost() : BigDecimal.ZERO)
                    .disc(l.getDisc() != null ? l.getDisc() : BigDecimal.ZERO)
                    .tax(l.getTax() != null ? l.getTax() : BigDecimal.ZERO)
                    .lineTotal(l.getLineTotal() != null ? l.getLineTotal() : BigDecimal.ZERO)
                    .build());
        }
    }

    private FinanceBusinessExpenseDto view(FinanceBusinessExpense d, AppUser viewer) {
        Long requestId = unapproved(d) ? d.getApprovalRequestId() : null;
        return toDto(d, requestId == null ? null : approvals.progressOf(List.of(requestId), viewer).get(requestId));
    }

    private FinanceBusinessExpenseDto toDto(FinanceBusinessExpense d, ApprovalProgress approval) {
        return FinanceBusinessExpenseDto.builder()
                .id(d.getId())
                .code(d.getCode())
                .status(d.getStatus())
                .vendorId(d.getVendorId())
                .vendorName(d.getVendorName())
                .docDate(d.getDocDate())
                .dueDate(d.getDueDate())
                .notes(d.getNotes())
                .terms(d.getTerms())
                .taxInclusive(d.isTaxInclusive())
                .currency(d.getCurrency())
                .subtotal(d.getSubtotal())
                .discount(d.getDiscount())
                .tax(d.getTax())
                .otherCharges(d.getOtherCharges())
                .grandTotal(d.getGrandTotal())
                .approval(approval)
                .items(d.getLines().stream().map(l -> FinanceBusinessExpenseDto.Line.builder()
                        .item(l.getItem())
                        .description(l.getDescription())
                        .qty(l.getQty())
                        .cost(l.getCost())
                        .disc(l.getDisc())
                        .tax(l.getTax())
                        .lineTotal(l.getLineTotal())
                        .build()).toList())
                .build();
    }
}
