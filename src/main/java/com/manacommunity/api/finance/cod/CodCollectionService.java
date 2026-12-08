package com.manacommunity.api.finance.cod;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PaymentChannel;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.exception.InvalidInputException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Manages the full lifecycle of Cash-on-Delivery (COD) collections:
 * 1) Delivery completed -> DR 1020 (COD Collections with Riders) / CR Module Revenue
 * 2) Rider cash hand-in (reconciled against expected total; flags shortages) -> DR 1001 (Cash in Hand) / CR 1020
 * 3) Bank deposit by office -> DR 1110 (Bank Account) / CR 1001 (Cash in Hand)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CodCollectionService {

    private final CodCollectionRepository repository;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    public record RemitResult(
            String batchRef,
            BigDecimal expectedTotal,
            BigDecimal remittedTotal,
            BigDecimal varianceAmount,
            int recordCount
    ) {}

    public record DepositResult(
            String bankDepositRef,
            BigDecimal depositedTotal,
            int recordCount
    ) {}

    public record CodSummary(
            BigDecimal pendingWithRiders,
            long pendingWithRidersCount,
            BigDecimal readyForBankDeposit,
            long readyForBankDepositCount,
            BigDecimal totalShortageVariance,
            BigDecimal depositedToBankTotal,
            List<CodCollectionRecord> records
    ) {}

    /** Idempotently records a COD delivery cash pickup and posts to 1020 COD Collections with Riders. */
    @Transactional
    public CodCollectionRecord recordCodCollected(
            Long communityId,
            String orderDomain,
            Long orderId,
            String orderReference,
            Long riderUserId,
            String riderName,
            Long deliveryBatchId,
            BigDecimal amount) {
        if (communityId == null || orderDomain == null || orderId == null
                || amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        String normalizedDomain = orderDomain.trim().toUpperCase();
        Optional<CodCollectionRecord> existing = repository.findByOrderDomainAndOrderId(normalizedDomain, orderId);
        if (existing.isPresent()) {
            return existing.get();
        }

        CodCollectionRecord saved = repository.save(CodCollectionRecord.builder()
                .communityId(communityId)
                .orderDomain(normalizedDomain)
                .orderId(orderId)
                .orderReference(orderReference)
                .riderUserId(riderUserId)
                .riderName(riderName)
                .deliveryBatchId(deliveryBatchId)
                .expectedAmount(amount)
                .collectedAmount(amount)
                .remittedAmount(BigDecimal.ZERO)
                .varianceAmount(BigDecimal.ZERO)
                .status(CodCollectionRecord.Status.COLLECTED_BY_RIDER)
                .collectedAt(LocalDateTime.now())
                .build());

        if (eventPublisher != null) {
            SourceModule module = switch (normalizedDomain) {
                case "FRESH", "FOOD_ORDER", "FOOD_GROCERY" -> SourceModule.MANA_FRESH;
                default -> SourceModule.MARKETPLACE;
            };
            String refLabel = orderReference != null ? orderReference : (normalizedDomain + "#" + orderId);
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(communityId)
                    .sourceModule(module)
                    .sourceDocumentType("COD_DELIVERY_" + normalizedDomain)
                    .sourceDocumentId(orderId)
                    .postingType(PostingType.PAYMENT_CAPTURED)
                    .paymentChannel(PaymentChannel.COD_RIDER)
                    .baseAmount(amount)
                    .entryDate(LocalDate.now())
                    .narration("COD collected on delivery for " + refLabel
                            + (riderName != null ? " by " + riderName : ""))
                    .build()));
        }
        return saved;
    }

    /** Reconciles rider cash hand-in against expected manifest COD amounts, flagging any shortage or excess. */
    @Transactional
    public RemitResult remitRiderBatch(
            Long communityId,
            List<Long> recordIds,
            BigDecimal cashHandedIn,
            String verifiedByName,
            String notes) {
        if (recordIds == null || recordIds.isEmpty()) {
            throw new InvalidInputException("Select at least one COD delivery record to remit.");
        }
        if (cashHandedIn == null || cashHandedIn.signum() < 0) {
            throw new InvalidInputException("Handed-in cash cannot be negative.");
        }

        List<CodCollectionRecord> records = repository.findAllById(recordIds).stream()
                .filter(r -> communityId.equals(r.getCommunityId())
                        && r.getStatus() == CodCollectionRecord.Status.COLLECTED_BY_RIDER)
                .toList();
        if (records.size() != recordIds.size()) {
            throw new InvalidInputException("One or more COD records are invalid or already remitted.");
        }

        BigDecimal expectedTotal = records.stream()
                .map(CodCollectionRecord::getExpectedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal variance = cashHandedIn.subtract(expectedTotal);
        if (variance.signum() != 0 && (notes == null || notes.isBlank())) {
            throw new InvalidInputException("COD hand-in differs from expected Rs " + expectedTotal.toPlainString()
                    + " by Rs " + variance.abs().toPlainString()
                    + (variance.signum() < 0 ? " (short)" : " (extra)") + ". Provide an explanation note.");
        }

        String batchRef = "COD-HANDIN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        LocalDateTime now = LocalDateTime.now();
        String trimmedNote = trimNote(notes);
        BigDecimal remainingCash = cashHandedIn;

        for (int i = 0; i < records.size(); i++) {
            CodCollectionRecord rec = records.get(i);
            boolean last = (i == records.size() - 1);
            BigDecimal remitted = last ? remainingCash : remainingCash.min(rec.getExpectedAmount());
            remainingCash = remainingCash.subtract(remitted);
            BigDecimal recVariance = remitted.subtract(rec.getExpectedAmount());

            rec.setRemittedAmount(remitted);
            rec.setVarianceAmount(recVariance);
            rec.setStatus(recVariance.signum() < 0
                    ? CodCollectionRecord.Status.VERIFIED_SHORT
                    : CodCollectionRecord.Status.REMITTED_TO_HUB);
            rec.setRemittedAt(now);
            rec.setVerifiedBy(verifiedByName);
            rec.setRemittanceBatchRef(batchRef);
            if (trimmedNote != null) {
                rec.setNotes(trimmedNote);
            }
            repository.save(rec);
        }

        if (eventPublisher != null && cashHandedIn.signum() > 0) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(communityId)
                    .sourceModule(SourceModule.TREASURY)
                    .sourceDocumentType("COD_HANDIN")
                    .sourceDocumentId(deterministicId(batchRef))
                    .postingType(PostingType.COD_REMITTED_TO_OFFICE)
                    .paymentChannel(PaymentChannel.CASH)
                    .baseAmount(cashHandedIn)
                    .entryDate(LocalDate.now())
                    .narration("COD rider cash hand-in " + batchRef
                            + (variance.signum() < 0 ? " (SHORT Rs " + variance.abs().toPlainString() + ")" : ""))
                    .build()));
        }

        log.info("[COD] Remitted batch={} community={} expected={} handedIn={} variance={}",
                batchRef, communityId, expectedTotal, cashHandedIn, variance);
        return new RemitResult(batchRef, expectedTotal, cashHandedIn, variance, records.size());
    }

    /** Records bank deposit of verified COD cash (DR 1110 Bank / CR 1001 Cash in Hand). */
    @Transactional
    public DepositResult depositToBank(
            Long communityId,
            List<Long> recordIds,
            String bankDepositRef,
            String notes) {
        if (recordIds == null || recordIds.isEmpty()) {
            throw new InvalidInputException("Select at least one remitted COD record to deposit.");
        }
        String depositRef = (bankDepositRef != null && !bankDepositRef.isBlank())
                ? bankDepositRef.trim()
                : "DEP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        List<CodCollectionRecord> records = repository.findAllById(recordIds).stream()
                .filter(r -> communityId.equals(r.getCommunityId())
                        && (r.getStatus() == CodCollectionRecord.Status.REMITTED_TO_HUB
                        || r.getStatus() == CodCollectionRecord.Status.VERIFIED_SHORT))
                .toList();
        if (records.size() != recordIds.size()) {
            throw new InvalidInputException("One or more COD records are not ready for bank deposit.");
        }

        LocalDateTime now = LocalDateTime.now();
        BigDecimal total = BigDecimal.ZERO;
        String trimmedNote = trimNote(notes);
        for (CodCollectionRecord rec : records) {
            total = total.add(rec.getRemittedAmount() != null ? rec.getRemittedAmount() : BigDecimal.ZERO);
            rec.setStatus(CodCollectionRecord.Status.DEPOSITED_TO_BANK);
            rec.setBankDepositRef(depositRef);
            rec.setDepositedAt(now);
            if (trimmedNote != null) {
                rec.setNotes(trimmedNote);
            }
            repository.save(rec);
        }

        if (eventPublisher != null && total.signum() > 0) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(communityId)
                    .sourceModule(SourceModule.TREASURY)
                    .sourceDocumentType("COD_BANK_DEPOSIT")
                    .sourceDocumentId(deterministicId(depositRef))
                    .postingType(PostingType.CASH_DEPOSITED_TO_BANK)
                    .paymentChannel(PaymentChannel.BANK)
                    .baseAmount(total)
                    .entryDate(LocalDate.now())
                    .narration("COD cash deposited to bank ref=" + depositRef)
                    .build()));
        }

        return new DepositResult(depositRef, total, records.size());
    }

    @Transactional(readOnly = true)
    public CodSummary summary(Long communityId, CodCollectionRecord.Status filterStatus) {
        List<CodCollectionRecord> all = repository.findByCommunityIdOrderByCollectedAtDesc(communityId);
        BigDecimal pendingWithRiders = BigDecimal.ZERO;
        long pendingWithRidersCount = 0;
        BigDecimal readyForDeposit = BigDecimal.ZERO;
        long readyForDepositCount = 0;
        BigDecimal totalShortage = BigDecimal.ZERO;
        BigDecimal depositedTotal = BigDecimal.ZERO;

        for (CodCollectionRecord r : all) {
            if (r.getVarianceAmount() != null && r.getVarianceAmount().signum() < 0) {
                totalShortage = totalShortage.add(r.getVarianceAmount().abs());
            }
            switch (r.getStatus()) {
                case COLLECTED_BY_RIDER -> {
                    pendingWithRiders = pendingWithRiders.add(r.getExpectedAmount());
                    pendingWithRidersCount++;
                }
                case REMITTED_TO_HUB, VERIFIED_SHORT -> {
                    readyForDeposit = readyForDeposit.add(r.getRemittedAmount());
                    readyForDepositCount++;
                }
                case DEPOSITED_TO_BANK -> depositedTotal = depositedTotal.add(r.getRemittedAmount());
            }
        }

        List<CodCollectionRecord> filtered = filterStatus == null
                ? all
                : all.stream().filter(r -> r.getStatus() == filterStatus).toList();
        return new CodSummary(pendingWithRiders, pendingWithRidersCount, readyForDeposit, readyForDepositCount,
                totalShortage, depositedTotal, filtered);
    }

    private static String trimNote(String notes) {
        if (notes == null || notes.isBlank()) return null;
        String t = notes.trim();
        return t.length() > 300 ? t.substring(0, 300) : t;
    }

    private static long deterministicId(String key) {
        long h = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        return h == Long.MIN_VALUE ? 1L : Math.abs(h);
    }
}
