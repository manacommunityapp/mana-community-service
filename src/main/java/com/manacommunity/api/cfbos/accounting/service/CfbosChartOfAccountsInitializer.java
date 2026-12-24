package com.manacommunity.api.cfbos.accounting.service;

import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.AccountGroup;
import com.manacommunity.api.cfbos.accounting.entity.AccountingPeriod;
import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountGroupRepository;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.AccountingPeriodRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Idempotently provisions a community's canonical CFBOS Chart of Accounts,
 * current Indian Fiscal Year (Apr 1 – Mar 31), and 12 open Accounting Periods.
 *
 * <p>Invoked automatically by {@code CanonicalLedgerPostingService} when a
 * community has not been initialized yet, and explicitly via
 * {@code POST /api/cfbos/v1/accounting/initialize}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CfbosChartOfAccountsInitializer {

    private record SeedAccount(String code, String name, AccountType type, boolean bankAccount) {}

    private static final List<SeedAccount> CANONICAL_ACCOUNTS = List.of(
            new SeedAccount("1001", "Cash in Hand", AccountType.ASSET, false),
            new SeedAccount("1020", "COD Collections with Riders", AccountType.ASSET, false),
            new SeedAccount("1110", "Bank Account", AccountType.ASSET, true),
            new SeedAccount("1200", "Accounts Receivable", AccountType.ASSET, false),
            new SeedAccount("1210", "Partner Commission Receivable", AccountType.ASSET, false),
            new SeedAccount("1220", "Social Circle Pool Clearing", AccountType.ASSET, false),
            new SeedAccount("1310", "Input GST", AccountType.ASSET, false),
            new SeedAccount("2000", "Accounts Payable", AccountType.LIABILITY, false),
            new SeedAccount("2110", "Output CGST", AccountType.LIABILITY, false),
            new SeedAccount("2120", "Output SGST", AccountType.LIABILITY, false),
            new SeedAccount("2130", "TDS Payable", AccountType.LIABILITY, false),
            new SeedAccount("2140", "PF Payable", AccountType.LIABILITY, false),
            new SeedAccount("2150", "ESI Payable", AccountType.LIABILITY, false),
            new SeedAccount("2160", "Professional Tax Payable", AccountType.LIABILITY, false),
            new SeedAccount("2200", "Salaries Payable", AccountType.LIABILITY, false),
            new SeedAccount("2500", "Wallet Advance Liability", AccountType.LIABILITY, false),
            new SeedAccount("2520", "Social Circle Member Pool Obligation", AccountType.LIABILITY, false),
            new SeedAccount("3000", "Society Corpus & Equity", AccountType.EQUITY, false),
            new SeedAccount("4001", "General & Other Income", AccountType.INCOME, false),
            new SeedAccount("4002", "Convenience Fee Income", AccountType.INCOME, false),
            new SeedAccount("4100", "Maintenance Revenue", AccountType.INCOME, false),
            new SeedAccount("4200", "Events Revenue", AccountType.INCOME, false),
            new SeedAccount("4300", "Sports & Tournaments Revenue", AccountType.INCOME, false),
            new SeedAccount("4400", "Marketplace & Commerce Revenue", AccountType.INCOME, false),
            new SeedAccount("4500", "Resource Booking Revenue", AccountType.INCOME, false),
            new SeedAccount("4600", "Social Circles Fee & Clearing Income", AccountType.INCOME, false),
            new SeedAccount("5000", "Operating & General Expenses", AccountType.EXPENSE, false),
            new SeedAccount("5100", "Salaries and Wages", AccountType.EXPENSE, false),
            new SeedAccount("5200", "Events Expenses", AccountType.EXPENSE, false),
            new SeedAccount("5300", "Sports Expenses", AccountType.EXPENSE, false)
    );

    private final AccountRepository accountRepository;
    private final AccountGroupRepository accountGroupRepository;
    private final FiscalYearRepository fiscalYearRepository;
    private final AccountingPeriodRepository accountingPeriodRepository;

    public record InitializationResult(
            Long communityId,
            Long fiscalYearId,
            String fiscalYearName,
            int accountsCreated,
            int periodsCreated
    ) {}

    @Transactional
    public InitializationResult ensureInitialized(Long communityId) {
        if (communityId == null) {
            throw new IllegalArgumentException("communityId is required to initialize CFBOS accounting");
        }

        Map<AccountType, AccountGroup> groups = ensureAccountGroups();

        int periodsCreated = 0;
        FiscalYear fy = fiscalYearRepository.findByIsCurrentTrueAndCommunityId(communityId).orElse(null);
        if (fy == null) {
            LocalDate today = LocalDate.now();
            int startYear = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
            LocalDate fyStart = LocalDate.of(startYear, 4, 1);
            LocalDate fyEnd = LocalDate.of(startYear + 1, 3, 31);
            String fyName = startYear + "-" + String.format("%02d", (startYear + 1) % 100);

            fy = fiscalYearRepository.save(FiscalYear.builder()
                    .communityId(communityId)
                    .name(fyName)
                    .startDate(fyStart)
                    .endDate(fyEnd)
                    .status("OPEN")
                    .isCurrent(true)
                    .build());

            LocalDate periodStart = fyStart;
            for (int i = 1; i <= 12; i++) {
                LocalDate periodEnd = periodStart.plusMonths(1).minusDays(1);
                if (periodEnd.isAfter(fyEnd)) {
                    periodEnd = fyEnd;
                }
                accountingPeriodRepository.save(AccountingPeriod.builder()
                        .fiscalYear(fy)
                        .name(periodStart.getMonth().name() + " " + periodStart.getYear())
                        .startDate(periodStart)
                        .endDate(periodEnd)
                        .periodNumber(i)
                        .status("OPEN")
                        .build());
                periodsCreated++;
                periodStart = periodEnd.plusDays(1);
                if (periodStart.isAfter(fyEnd)) {
                    break;
                }
            }
            log.info("[CFBOS-INIT] Created active FiscalYear {} ({} periods) for community={}",
                    fy.getName(), periodsCreated, communityId);
        }

        int accountsCreated = 0;
        for (SeedAccount spec : CANONICAL_ACCOUNTS) {
            if (accountRepository.findByCommunityIdAndCode(communityId, spec.code()).isEmpty()) {
                accountRepository.save(Account.builder()
                        .communityId(communityId)
                        .code(spec.code())
                        .name(spec.name())
                        .accountType(spec.type())
                        .accountGroup(groups.get(spec.type()))
                        .isSystemAccount(true)
                        .isBankAccount(spec.bankAccount())
                        .isActive(true)
                        .requiresCostCenter(false)
                        .openingBalance(BigDecimal.ZERO)
                        .currentBalance(BigDecimal.ZERO)
                        .build());
                accountsCreated++;
            }
        }
        if (accountsCreated > 0) {
            log.info("[CFBOS-INIT] Provisioned {} canonical accounts for community={}", accountsCreated, communityId);
        }

        return new InitializationResult(communityId, fy.getId(), fy.getName(), accountsCreated, periodsCreated);
    }

    private Map<AccountType, AccountGroup> ensureAccountGroups() {
        Map<AccountType, AccountGroup> map = new EnumMap<>(AccountType.class);
        map.put(AccountType.ASSET, findOrCreateGroup("1000", "Assets", AccountType.ASSET, 1));
        map.put(AccountType.LIABILITY, findOrCreateGroup("2000", "Liabilities", AccountType.LIABILITY, 2));
        map.put(AccountType.EQUITY, findOrCreateGroup("3000", "Equity & Reserves", AccountType.EQUITY, 3));
        map.put(AccountType.INCOME, findOrCreateGroup("4000", "Income", AccountType.INCOME, 4));
        map.put(AccountType.EXPENSE, findOrCreateGroup("5000", "Expenses", AccountType.EXPENSE, 5));
        return map;
    }

    private AccountGroup findOrCreateGroup(String code, String name, AccountType type, int order) {
        return accountGroupRepository.findByCode(code)
                .orElseGet(() -> accountGroupRepository.save(AccountGroup.builder()
                        .code(code)
                        .name(name)
                        .accountType(type)
                        .displayOrder(order)
                        .isSystem(true)
                        .build()));
    }
}
