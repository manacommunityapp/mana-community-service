package com.manacommunity.api.socialcircle.service;

import com.manacommunity.api.events.entity.EventExpense;
import com.manacommunity.api.events.repository.EventExpenseRepository;
import com.manacommunity.api.socialcircle.dto.KittyPartyExpenseDtos.*;
import com.manacommunity.api.socialcircle.entity.KittyPartyEvent;
import com.manacommunity.api.socialcircle.entity.KittyPartyExpenseShare;
import com.manacommunity.api.socialcircle.repository.KittyPartyEventRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyExpenseShareRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class KittyPartyExpenseSplitService {

    private final KittyPartyExpenseShareRepository expenseShareRepository;
    private final EventExpenseRepository eventExpenseRepository;
    private final AppUserRepository userRepository;

    @Autowired(required = false)
    private KittyPartyAuthorizationService authorizationService;

    @Autowired(required = false)
    private KittyPartyEventRepository kittyEventRepository;

    @Transactional
    public List<ExpenseShareResponse> splitExpense(Long expenseId, SplitExpenseRequest request, AppUser actor, String idempotencyKey) {
        if (actor == null) {
            throw new SecurityException("Authentication required to split expenses");
        }
        String trimmedKey = (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey.trim() : null;
        if (trimmedKey != null) {
            Optional<KittyPartyExpenseShare> existing = expenseShareRepository.findByIdempotencyKey(trimmedKey);
            if (existing.isPresent()) {
                if (!existing.get().getExpense().getId().equals(expenseId)) {
                    throw new IllegalStateException("Idempotency key was already used for another expense");
                }
                return getSharesForExpense(expenseId);
            }
        }

        EventExpense expense = eventExpenseRepository.findById(expenseId)
                .orElseThrow(() -> new IllegalArgumentException("Expense record not found: " + expenseId));

        boolean isCreator = expense.getCreatedBy() != null && expense.getCreatedBy().getId().equals(actor.getId());
        if (!isCreator) {
            throw new SecurityException("Only the expense creator can split this expense");
        }

        Long kittyEventId = request.getKittyEventId() != null ? request.getKittyEventId() : expense.getKittyEventId();
        Long circleId = request.getCircleId();
        if (circleId == null && kittyEventId != null && kittyEventRepository != null) {
            circleId = kittyEventRepository.findById(kittyEventId)
                    .map(KittyPartyEvent::getCircle)
                    .map(c -> c.getId())
                    .orElse(null);
        }
        if (circleId != null && authorizationService != null) {
            authorizationService.assertCircleMember(circleId, actor.getId());
        }

        List<Long> uniqueUserIds = new ArrayList<>(new LinkedHashSet<>(request.getParticipantUserIds()));
        int count = uniqueUserIds.size();
        if (count == 0) {
            throw new IllegalArgumentException("At least one participant required for splitting expense");
        }

        BigDecimal total = BigDecimal.valueOf(expense.getAmount()).setScale(2, RoundingMode.HALF_UP);
        if (total.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Expense amount must be positive");
        }

        BigDecimal perPersonShare;
        BigDecimal remainder = BigDecimal.ZERO;
        if (request.getCustomShareAmount() != null) {
            perPersonShare = request.getCustomShareAmount().setScale(2, RoundingMode.HALF_UP);
            if (perPersonShare.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Custom share amount must be positive");
            }
            BigDecimal sumCustom = perPersonShare.multiply(BigDecimal.valueOf(count));
            if (sumCustom.subtract(total).abs().compareTo(new BigDecimal("0.05")) > 0) {
                throw new IllegalArgumentException("Custom shares total (" + sumCustom + ") does not match expense total (" + total + ")");
            }
        } else {
            perPersonShare = total.divide(BigDecimal.valueOf(count), 2, RoundingMode.DOWN);
            remainder = total.subtract(perPersonShare.multiply(BigDecimal.valueOf(count)));
        }

        Long communityId = expense.getCommunity() != null ? expense.getCommunity().getId()
                : (actor.getCommunity() != null ? actor.getCommunity().getId() : null);

        List<ExpenseShareResponse> responses = new ArrayList<>();
        for (int i = 0; i < uniqueUserIds.size(); i++) {
            Long userId = uniqueUserIds.get(i);
            AppUser user = userRepository.findById(userId)
                    .orElseThrow(() -> new IllegalArgumentException("Participant user not found: " + userId));
            if (circleId != null && authorizationService != null) {
                authorizationService.assertCircleMember(circleId, userId);
            }

            BigDecimal shareAmt = (i == 0) ? perPersonShare.add(remainder) : perPersonShare;

            KittyPartyExpenseShare share = expenseShareRepository.findByExpenseIdAndUserId(expenseId, userId)
                    .orElseGet(() -> KittyPartyExpenseShare.builder()
                            .expense(expense)
                            .user(user)
                            .build());

            share.setShareAmount(shareAmt);
            share.setSettlementStatus("PENDING");
            share.setCommunityId(communityId);
            share.setCircleId(circleId);
            share.setKittyEventId(kittyEventId);
            if (i == 0 && trimmedKey != null && share.getIdempotencyKey() == null) {
                share.setIdempotencyKey(trimmedKey);
            }
            KittyPartyExpenseShare saved = expenseShareRepository.save(share);

            responses.add(mapToResponse(saved));
        }

        log.info("Split expense {} among {} participants", expenseId, count);
        return responses;
    }

    @Transactional
    public ExpenseShareResponse settleShare(Long shareId, AppUser user, SettleShareRequest request, String idempotencyKey) {
        String trimmedKey = (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey.trim() : null;
        if (trimmedKey != null) {
            Optional<KittyPartyExpenseShare> existing = expenseShareRepository.findByIdempotencyKey(trimmedKey);
            if (existing.isPresent()) {
                if (!existing.get().getId().equals(shareId)) {
                    throw new IllegalStateException("Idempotency key was already used for another share settlement");
                }
                return mapToResponse(existing.get());
            }
        }

        KittyPartyExpenseShare share = expenseShareRepository.findById(shareId)
                .orElseThrow(() -> new IllegalArgumentException("Expense share not found"));

        if (!share.getUser().getId().equals(user.getId())) {
            throw new SecurityException("Cannot settle an expense share belonging to another user");
        }

        if ("SETTLED".equals(share.getSettlementStatus())) {
            throw new IllegalStateException("This expense share has already been settled");
        }
        if ("WAIVED".equals(share.getSettlementStatus())) {
            throw new IllegalStateException("This expense share has been waived");
        }

        share.setSettlementStatus("SETTLED");
        share.setSettlementRef(request.getSettlementRef());
        share.setPaymentMode("P2P_RECORD");
        share.setSettledAt(LocalDateTime.now());
        if (trimmedKey != null) {
            share.setIdempotencyKey(trimmedKey);
        }
        KittyPartyExpenseShare saved = expenseShareRepository.save(share);

        return mapToResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<ExpenseShareResponse> getSharesForExpense(Long expenseId, AppUser actor) {
        List<KittyPartyExpenseShare> shares = expenseShareRepository.findByExpenseId(expenseId);
        if (actor != null) {
            EventExpense expense = eventExpenseRepository.findById(expenseId).orElse(null);
            Long circleId = shares.stream().map(KittyPartyExpenseShare::getCircleId)
                    .filter(id -> id != null).findFirst().orElse(null);
            if (circleId != null && authorizationService != null) {
                authorizationService.assertCircleMember(circleId, actor.getId());
            } else if (expense != null) {
                boolean isCreator = expense.getCreatedBy() != null && expense.getCreatedBy().getId().equals(actor.getId());
                boolean isParticipant = shares.stream().anyMatch(s -> s.getUser().getId().equals(actor.getId()));
                boolean sameCommunity = expense.getCommunity() != null && actor.getCommunity() != null
                        && expense.getCommunity().getId().equals(actor.getCommunity().getId());
                if (!isCreator && !isParticipant && !sameCommunity) {
                    throw new SecurityException("Access denied to expense shares");
                }
            }
        }
        return shares.stream().map(this::mapToResponse).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExpenseShareResponse> getSharesForExpense(Long expenseId) {
        return expenseShareRepository.findByExpenseId(expenseId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExpenseShareResponse> getMyPendingShares(Long userId) {
        return expenseShareRepository.findByUserIdAndSettlementStatus(userId, "PENDING").stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    private ExpenseShareResponse mapToResponse(KittyPartyExpenseShare s) {
        return ExpenseShareResponse.builder()
                .id(s.getId())
                .expenseId(s.getExpense().getId())
                .expenseDescription(s.getExpense().getDescription())
                .totalExpenseAmount(BigDecimal.valueOf(s.getExpense().getAmount()))
                .userId(s.getUser().getId())
                .userName(s.getUser().getFullName())
                .shareAmount(s.getShareAmount())
                .settlementStatus(s.getSettlementStatus())
                .settledAt(s.getSettledAt())
                .settlementRef(s.getSettlementRef())
                .circleId(s.getCircleId())
                .kittyEventId(s.getKittyEventId())
                .paymentOrderId(s.getPaymentOrderId())
                .journalEntryId(s.getJournalEntryId())
                .paymentMode(s.getPaymentMode())
                .build();
    }
}
