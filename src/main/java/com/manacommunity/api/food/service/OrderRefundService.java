package com.manacommunity.api.food.service;

import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.food.entity.OrderRefund;
import com.manacommunity.api.food.entity.OrderRefund.RefundStatus;
import com.manacommunity.api.food.entity.OrderRefund.RefundTrigger;
import com.manacommunity.api.food.repository.OrderRefundRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderRefundService {

    private static final BigDecimal AUTO_APPROVE_LIMIT = new BigDecimal("500.00");
    private static final BigDecimal INSTANT_WALLET_THRESHOLD = new BigDecimal("200.00");

    private final OrderRefundRepository refundRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.commerce.core.repository.CommerceWalletRepository walletRepository;

    @Transactional
    public OrderRefund initiateRefund(Long communityId, Long orderId, String orderType,
            Long userId, RefundTrigger trigger, BigDecimal amount, String itemDetails) {
        return initiateRefund(communityId, orderId, orderType, userId, trigger, amount, itemDetails, null);
    }

    @Transactional
    public OrderRefund initiateRefund(Long communityId, Long orderId, String orderType,
            Long userId, RefundTrigger trigger, BigDecimal amount, String itemDetails, String photoEvidenceUrl) {
        if (trigger == RefundTrigger.QUALITY_ISSUE && (photoEvidenceUrl == null || photoEvidenceUrl.isBlank())) {
            throw new IllegalArgumentException("Photo evidence URL is required for quality issue refunds.");
        }
        boolean instantWallet = amount != null && amount.compareTo(INSTANT_WALLET_THRESHOLD) < 0;
        String channel = instantWallet ? "WALLET_INSTANT" : "BANK_TRANSFER_3_5_DAYS";
        int slaDays = instantWallet ? 0 : 4;

        OrderRefund refund = OrderRefund.builder()
            .communityId(communityId).orderId(orderId).orderType(orderType)
            .userId(userId).triggerType(trigger).amount(amount).itemDetails(itemDetails)
            .photoEvidenceUrl(photoEvidenceUrl)
            .refundChannel(channel)
            .slaDays(slaDays)
            .status(RefundStatus.INITIATED).autoApproved(false).createdAt(Instant.now()).build();
        // Auto-approve instant wallet (< ₹200) or OOS/substitution rejection up to ₹500
        if (instantWallet || ((trigger == RefundTrigger.OUT_OF_STOCK || trigger == RefundTrigger.SUBSTITUTION_REJECTED)
                && amount != null && amount.compareTo(AUTO_APPROVE_LIMIT) <= 0)) {
            refund.setAutoApproved(true);
            refund.setStatus(instantWallet ? RefundStatus.PROCESSED : RefundStatus.APPROVED);
            refund.setReviewedAt(Instant.now());
            if (instantWallet) {
                refund.setProcessedAt(Instant.now());
                creditWalletIfPresent(userId, communityId, amount);
            }
        }
        return refundRepo.save(refund);
    }

    /** A refund somebody asks for. It always waits for a review: nothing is credited on the asker's word. */
    @Transactional
    public OrderRefund requestRefund(Long communityId, Long orderId, String orderType,
            Long userId, RefundTrigger trigger, BigDecimal amount, String itemDetails, String photoEvidenceUrl) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Refund amount must be more than zero.");
        }
        if (trigger == RefundTrigger.QUALITY_ISSUE && (photoEvidenceUrl == null || photoEvidenceUrl.isBlank())) {
            throw new IllegalArgumentException("Photo evidence URL is required for quality issue refunds.");
        }
        return refundRepo.save(OrderRefund.builder()
            .communityId(communityId).orderId(orderId).orderType(orderType)
            .userId(userId).triggerType(trigger).amount(amount).itemDetails(itemDetails)
            .photoEvidenceUrl(photoEvidenceUrl)
            .refundChannel("BANK_TRANSFER_3_5_DAYS").slaDays(4)
            .status(RefundStatus.INITIATED).autoApproved(false).createdAt(Instant.now()).build());
    }

    private void creditWalletIfPresent(Long userId, Long communityId, BigDecimal amount) {
        if (walletRepository == null || userId == null || communityId == null || amount == null) return;
        try {
            walletRepository.findByUserIdAndCommunityIdWithLock(userId, communityId).ifPresent(w -> {
                w.setBalance(w.getBalance().add(amount));
                walletRepository.save(w);
            });
        } catch (Exception ignored) {}
    }

    @Transactional
    public OrderRefund processRefund(Long refundId, Long adminId, boolean approve, String notes) {
        OrderRefund refund = refundRepo.findById(refundId).orElseThrow();
        AccessRules.requireCallersSociety(refund.getCommunityId(), "Refund");
        refund.setReviewedBy(adminId);
        refund.setReviewedAt(Instant.now());
        refund.setNotes(notes);
        refund.setStatus(approve ? RefundStatus.APPROVED : RefundStatus.REJECTED);
        return refundRepo.save(refund);
    }

    public List<OrderRefund> getPendingRefunds(Long communityId) {
        return refundRepo.findByCommunityIdAndStatus(communityId, RefundStatus.INITIATED);
    }

    public List<OrderRefund> getAllRefunds(Long communityId) {
        return refundRepo.findByCommunityId(communityId);
    }
}
