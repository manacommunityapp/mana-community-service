package com.manacommunity.api.finance.central.service;

import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.dashboard.service.CommunityFinanceDashboardService;
import com.manacommunity.api.cfbos.dashboard.dto.CommunityFinanceSummaryResponse;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.finance.central.dto.CentralFinanceSummaryResponse;
import com.manacommunity.api.finance.entity.SocietyExpense;
import com.manacommunity.api.finance.repository.FinanceInvoiceRepository;
import com.manacommunity.api.finance.repository.SocietyExpenseRepository;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.transactioncore.enums.TransactionDomain;
import com.manacommunity.api.transactioncore.enums.TransactionIntentStatus;
import com.manacommunity.api.transactioncore.repository.TransactionIntentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class CentralFinanceDashboardService {

    private final CommunityFinanceDashboardService cfbosDashboardService;
    private final TransactionIntentRepository intentRepository;
    private final SocietyExpenseRepository societyExpenseRepository;
    private final FinanceInvoiceRepository financeInvoiceRepository;

    @Autowired(required = false)
    private JournalEntryRepository journalEntryRepository;

    @Autowired(required = false)
    private PaymentOrderRepository paymentOrderRepository;

    private static final List<TransactionIntentStatus> CAPTURED_STATUSES =
            List.of(TransactionIntentStatus.CAPTURED, TransactionIntentStatus.SETTLED, TransactionIntentStatus.ESCROW_HELD);

    private static final List<TransactionIntentStatus> SETTLED_STATUSES =
            List.of(TransactionIntentStatus.CAPTURED, TransactionIntentStatus.SETTLED);

    @Transactional(readOnly = true)
    public CentralFinanceSummaryResponse getSummary(Long communityId) {
        log.info("Building central finance dashboard for communityId={}", communityId);

        // ── CFBOS billing module ───────────────────────────────────────────────
        CommunityFinanceSummaryResponse cfbos = cfbosDashboardService.getSummary(communityId);

        // ── Canonical Ledger & Unified Payment Orders by SourceModule ─────────
        Map<SourceModule, BigDecimal> ledgerIncome = loadLedgerGrouped(
                journalEntryRepository != null
                        ? journalEntryRepository.sumPostedIncomeCreditsByCommunityGroupedByModule(communityId)
                        : List.of());
        Map<SourceModule, BigDecimal> ledgerExpenses = loadLedgerGrouped(
                journalEntryRepository != null
                        ? journalEntryRepository.sumPostedExpenseDebitsByCommunityGroupedByModule(communityId)
                        : List.of());
        long ledgerPostedCount = journalEntryRepository != null
                ? journalEntryRepository.countByFiscalYearCommunityIdAndStatus(communityId, JournalEntryStatus.POSTED)
                : 0L;
        Map<SourceModule, BigDecimal> paymentOrdersByModule = loadPaymentOrdersByModule(communityId);

        // ── TransactionCore: by domain (legacy fallback when ledger/orders empty) ──
        BigDecimal sportsTxc = safeSum(
                intentRepository.sumAmountByCommunityIdAndDomainAndStatusIn(communityId, TransactionDomain.SPORTS, SETTLED_STATUSES));
        BigDecimal sportsCollected = resolveModuleCollected(
                SourceModule.SPORTS, ledgerIncome, paymentOrdersByModule, sportsTxc);
        BigDecimal sportsEscrow = safeSum(
                intentRepository.sumEscrowHeldByCommunityIdAndStatus(communityId, TransactionIntentStatus.ESCROW_HELD));
        long sportsEscrowCount = intentRepository.countEscrowHeldByCommunityIdAndStatus(communityId, TransactionIntentStatus.ESCROW_HELD);

        BigDecimal eventsTxc = safeSum(
                intentRepository.sumAmountByCommunityIdAndDomainAndStatusIn(communityId, TransactionDomain.EVENTS, SETTLED_STATUSES));
        BigDecimal eventsCollected = resolveModuleCollected(
                SourceModule.EVENTS, ledgerIncome, paymentOrdersByModule, eventsTxc);
        BigDecimal eventsEscrow = safeSum(
                intentRepository.sumAmountByCommunityIdAndDomainAndStatusIn(communityId, TransactionDomain.EVENTS,
                        List.of(TransactionIntentStatus.ESCROW_HELD)));

        BigDecimal marketplaceTxc = safeSum(
                intentRepository.sumAmountByCommunityIdAndDomainAndStatusIn(communityId, TransactionDomain.MARKETPLACE, SETTLED_STATUSES));
        BigDecimal marketplaceCollected = resolveModuleCollected(
                SourceModule.MARKETPLACE, ledgerIncome, paymentOrdersByModule, marketplaceTxc);

        BigDecimal resourceBookingTxc = safeSum(
                intentRepository.sumAmountByCommunityIdAndDomainAndStatusIn(communityId, TransactionDomain.RESOURCE_BOOKING, SETTLED_STATUSES));
        BigDecimal resourceBookingCollected = resolveModuleCollected(
                SourceModule.RESOURCE_BOOKING, ledgerIncome, paymentOrdersByModule, resourceBookingTxc);

        BigDecimal manaFreshCollected = resolveModuleCollected(
                SourceModule.MANA_FRESH, ledgerIncome, paymentOrdersByModule, BigDecimal.ZERO);
        BigDecimal homeServicesCollected = resolveModuleCollected(
                SourceModule.HOME_SERVICES, ledgerIncome, paymentOrdersByModule, BigDecimal.ZERO);

        // ── Society expenses (community-scoped) ───────────────────────────────
        BigDecimal societyApproved = safeSum(
                societyExpenseRepository.sumAmountByCommunityIdAndStatus(communityId, SocietyExpense.ApprovalStatus.PAID));
        long societyPending = societyExpenseRepository.countByCommunityIdAndStatusIn(communityId,
                List.of(SocietyExpense.ApprovalStatus.PENDING_MAKER,
                        SocietyExpense.ApprovalStatus.PENDING_CHECKER,
                        SocietyExpense.ApprovalStatus.PENDING_APPROVER));

        // ── Finance module invoices (community-scoped) ────────────────────────
        // count() was platform-wide, so one community's dashboard reported every
        // community's invoice total.
        BigDecimal financeOutstanding = safeSum(financeInvoiceRepository.sumOutstandingReceivables(communityId));
        long financeInvoiceCount = financeInvoiceRepository.countByCommunityId(communityId);

        // ── Cross-module rollups ───────────────────────────────────────────────
        BigDecimal maintenanceCollected = cfbos.getTotalCollected() != null ? cfbos.getTotalCollected() : BigDecimal.ZERO;
        BigDecimal modulesCollected = sportsCollected
                .add(eventsCollected)
                .add(marketplaceCollected)
                .add(resourceBookingCollected)
                .add(manaFreshCollected)
                .add(homeServicesCollected);
        BigDecimal totalCollected = maintenanceCollected.add(modulesCollected);

        BigDecimal maintenanceOutstanding = cfbos.getTotalOutstanding() != null ? cfbos.getTotalOutstanding() : BigDecimal.ZERO;
        BigDecimal totalOutstanding = maintenanceOutstanding.add(financeOutstanding);

        BigDecimal cfbosExpenses = cfbos.getTotalExpenses() != null ? cfbos.getTotalExpenses() : BigDecimal.ZERO;
        BigDecimal moduleLedgerExpenses = ledgerExpenses.entrySet().stream()
                .filter(e -> e.getKey() != SourceModule.EXPENSE)
                .map(Map.Entry::getValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalExpenses = cfbosExpenses.add(societyApproved).add(moduleLedgerExpenses);

        BigDecimal totalEscrowHeld = sportsEscrow.add(eventsEscrow);
        BigDecimal netPosition = totalCollected.subtract(totalExpenses);

        return CentralFinanceSummaryResponse.builder()
                .communityId(communityId)
                // Cross-module rollups
                .totalCollected(scale2(totalCollected))
                .totalOutstanding(scale2(totalOutstanding))
                .totalExpenses(scale2(totalExpenses))
                .totalEscrowHeld(scale2(totalEscrowHeld))
                .netPosition(scale2(netPosition))
                // CFBOS maintenance billing
                .maintenanceTotalBilled(cfbos.getTotalBilled() != null ? scale2(cfbos.getTotalBilled()) : BigDecimal.ZERO)
                .maintenanceTotalCollected(scale2(maintenanceCollected))
                .maintenanceTotalOutstanding(scale2(maintenanceOutstanding))
                .maintenanceTotalOverdue(cfbos.getTotalOverdue() != null ? scale2(cfbos.getTotalOverdue()) : BigDecimal.ZERO)
                .maintenancePendingInvoices(cfbos.getPendingInvoices())
                .maintenanceOverdueInvoices(cfbos.getOverdueInvoices())
                // Sports module
                .sportsTotalCollected(scale2(sportsCollected))
                .sportsEscrowHeld(scale2(sportsEscrow))
                .sportsEscrowPendingCount(sportsEscrowCount)
                // Events module
                .eventsTotalCollected(scale2(eventsCollected))
                .eventsEscrowHeld(scale2(eventsEscrow))
                // Marketplace
                .marketplaceTotalCollected(scale2(marketplaceCollected))
                // Resource booking
                .resourceBookingTotalCollected(scale2(resourceBookingCollected))
                // Society expenses
                .societyApprovedExpenses(scale2(societyApproved))
                .societyPendingApprovals(societyPending)
                // Finance module invoices
                .financeInvoicesOutstanding(scale2(financeOutstanding))
                .financeInvoiceCount(financeInvoiceCount)
                // Additional unified ledger modules
                .manaFreshTotalCollected(scale2(manaFreshCollected))
                .homeServicesTotalCollected(scale2(homeServicesCollected))
                .moduleLedgerExpenses(scale2(moduleLedgerExpenses))
                .ledgerPostedEntriesCount(ledgerPostedCount)
                .build();
    }

    private BigDecimal resolveModuleCollected(
            SourceModule module,
            Map<SourceModule, BigDecimal> ledgerIncome,
            Map<SourceModule, BigDecimal> paymentOrdersByModule,
            BigDecimal txcCollected) {
        BigDecimal ledger = safeSum(ledgerIncome.get(module));
        if (ledger.signum() > 0) {
            return ledger;
        }
        BigDecimal orders = safeSum(paymentOrdersByModule.get(module));
        return orders.max(safeSum(txcCollected));
    }

    private Map<SourceModule, BigDecimal> loadLedgerGrouped(List<Object[]> rows) {
        Map<SourceModule, BigDecimal> map = new EnumMap<>(SourceModule.class);
        if (rows == null) return map;
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] instanceof SourceModule module) {
                map.merge(module, safeSum((BigDecimal) row[1]), BigDecimal::add);
            }
        }
        return map;
    }

    private Map<SourceModule, BigDecimal> loadPaymentOrdersByModule(Long communityId) {
        Map<SourceModule, BigDecimal> map = new EnumMap<>(SourceModule.class);
        if (paymentOrderRepository == null) return map;
        List<Object[]> rows = paymentOrderRepository.sumSuccessfulAmountByCommunityGroupedByReferenceType(communityId);
        if (rows == null) return map;
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] instanceof PaymentReferenceType refType) {
                SourceModule module = CanonicalLedgerPostingService.toSourceModule(refType);
                map.merge(module, safeSum((BigDecimal) row[1]), BigDecimal::add);
            }
        }
        return map;
    }

    private BigDecimal safeSum(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private BigDecimal scale2(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
