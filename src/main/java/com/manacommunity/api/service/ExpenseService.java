package com.manacommunity.api.service;

import com.manacommunity.api.cfbos.approval.dto.ApprovalActionRequest;
import com.manacommunity.api.cfbos.approval.dto.ApprovalProgress;
import com.manacommunity.api.cfbos.approval.event.ApprovalDecided;
import com.manacommunity.api.cfbos.approval.service.ApprovalWorkflowService;
import com.manacommunity.api.cfbos.shared.enums.ApprovalState;
import com.manacommunity.api.dto.ExpenseRequest;
import com.manacommunity.api.dto.ExpenseResponse;
import com.manacommunity.api.dto.ExpenseSummaryResponse;
import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Expense;
import com.manacommunity.api.repository.ExpenseRepository;
import com.manacommunity.api.storage.FileStorageService;
import com.manacommunity.api.user.model.AppUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;


/**
 * Business layer for community expenses. Every operation is scoped to the
 * caller's community, so an admin can never read or mutate another community's
 * expenses. Approving an expense hands off to {@link BillingService} to generate
 * per-resident invoices (asynchronously), preserving the existing billing flow.
 */
@Service
public class ExpenseService {

    private static final Logger log = LoggerFactory.getLogger(ExpenseService.class);

    /** Expense lifecycle states (kept as strings to match the entity column). */
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";

    /** The name these expenses go by in the approval steps. The accounting module's own expenses use "EXPENSE". */
    static final String APPROVAL_TYPE = "SOCIETY_EXPENSE";

    private static final int MAX_PAGE_SIZE = 50;

    private final ExpenseRepository expenseRepository;
    private final BillingService billingService;
    private final FileStorageService fileStorageService;
    private final ApprovalWorkflowService approvals;

    public ExpenseService(ExpenseRepository expenseRepository, BillingService billingService,
                          FileStorageService fileStorageService, ApprovalWorkflowService approvals) {
        this.expenseRepository = expenseRepository;
        this.billingService = billingService;
        this.fileStorageService = fileStorageService;
        this.approvals = approvals;
    }

