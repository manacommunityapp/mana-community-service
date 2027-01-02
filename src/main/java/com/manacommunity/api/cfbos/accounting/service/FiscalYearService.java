package com.manacommunity.api.cfbos.accounting.service;

import com.manacommunity.api.cfbos.accounting.dto.FiscalYearDto;
import com.manacommunity.api.cfbos.accounting.dto.TrialBalanceDto;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.AccountingPeriod;
import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import com.manacommunity.api.cfbos.accounting.entity.YearOpeningBalance;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.AccountingPeriodRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.accounting.repository.YearOpeningBalanceRepository;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import com.manacommunity.api.repository.CommunitySettingsRepository;
import com.manacommunity.api.security.AccessRules;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class FiscalYearService {

    private final FiscalYearRepository fiscalYearRepository;
    private final AccountingPeriodRepository accountingPeriodRepository;

    @Autowired(required = false)
    private AccountRepository accountRepository;

    @Autowired(required = false)
    private TrialBalanceService trialBalanceService;

    @Autowired(required = false)
    private YearOpeningBalanceRepository yearOpeningBalanceRepository;

    @Autowired(required = false)
    private CommunitySettingsRepository communitySettingsRepository;

    @Transactional(readOnly = true)
    public List<FiscalYearDto> getAll(Long communityId) {
        return fiscalYearRepository.findByCommunityIdOrderByStartDateDesc(communityId).stream().map(this::toDto).toList();
    }

    @Transactional
    public FiscalYearDto create(FiscalYearDto dto, Long communityId) {
        if (Boolean.TRUE.equals(dto.getIsCurrent())) {
            // Postings go to the society's current year, so there can only be one.
            currentYearOf(communityId).ifPresent(previous -> {
                previous.setIsCurrent(false);
                fiscalYearRepository.save(previous);
            });
        }
        FiscalYear fy = FiscalYear.builder()
                .communityId(communityId)
                .name(dto.getName())
                .startDate(dto.getStartDate())
                .endDate(dto.getEndDate())
                .isCurrent(dto.getIsCurrent() != null ? dto.getIsCurrent() : false)
                .build();
        fy = fiscalYearRepository.save(fy);

        LocalDate periodStart = fy.getStartDate();
        for (int i = 1; i <= 12; i++) {
            LocalDate periodEnd = periodStart.plusMonths(1).minusDays(1);
            if (periodEnd.isAfter(fy.getEndDate())) {
                periodEnd = fy.getEndDate();
            }
            AccountingPeriod period = AccountingPeriod.builder()
                    .fiscalYear(fy)
                    .name(periodStart.getMonth().name() + " " + periodStart.getYear())
                    .startDate(periodStart)
                    .endDate(periodEnd)
                    .periodNumber(i)
                    .build();
            accountingPeriodRepository.save(period);
            periodStart = periodEnd.plusDays(1);
            if (periodStart.isAfter(fy.getEndDate())) break;
        }

        return toDto(fy);
    }

    private Optional<FiscalYear> currentYearOf(Long communityId) {
        return communityId != null ? fiscalYearRepository.findByIsCurrentTrueAndCommunityId(communityId)
                : fiscalYearRepository.findByIsCurrentTrueAndCommunityIdIsNull();
    }

    @Transactional
    public Map<String, Object> closeFiscalYearAndRollover(Long fiscalYearId, Long closedByUserId) {
        FiscalYear fy = fiscalYearRepository.findById(fiscalYearId)
                .filter(year -> AccessRules.isCallersSociety(year.getCommunityId()))
                .orElseThrow(() -> new CfbosResourceNotFoundException("FiscalYear", fiscalYearId));
        if ("CLOSED".equalsIgnoreCase(fy.getStatus())) {
            throw new CfbosException("Fiscal year already closed: " + fy.getName());
        }
        // Each year starts with what the one before it left, so they are closed in order.
        List<FiscalYear> allYears = fiscalYearRepository.findByCommunityIdOrderByStartDateDesc(fy.getCommunityId());
        allYears.stream()
                .filter(year -> year.getStartDate().isBefore(fy.getStartDate()) && !"CLOSED".equalsIgnoreCase(year.getStatus()))
                .reduce((later, earlier) -> earlier)
                .ifPresent(year -> {
                    throw new CfbosException("Close the financial year " + year.getName() + " first.");
                });

        // 1. Close all child accounting periods
        List<AccountingPeriod> periods = accountingPeriodRepository.findByFiscalYearOrderByPeriodNumber(fy);
        LocalDateTime now = LocalDateTime.now();
        for (AccountingPeriod period : periods) {
            if (!"CLOSED".equalsIgnoreCase(period.getStatus())) {
                period.setStatus("CLOSED");
                period.setClosedBy(closedByUserId);
                period.setClosedAt(now);
                accountingPeriodRepository.save(period);
            }
        }

        // 2. Compute closing balances & Net Surplus/Deficit for P&L -> Equity rollover
        BigDecimal netSurplus = BigDecimal.ZERO;
        if (trialBalanceService != null && accountRepository != null) {
            TrialBalanceDto tb = trialBalanceService.generate(fiscalYearId);
            BigDecimal income = BigDecimal.ZERO;
            BigDecimal expense = BigDecimal.ZERO;
            for (TrialBalanceDto.TrialBalanceLine line : tb.getLines()) {
                if (AccountType.INCOME.name().equals(line.getAccountType())) {
                    income = income.add(line.getCreditBalance().subtract(line.getDebitBalance()));
                } else if (AccountType.EXPENSE.name().equals(line.getAccountType())) {
                    expense = expense.add(line.getDebitBalance().subtract(line.getCreditBalance()));
                }
            }
            netSurplus = income.subtract(expense);

            // Roll forward Balance Sheet closing balances into Account.openingBalance for the next year
            Long commId = fy.getCommunityId();
            List<Account> bsAccounts = commId != null
                    ? accountRepository.findByCommunityIdAndIsActiveTrue(commId)
                    : accountRepository.findByIsActiveTrue();
            Map<Long, TrialBalanceDto.TrialBalanceLine> closing = new HashMap<>();
            tb.getLines().forEach(line -> closing.put(line.getAccountId(), line));
            for (Account acct : bsAccounts) {
                if (acct.getAccountType() == AccountType.INCOME || acct.getAccountType() == AccountType.EXPENSE) continue;
                if (yearOpeningBalanceRepository != null) {
                    yearOpeningBalanceRepository.save(YearOpeningBalance.builder()
                            .fiscalYearId(fy.getId()).accountId(acct.getId())
                            .amount(acct.getOpeningBalance() != null ? acct.getOpeningBalance() : BigDecimal.ZERO).build());
                }
                // An account that ended at zero has no line, and starts the next year at zero.
                TrialBalanceDto.TrialBalanceLine line = closing.get(acct.getId());
                BigDecimal debit = line != null ? line.getDebitBalance().subtract(line.getCreditBalance()) : BigDecimal.ZERO;
                acct.setOpeningBalance(acct.getAccountType() == AccountType.ASSET ? debit : debit.negate());
                accountRepository.save(acct);
            }
            if (netSurplus.compareTo(BigDecimal.ZERO) != 0) {
                Account retainedEarnings = bsAccounts.stream()
                        .filter(a -> a.getAccountType() == AccountType.EQUITY)
                        .findFirst().orElse(null);
                if (retainedEarnings != null) {
                    retainedEarnings.setOpeningBalance(retainedEarnings.getOpeningBalance().add(netSurplus));
                    accountRepository.save(retainedEarnings);
                }
            }
        }

        // 3. Mark current FY closed & freeze period in CommunitySettings
        fy.setStatus("CLOSED");
        fy.setIsCurrent(false);
        fy.setClosedBy(closedByUserId);
        fy.setClosedAt(now);
        fiscalYearRepository.save(fy);

        if (communitySettingsRepository != null && fy.getCommunityId() != null) {
            communitySettingsRepository.findByCommunityId(fy.getCommunityId()).ifPresent(settings -> {
                if (settings.getAccountingFreezeDate() == null || settings.getAccountingFreezeDate().isBefore(fy.getEndDate())) {
                    settings.setAccountingFreezeDate(fy.getEndDate());
                    settings.setAccountingFreezeNote("Auto-frozen on fiscal year close: " + fy.getName());
                    communitySettingsRepository.save(settings);
                }
            });
        }

        // 4. Open successor FiscalYear if missing
        LocalDate nextStart = fy.getEndDate().plusDays(1);
        LocalDate nextEnd = nextStart.plusYears(1).minusDays(1);
        String nextName = nextStart.getYear() + "-" + String.valueOf(nextEnd.getYear()).substring(2);
        boolean noCurrentYear = currentYearOf(fy.getCommunityId()).isEmpty();
        // Found by its dates: its name can be anything.
        FiscalYear nextFy = allYears.stream()
                .filter(year -> !year.getStartDate().isAfter(nextStart) && !year.getEndDate().isBefore(nextStart))
                .findFirst()
                .orElseGet(() -> {
                    FiscalYear created = FiscalYear.builder()
                            .communityId(fy.getCommunityId())
                            .name(nextName)
                            .startDate(nextStart)
                            .endDate(nextEnd)
                            .status("OPEN")
                            .isCurrent(noCurrentYear)
                            .build();
                    FiscalYearDto dto = create(toDto(created), fy.getCommunityId());
                    return fiscalYearRepository.findById(dto.getId()).orElse(created);
                });
        if (noCurrentYear && !Boolean.TRUE.equals(nextFy.getIsCurrent())) {
            nextFy.setIsCurrent(true);
            fiscalYearRepository.save(nextFy);
        }

        return Map.of(
                "closedFiscalYearId", fy.getId(),
                "closedFiscalYearName", fy.getName(),
                "netSurplusTransferredToEquity", netSurplus,
                "nextFiscalYearId", nextFy.getId() != null ? nextFy.getId() : 0L,
                "nextFiscalYearName", nextFy.getName(),
                "periodsClosed", periods.size()
        );
    }

    private FiscalYearDto toDto(FiscalYear e) {
        return FiscalYearDto.builder()
                .id(e.getId()).name(e.getName())
                .startDate(e.getStartDate()).endDate(e.getEndDate())
                .status(e.getStatus()).isCurrent(e.getIsCurrent())
                .build();
    }
}
