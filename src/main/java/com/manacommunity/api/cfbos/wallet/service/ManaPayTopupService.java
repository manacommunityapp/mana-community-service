package com.manacommunity.api.cfbos.wallet.service;

import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.entity.CfbosWallet;
import com.manacommunity.api.cfbos.wallet.entity.CfbosWalletTransaction;
import com.manacommunity.api.cfbos.wallet.entity.ManaPayTopup;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.cfbos.wallet.repository.CfbosWalletTransactionRepository;
import com.manacommunity.api.cfbos.wallet.repository.ManaPayTopupRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Residents add money to their own Mana Pay wallet (which Mana Fresh subscriptions and Fresh wallet orders
 * charge). The amount is fixed when the top-up is created; the shared checkout prices it from here, and the
 * wallet is credited only when the gateway confirms the payment.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ManaPayTopupService {

    static final BigDecimal MIN = new BigDecimal("10.00");
    static final BigDecimal MAX = new BigDecimal("10000.00");

    private final ManaPayTopupRepository topups;
    private final WalletEngine walletEngine;
    private final CfbosWalletTransactionRepository transactions;

    public record WalletView(BigDecimal balance, List<Line> recent) {
    }

    public record Line(String type, BigDecimal amount, BigDecimal balanceAfter, String narration, LocalDateTime at) {
    }

    @Transactional
    public ManaPayTopup create(AppUser user, BigDecimal amount) {
        if (user.getCommunity() == null) {
            throw new InvalidInputException("You need to be part of a society to use Mana Pay.");
        }
        if (amount == null || amount.compareTo(MIN) < 0 || amount.compareTo(MAX) > 0) {
            throw new InvalidInputException("Add between ₹10 and ₹10,000 at a time.");
        }
        return topups.save(ManaPayTopup.builder()
                .userId(user.getId())
                .communityId(user.getCommunity().getId())
                .amount(amount.setScale(2, RoundingMode.HALF_UP))
                .build());
    }

    /** Called by the payment confirmation listener. Credits once; a repeat confirmation changes nothing. */
    @Transactional
    public void credit(Long topupId, Long paymentOrderId, String gatewayPaymentId) {
        ManaPayTopup t = topups.findByIdForUpdate(topupId).orElse(null);
        if (t == null) {
            log.warn("[ManaPay] confirmation for unknown top-up {}", topupId);
            return;
        }
        if (t.getStatus() == ManaPayTopup.Status.CREDITED) {
            return;
        }
        walletEngine.creditWallet(t.getUserId(), t.getAmount(), WalletTransactionType.TOPUP, "MANA_PAY_TOPUP",
                t.getId(), "Added to Mana Pay" + (gatewayPaymentId != null ? " | " + gatewayPaymentId : ""));
        t.setStatus(ManaPayTopup.Status.CREDITED);
        t.setPaymentOrderId(paymentOrderId);
        t.setGatewayPaymentId(gatewayPaymentId);
        t.setCreditedAt(LocalDateTime.now());
        topups.save(t);
        log.info("[ManaPay] top-up {} credited {} to user {}", t.getId(), t.getAmount(), t.getUserId());
    }

    @Transactional
    public WalletView myWallet(AppUser user) {
        CfbosWallet wallet = walletEngine.getOrCreateWallet(user.getId());
        List<Line> recent = transactions.findByWalletIdOrderByCreatedAtDesc(wallet.getId()).stream()
                .limit(20)
                .map(tx -> new Line(tx.getTransactionType() != null ? tx.getTransactionType().name() : null,
                        tx.getAmount(), tx.getBalanceAfter(), tx.getNarration(), tx.getCreatedAt()))
                .toList();
        return new WalletView(wallet.getBalance(), recent);
    }
}