    // ── Reads ───────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public PagedResponse<ExpenseResponse> list(AppUser viewer, String status, int page, int size) {
        Long communityId = viewer.getCommunity().getId();
        if (page < 0 || size < 1) {
            throw new IllegalArgumentException("page must be non-negative and size must be positive.");
        }
        String normalizedStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        if (normalizedStatus != null && !java.util.Set.of(STATUS_PENDING, STATUS_APPROVED, STATUS_REJECTED)
                .contains(normalizedStatus)) {
            throw new IllegalArgumentException("Unsupported expense status filter.");
        }
        Pageable pageable = PageRequest.of(page, clampSize(size));
        Page<Expense> result = (normalizedStatus != null)
                ? expenseRepository.findByCommunityIdAndStatusOrderByCreatedAtDesc(
                        communityId, normalizedStatus, pageable)
                : expenseRepository.findByCommunityIdOrderByCreatedAtDesc(communityId, pageable);
        // Only one still waiting, or turned down, has something to say about its steps.
        List<Long> requestIds = result.stream()
                .filter(e -> e.getApprovalRequestId() != null && !STATUS_APPROVED.equalsIgnoreCase(e.getStatus()))
                .map(Expense::getApprovalRequestId).toList();
        Map<Long, ApprovalProgress> progress = requestIds.isEmpty() ? Map.of() : approvals.progressOf(requestIds, viewer);
        return PagedResponse.from(result, e -> ExpenseResponse.from(e,
                e.getApprovalRequestId() == null ? null : progress.get(e.getApprovalRequestId())));
    }

    @Transactional(readOnly = true)
    public ExpenseResponse get(Long id, AppUser viewer) {
        return view(require(id, viewer.getCommunity().getId()), viewer);
    }

    @Transactional(readOnly = true)
    public ExpenseSummaryResponse summary(Long communityId) {
        return new ExpenseSummaryResponse(
                expenseRepository.countByCommunityId(communityId),
                expenseRepository.sumAmountByCommunity(communityId),
                expenseRepository.countByCommunityIdAndStatus(communityId, STATUS_PENDING),
                expenseRepository.sumAmountByCommunityAndStatus(communityId, STATUS_PENDING),
                expenseRepository.countByCommunityIdAndStatus(communityId, STATUS_APPROVED),
                expenseRepository.sumAmountByCommunityAndStatus(communityId, STATUS_APPROVED),
                expenseRepository.countByCommunityIdAndStatus(communityId, STATUS_REJECTED),
                expenseRepository.sumAmountByCommunityAndStatus(communityId, STATUS_REJECTED)
        );
    }

    // ── Writes ──────────────────────────────────────────────────────────────

    @Transactional
    public ExpenseResponse create(ExpenseRequest req, MultipartFile receipt, AppUser creator) {
        Expense expense = Expense.builder()
                .title(req.title().trim())
                .amount(req.amount())
                .category(req.category().trim())
                .description(req.description())
                .status(STATUS_PENDING)
                .community(creator.getCommunity())
                .createdBy(creator)
                .build();

        applyReceipt(expense, receipt, creator.getId());

        expense = expenseRepository.save(expense);
        log.info("Expense created: id={} community={} amount={} by user={}",
                expense.getId(), creator.getCommunity().getId(), expense.getAmount(), creator.getId());
        askForApproval(expense, creator);
        return view(expense, creator);
    }

    @Transactional
    public ExpenseResponse update(Long id, ExpenseRequest req, MultipartFile receipt, AppUser actor) {
        Long communityId = actor.getCommunity().getId();
        Expense expense = require(id, communityId);
        if (!STATUS_PENDING.equalsIgnoreCase(expense.getStatus())) {
            throw new IllegalStateException("Only PENDING expenses can be edited (current: "
                    + expense.getStatus() + ")");
        }
        boolean hasSteps = expense.getApprovalRequestId() != null;
        if (hasSteps) {
            // Earlier approvals were for the old details, so it starts again.
            approvals.withdraw(expense.getApprovalRequestId(), actor);
        }
        expense.setTitle(req.title().trim());
        expense.setAmount(req.amount());
        expense.setCategory(req.category().trim());
        expense.setDescription(req.description());
        applyReceipt(expense, receipt, actor.getId());
        expense = expenseRepository.save(expense);
        if (hasSteps) {
            expense.setApprovalRequestId(null);
            askForApproval(expense, actor);
        }
        return view(expense, actor);
    }

    @Transactional
    public ExpenseResponse approve(Long id, AppUser actor) {
        return decide(id, ApprovalState.APPROVED, null, actor);
    }

    @Transactional
    public ExpenseResponse reject(Long id, String reason, AppUser actor) {
        return decide(id, ApprovalState.REJECTED, reason, actor);
    }

    /** Carries out the last decision on an expense that has approval steps, in the approver's transaction. */
    @EventListener
    @Transactional
    public void onApprovalDecided(ApprovalDecided decided) {
        if (!APPROVAL_TYPE.equals(decided.entityType())) {
            return;
        }
        // Only the request the expense is waiting for decides it, not an earlier one or another naming the same expense.
        expenseRepository.findById(decided.entityId())
                .filter(expense -> decided.requestId().equals(expense.getApprovalRequestId()))
                .ifPresent(expense -> settle(expense, decided.outcome()));
    }

    @Transactional
    public void delete(Long id, Long communityId) {
        Expense expense = require(id, communityId);
        if (STATUS_APPROVED.equalsIgnoreCase(expense.getStatus())) {
            throw new IllegalStateException("Approved expenses cannot be deleted (invoices may exist)");
        }
        if (expense.getApprovalRequestId() != null) {
            approvals.cancel(expense.getApprovalRequestId());
        }
        expenseRepository.delete(expense);
        log.info("Expense deleted: id={} community={}", id, communityId);
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    /** Sends a new expense to the society's approval steps, if it has set any. A small one may be approved at once. */
    private void askForApproval(Expense expense, AppUser recordedBy) {
        approvals.askIfNeeded(APPROVAL_TYPE, expense.getId(), expense.getCommunity().getId(), expense.getAmount(),
                expense.getTitle(), recordedBy.getId()).ifPresent(request -> {
            expense.setApprovalRequestId(request.getId());
            if (request.getStatus() == ApprovalState.APPROVED) {
                settle(expense, ApprovalState.APPROVED);
            }
        });
    }

    private ExpenseResponse decide(Long id, ApprovalState decision, String reason, AppUser actor) {
        Expense expense = require(id, actor.getCommunity().getId());
        if (expense.getApprovalRequestId() == null) {
            settle(expense, decision);
        } else {
            // The last step comes back through onApprovalDecided.
            approvals.processAction(ApprovalActionRequest.builder()
                    .requestId(expense.getApprovalRequestId()).action(decision).comments(reason).build(), actor);
        }
        return view(expense, actor);
    }

    /** Approving bills every flat for its share, so an expense is decided only once. */
    private void settle(Expense expense, ApprovalState decision) {
        String status = decision == ApprovalState.APPROVED ? STATUS_APPROVED : STATUS_REJECTED;
        if (expenseRepository.decide(expense.getId(), status, LocalDateTime.now()) == 0) {
            throw new IllegalStateException("This expense has already been decided.");
        }
        expense.setStatus(status);
        if (decision == ApprovalState.APPROVED) {
            billingService.batchGenerateInvoices(expense.getId());
        }
        log.info("Expense {}: id={} community={}", status, expense.getId(), expense.getCommunity().getId());
    }

    private ExpenseResponse view(Expense expense, AppUser viewer) {
        Long requestId = expense.getApprovalRequestId();
        return ExpenseResponse.from(expense, requestId == null ? null
                : approvals.progressOf(List.of(requestId), viewer).get(requestId));
    }

    /** Loads an expense and asserts it belongs to the caller's community. */
    private Expense require(Long id, Long communityId) {
        return expenseRepository.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense", id));
    }

    private void applyReceipt(Expense expense, MultipartFile receipt, Long uploadedByUserId) {
        if (receipt == null || receipt.isEmpty()) {
            return;
        }
        var stored = fileStorageService.store(receipt, uploadedByUserId, "expense-receipts");
        expense.setReceiptFileName(stored.originalName());
        expense.setReceiptUrl(stored.url());
    }

    private int clampSize(int size) {
        return Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
    }
}
