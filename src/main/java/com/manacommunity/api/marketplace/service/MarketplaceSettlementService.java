package com.manacommunity.api.marketplace.service;

import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.marketplace.entity.MarketSellerProfile;
import com.manacommunity.api.marketplace.entity.MarketplaceSettlementRecord;
import com.manacommunity.api.marketplace.repository.MarketSellerRepository;
import com.manacommunity.api.marketplace.repository.MarketplaceSettlementRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class MarketplaceSettlementService {

    private final MarketplaceSettlementRepository settlementRepository;
    private final MarketSellerRepository sellerRepository;
    private final WalletEngine walletEngine;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.marketplace.repository.MarketOrderRepository marketOrderRepository;

    private static final BigDecimal DEFAULT_COMMISSION_PERCENTAGE = BigDecimal.valueOf(0.02); // 2% platform fee

    @Transactional
    public MarketplaceSettlementRecord createSettlementEntry(Long orderId, String orderNumber, Long sellerUserId, BigDecimal grossAmount) {
        BigDecimal platformFee = grossAmount.multiply(DEFAULT_COMMISSION_PERCENTAGE).setScale(2, java.math.RoundingMode.HALF_UP);
        BigDecimal netPayout = grossAmount.subtract(platformFee).setScale(2, java.math.RoundingMode.HALF_UP);

        String ref = "SETTLE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        MarketplaceSettlementRecord settlement = MarketplaceSettlementRecord.builder()
                .settlementReference(ref)
                .orderId(orderId)
                .orderNumber(orderNumber)
                .sellerId(sellerUserId)
                .grossAmount(grossAmount.setScale(2, java.math.RoundingMode.HALF_UP))
                .platformFee(platformFee)
                .taxDeduction(BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP))
                .netPayoutAmount(netPayout)
                .payoutMode(MarketplaceSettlementRecord.PayoutMode.WALLET)
                .status(MarketplaceSettlementRecord.SettlementStatus.PENDING_CLEARANCE)
                .build();

        log.info("Created marketplace settlement entry {} for order {} (gross={}, net={})",
                ref, orderNumber, grossAmount, netPayout);
        return settlementRepository.save(settlement);
    }

    @Transactional
    public MarketplaceSettlementRecord releaseSettlementToSeller(String orderNumber) {
        MarketplaceSettlementRecord settlement = settlementRepository.findByOrderNumber(orderNumber)
                .orElse(null);

        if (settlement == null) {
            log.warn("No settlement entry found for order {}", orderNumber);
            return null;
        }

        if (settlement.getStatus() == MarketplaceSettlementRecord.SettlementStatus.SETTLED) {
            log.info("Settlement {} already settled.", settlement.getSettlementReference());
            return settlement;
        }

        // Credit to Seller's CFBOS Resident Wallet
        try {
            walletEngine.creditWallet(
                    settlement.getSellerId(),
                    settlement.getNetPayoutAmount(),
                    WalletTransactionType.TOPUP,
                    "MARKETPLACE_SETTLEMENT",
                    settlement.getOrderId(),
                    "Marketplace Payout for Order " + settlement.getOrderNumber()
            );

            settlement.setStatus(MarketplaceSettlementRecord.SettlementStatus.SETTLED);
            settlement.setSettledAt(LocalDateTime.now());
            settlement.setPayoutReference("WALLET-CR-" + settlement.getSettlementReference());

            sellerRepository.findByUserId(settlement.getSellerId()).ifPresent(profile -> {
                profile.setTotalOrdersCompleted(profile.getTotalOrdersCompleted() + 1);
                sellerRepository.save(profile);
            });

            publishMarketplaceSettlementPostings(settlement);

            log.info("Successfully settled {} to seller {} wallet", settlement.getNetPayoutAmount(), settlement.getSellerId());
        } catch (Exception ex) {
            log.error("Failed to credit wallet for settlement {}: {}", settlement.getSettlementReference(), ex.getMessage());
            settlement.setStatus(MarketplaceSettlementRecord.SettlementStatus.FAILED);
        }

        return settlementRepository.save(settlement);
    }

    private void publishMarketplaceSettlementPostings(MarketplaceSettlementRecord settlement) {
        if (eventPublisher == null || settlement.getId() == null || settlement.getOrderId() == null
                || marketOrderRepository == null) {
            return;
        }
        Long communityId = marketOrderRepository.findById(settlement.getOrderId())
                .map(o -> o.getCommunity() != null ? o.getCommunity().getId() : null)
                .orElse(null);
        if (communityId == null) {
            return;
        }
        BigDecimal net = settlement.getNetPayoutAmount() != null ? settlement.getNetPayoutAmount() : BigDecimal.ZERO;
        BigDecimal fee = settlement.getPlatformFee() != null ? settlement.getPlatformFee() : BigDecimal.ZERO;
        BigDecimal tax = settlement.getTaxDeduction() != null ? settlement.getTaxDeduction() : BigDecimal.ZERO;
        if (net.add(fee).add(tax).signum() > 0) {
            eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                    com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                            .communityId(communityId)
                            .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.MARKETPLACE)
                            .sourceDocumentType("MARKET_SETTLEMENT_ACCRUED")
                            .sourceDocumentId(settlement.getId())
                            .postingType(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.VENDOR_SETTLEMENT_ACCRUED)
                            .baseAmount(net)
                            .feeAmount(fee)
                            .withholdingTaxAmount(tax)
                            .entryDate(java.time.LocalDate.now())
                            .narration("Marketplace seller settlement accrued: " + settlement.getOrderNumber())
                            .build()));
        }
        if (net.signum() > 0) {
            eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                    com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                            .communityId(communityId)
                            .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.MARKETPLACE)
                            .sourceDocumentType("MARKET_SETTLEMENT_PAID")
                            .sourceDocumentId(settlement.getId())
                            .postingType(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.EXPENSE_PAID)
                            .baseAmount(net)
                            .entryDate(java.time.LocalDate.now())
                            .narration("Marketplace seller payout released: " + settlement.getOrderNumber())
                            .build()));
        }
    }
}
