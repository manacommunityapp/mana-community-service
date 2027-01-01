package com.manacommunity.api.cfbos.accounting.engine;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.service.CfbosChartOfAccountsInitializer;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Single canonical posting facade over {@link AccountingEngine}.
 *
 * <p>All business modules (finance, events, sports, marketplace, fresh, home services,
 * social circles, bookings, and gateway settlement listeners) route financial postings
 * through this service so every transaction lands in {@code cfbos_journal_entry} with:
 * <ul>
 *   <li>Community-scoped account resolution (with global fallback)</li>
 *   <li>Consistent {@link SourceModule} attribution</li>
 *   <li>Idempotency via {@code (sourceModule, sourceDocumentType, sourceDocumentId)}</li>
 *   <li>Strictly balanced double-entry lines</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CanonicalLedgerPostingService {

    private final AccountingEngine accountingEngine;
    private final AccountRepository accountRepository;

    @Autowired(required = false)
    private CfbosChartOfAccountsInitializer chartOfAccountsInitializer;

    @Value("${app.cfbos.ledger.bank-account-code:1110}")
    private String configuredBankAccountCode = "1110";

    @Value("${app.cfbos.ledger.income-account-code:4001}")
    private String configuredIncomeAccountCode = "4001";

    @Value("${app.cfbos.ledger.fee-income-account-code:4002}")
    private String configuredFeeIncomeAccountCode = "4002";

    /**
     * Posts a balanced journal entry to {@link AccountingEngine}, returning {@link Optional#empty()}
     * if the command has no positive amount or if the target community's Chart of Accounts /
     * active Fiscal Year has not been initialized yet.
     */
    @Transactional
    public Optional<JournalEntry> postOrSkipIfUninitialized(FinancialPostingCommand command) {
        validateCommand(command);
        BigDecimal base = nonNegative(command.getBaseAmount());
        BigDecimal tax = nonNegative(command.getTaxAmount());
        BigDecimal fee = nonNegative(command.getFeeAmount());
        BigDecimal tds = nonNegative(command.getWithholdingTaxAmount());
        BigDecimal gross = base.add(tax).add(fee).add(tds);
        if (gross.signum() <= 0) {
            return Optional.empty();
        }
        if (chartOfAccountsInitializer != null) {
            chartOfAccountsInitializer.ensureInitialized(command.getCommunityId());
        }

        Optional<List<JournalEntryRequest.LineRequest>> linesOpt = buildLines(command, base, tax, fee, tds, gross);
        if (linesOpt.isEmpty()) {
            return Optional.empty();
        }

        LocalDate entryDate = command.getEntryDate() != null ? command.getEntryDate() : LocalDate.now();
        String narration = (command.getNarration() != null && !command.getNarration().isBlank())
                ? command.getNarration()
                : command.getSourceModule().name() + " " + command.getPostingType().name()
                  + " #" + command.getSourceDocumentId();

        JournalEntryRequest request = JournalEntryRequest.builder()
                .communityId(command.getCommunityId())
                .entryDate(entryDate)
                .narration(narration)
                .sourceModule(command.getSourceModule())
                .sourceDocumentType(command.getSourceDocumentType())
                .sourceDocumentId(command.getSourceDocumentId())
                .lines(linesOpt.get())
                .build();

        try {
            JournalEntry posted = accountingEngine.createAndPostJournalEntry(request);
            log.info("[CANONICAL-LEDGER] Posted JE={} module={} doc={}:{} community={}",
                    posted.getEntryNumber(), command.getSourceModule(),
                    command.getSourceDocumentType(), command.getSourceDocumentId(),
                    command.getCommunityId());
            return Optional.of(posted);
        } catch (CfbosException ex) {
            log.warn("[CANONICAL-LEDGER] Skipping posting for {}:{} community={} ({})",
                    command.getSourceDocumentType(), command.getSourceDocumentId(),
                    command.getCommunityId(), ex.getMessage());
            return Optional.empty();
        }
    }

    /** Maps a unified {@link PaymentReferenceType} to its canonical {@link SourceModule}. */
    public static SourceModule toSourceModule(PaymentReferenceType referenceType) {
        if (referenceType == null) {
            return SourceModule.PAYMENT;
        }
        return switch (referenceType) {
            case MAINTENANCE_BILL -> SourceModule.MAINTENANCE;
            case EVENT_REGISTRATION, POOJA_BOOKING -> SourceModule.EVENTS;
            case SPORTS_REGISTRATION -> SourceModule.SPORTS;
            case AMENITY_BOOKING -> SourceModule.RESOURCE_BOOKING;
            case MARKETPLACE_ORDER, MARKET_LISTING_ORDER -> SourceModule.MARKETPLACE;
            case FOOD_ORDER, FOOD_GROCERY_ORDER -> SourceModule.MANA_FRESH;
            case HOME_SERVICE, VENDOR_BOOKING, VEHICLE_CARE_BOOKING, VEHICLE_CARE_PLAN -> SourceModule.HOME_SERVICES;
            case TRIP_SETTLEMENT -> SourceModule.TRIPS;
            case KITTY_VENDOR_BOOKING, KITTY_EXPENSE_SHARE -> SourceModule.SOCIAL_CIRCLES;
            case HEALTH_BOOKING, BBPS_BILL, MANUAL -> SourceModule.PAYMENT;
            case MANA_PAY_TOPUP -> SourceModule.TREASURY;
        };
    }

    private Optional<List<JournalEntryRequest.LineRequest>> buildLines(
            FinancialPostingCommand cmd,
            BigDecimal base,
            BigDecimal tax,
            BigDecimal fee,
            BigDecimal tds,
            BigDecimal gross) {

        Long communityId = cmd.getCommunityId();
        String narration = cmd.getNarration() != null ? cmd.getNarration() : cmd.getSourceDocumentType();
        List<JournalEntryRequest.LineRequest> lines = new ArrayList<>();

        switch (cmd.getPostingType()) {
            case RECEIVABLE_INVOICE_ISSUED -> {
                Optional<String> ar = resolveAccount(communityId, "1200", "1100");
                Optional<String> rev = resolveRevenueAccount(communityId, cmd.getSourceModule());
                if (ar.isEmpty() || rev.isEmpty()) {
                    logMissingAccounts(cmd, "AR/Revenue");
                    return Optional.empty();
                }
                Optional<String> outTax = tax.signum() > 0 ? resolveAccount(communityId, "2110", "2120") : Optional.empty();
                BigDecimal creditBase = outTax.isPresent() ? base : base.add(tax);
                lines.add(debit(ar.get(), gross, narration, cmd));
                lines.add(credit(rev.get(), creditBase, narration, cmd));
                if (outTax.isPresent()) {
                    lines.add(credit(outTax.get(), tax, "Output tax: " + narration, cmd));
                }
            }
            case PAYMENT_CAPTURED -> {
                Optional<String> bank = resolveSettlementAccount(cmd);
                // Money added to a resident's wallet is held for them: a liability, never income.
                Optional<String> creditTarget = cmd.isCreditWalletLiability()
                        ? resolveAccount(communityId, "2500")
                        : cmd.isClearReceivable()
                        ? resolveAccount(communityId, "1200", "1100")
                                .or(() -> resolveRevenueAccount(communityId, cmd.getSourceModule()))
                        : resolveRevenueAccount(communityId, cmd.getSourceModule());
                if (bank.isEmpty() || creditTarget.isEmpty()) {
                    logMissingAccounts(cmd, "Settlement/CreditTarget");
                    return Optional.empty();
                }
                Optional<String> feeAcc = fee.signum() > 0 ? resolveFeeAccount(communityId) : Optional.empty();
                BigDecimal mainCredit = feeAcc.isPresent() ? base.add(tax) : gross;
                lines.add(debit(bank.get(), gross, narration, cmd));
                lines.add(credit(creditTarget.get(), mainCredit, narration, cmd));
                if (feeAcc.isPresent()) {
                    lines.add(credit(feeAcc.get(), fee, "Convenience fee: " + narration, cmd));
                }
            }
            case PAYABLE_INVOICE_ISSUED, EXPENSE_INCURRED -> {
                Optional<String> exp = resolveExpenseAccount(communityId, cmd.getSourceModule());
                Optional<String> ap = resolveAccount(communityId, "2000", "2100");
                if (exp.isEmpty() || ap.isEmpty()) {
                    logMissingAccounts(cmd, "Expense/AP");
                    return Optional.empty();
                }
                Optional<String> inTax = tax.signum() > 0 ? resolveAccount(communityId, "1310") : Optional.empty();
                BigDecimal debitBase = inTax.isPresent() ? base : base.add(tax);
                lines.add(debit(exp.get(), debitBase, narration, cmd));
                if (inTax.isPresent()) {
                    lines.add(debit(inTax.get(), tax, "Input tax: " + narration, cmd));
                }
                lines.add(credit(ap.get(), base.add(tax), narration, cmd));
            }
            case PAYROLL_ACCRUED -> {
                FinancialPostingCommand.PayrollAmounts p = cmd.getPayroll();
                if (p == null) {
                    logMissingAccounts(cmd, "payroll amounts");
                    return Optional.empty();
                }
                Optional<String> wages = resolveAccount(communityId, "5100", "5000", "6000");
                Optional<String> salaryPayable = resolveAccount(communityId, "2200", "2000", "2100");
                Optional<String> pfPayable = resolveAccount(communityId, "2140", "2000", "2100");
                Optional<String> esiPayable = resolveAccount(communityId, "2150", "2000", "2100");
                Optional<String> ptPayable = resolveAccount(communityId, "2160", "2000", "2100");
                Optional<String> tdsPayable = resolveAccount(communityId, "2130", "2000", "2100");
                if (wages.isEmpty() || salaryPayable.isEmpty() || pfPayable.isEmpty() || esiPayable.isEmpty()
                        || ptPayable.isEmpty() || tdsPayable.isEmpty()) {
                    logMissingAccounts(cmd, "Payroll(Wages/Payables)");
                    return Optional.empty();
                }
                lines.add(debit(wages.get(), p.salaryCost(), "Salaries and employer contributions: " + narration, cmd));
                addCredit(lines, salaryPayable.get(), p.salaryPayable(), "Net salaries payable: " + narration, cmd);
                addCredit(lines, pfPayable.get(), PayrollSum.of(p.pf(), p.employerPf()), "PF payable: " + narration, cmd);
                addCredit(lines, esiPayable.get(), PayrollSum.of(p.esi(), p.employerEsi()), "ESI payable: " + narration, cmd);
                addCredit(lines, ptPayable.get(), FinancialPostingCommand.PayrollAmounts.nz(p.professionalTax()),
                        "Professional tax payable: " + narration, cmd);
                addCredit(lines, tdsPayable.get(), FinancialPostingCommand.PayrollAmounts.nz(p.tds()),
                        "TDS on salaries payable: " + narration, cmd);
            }
            case PAYROLL_PAID -> {
                FinancialPostingCommand.PayrollAmounts p = cmd.getPayroll();
                Optional<String> salaryPayable = resolveAccount(communityId, "2200", "2000", "2100");
                Optional<String> ap = resolveAccount(communityId, "2000", "2100");
                Optional<String> bank = resolveSettlementAccount(cmd);
                if (p == null || salaryPayable.isEmpty() || ap.isEmpty() || bank.isEmpty()) {
                    logMissingAccounts(cmd, "Payroll(SalariesPayable/AP/Settlement)");
                    return Optional.empty();
                }
                lines.add(debit(salaryPayable.get(), p.salaryPayable(), "Salaries paid: " + narration, cmd));
                if (FinancialPostingCommand.PayrollAmounts.nz(p.reimbursements()).signum() > 0) {
                    lines.add(debit(ap.get(), p.reimbursements(), "Reimbursements paid with salary: " + narration, cmd));
                }
                lines.add(credit(bank.get(), FinancialPostingCommand.PayrollAmounts.nz(p.netPay()), narration, cmd));
            }
            case PAYABLE_INVOICE_PAID, EXPENSE_PAID -> {
                Optional<String> ap = resolveAccount(communityId, "2000", "2100");
                Optional<String> bank = resolveSettlementAccount(cmd);
                if (ap.isEmpty() || bank.isEmpty()) {
                    logMissingAccounts(cmd, "AP/Settlement");
                    return Optional.empty();
                }
                BigDecimal total = base.add(tax);
                lines.add(debit(ap.get(), total, narration, cmd));
                lines.add(credit(bank.get(), total, narration, cmd));
            }
            case PAYMENT_REVERSED -> {
                Optional<String> bank = resolveSettlementAccount(cmd);
                Optional<String> debitTarget = cmd.isClearReceivable()
                        ? resolveAccount(communityId, "1200", "1100")
                                .or(() -> resolveRevenueAccount(communityId, cmd.getSourceModule()))
                        : resolveRevenueAccount(communityId, cmd.getSourceModule());
                if (bank.isEmpty() || debitTarget.isEmpty()) {
                    logMissingAccounts(cmd, "DebitTarget/Settlement");
                    return Optional.empty();
                }
                BigDecimal total = base.add(tax).add(fee);
                lines.add(debit(debitTarget.get(), total, narration, cmd));
                lines.add(credit(bank.get(), total, narration, cmd));
            }
            case RECEIVABLE_CREDIT_NOTE -> {
                Optional<String> rev = resolveRevenueAccount(communityId, cmd.getSourceModule());
                Optional<String> ar = resolveAccount(communityId, "1200", "1100");
                if (rev.isEmpty() || ar.isEmpty()) {
                    logMissingAccounts(cmd, "Revenue/AR");
                    return Optional.empty();
                }
                BigDecimal total = base.add(tax);
                lines.add(debit(rev.get(), total, narration, cmd));
                lines.add(credit(ar.get(), total, narration, cmd));
            }
            case COD_REMITTED_TO_OFFICE -> {
                Optional<String> cash = resolveCashAccount(communityId);
                Optional<String> codRider = resolveCodRiderAccount(communityId);
                if (cash.isEmpty() || codRider.isEmpty()) {
                    logMissingAccounts(cmd, "Cash/CODRider");
                    return Optional.empty();
                }
                BigDecimal total = base.add(tax);
                lines.add(debit(cash.get(), total, narration, cmd));
                lines.add(credit(codRider.get(), total, narration, cmd));
            }
            case CASH_DEPOSITED_TO_BANK -> {
                Optional<String> bank = resolveBankAccount(communityId);
                Optional<String> cash = resolveCashAccount(communityId);
                if (bank.isEmpty() || cash.isEmpty()) {
                    logMissingAccounts(cmd, "Bank/Cash");
                    return Optional.empty();
                }
                BigDecimal total = base.add(tax);
                lines.add(debit(bank.get(), total, narration, cmd));
                lines.add(credit(cash.get(), total, narration, cmd));
            }
            case PARTNER_COMMISSION_ACCRUED -> {
                Optional<String> partnerAr = resolvePartnerReceivableAccount(communityId);
                Optional<String> feeAcc = resolveFeeAccount(communityId);
                if (partnerAr.isEmpty() || feeAcc.isEmpty()) {
                    logMissingAccounts(cmd, "PartnerReceivable/FeeIncome");
                    return Optional.empty();
                }
                BigDecimal commission = base.add(fee);
                lines.add(debit(partnerAr.get(), commission, narration, cmd));
                lines.add(credit(feeAcc.get(), commission, narration, cmd));
            }
            case VENDOR_SETTLEMENT_ACCRUED -> {
                Optional<String> exp = resolveExpenseAccount(communityId, cmd.getSourceModule());
                Optional<String> ap = base.signum() > 0 ? resolveAccount(communityId, "2000", "2100") : Optional.empty();
                Optional<String> feeAcc = fee.signum() > 0 ? resolveFeeAccount(communityId) : Optional.empty();
                Optional<String> gstAcc = tax.signum() > 0 ? resolveAccount(communityId, "2110", "2120") : Optional.empty();
                Optional<String> tdsAcc = tds.signum() > 0 ? resolveAccount(communityId, "2130", "2110", "2000") : Optional.empty();
                if (exp.isEmpty()
                        || (base.signum() > 0 && ap.isEmpty())
                        || (fee.signum() > 0 && feeAcc.isEmpty())
                        || (tax.signum() > 0 && gstAcc.isEmpty())
                        || (tds.signum() > 0 && tdsAcc.isEmpty())) {
                    logMissingAccounts(cmd, "VendorSettlement(Expense/AP/Fee/Tax)");
                    return Optional.empty();
                }
                BigDecimal totalGross = base.add(fee).add(tax).add(tds);
                lines.add(debit(exp.get(), totalGross, narration, cmd));
                if (ap.isPresent()) {
                    lines.add(credit(ap.get(), base, "Vendor payable: " + narration, cmd));
                }
                if (feeAcc.isPresent()) {
                    lines.add(credit(feeAcc.get(), fee, "Platform commission: " + narration, cmd));
                }
                if (gstAcc.isPresent()) {
                    lines.add(credit(gstAcc.get(), tax, "GST on commission: " + narration, cmd));
                }
                if (tdsAcc.isPresent()) {
                    lines.add(credit(tdsAcc.get(), tds, "TDS u/s 194-O payable: " + narration, cmd));
                }
            }
            case KITTY_CONTRIBUTION_RECORDED -> {
                Optional<String> poolClearing = resolveAccount(communityId, "1220", "1210", "1200");
                Optional<String> poolLiability = resolveAccount(communityId, "2520", "2500", "2000");
                if (poolClearing.isEmpty() || poolLiability.isEmpty()) {
                    logMissingAccounts(cmd, "SocialCirclePool(Clearing/Liability)");
                    return Optional.empty();
                }
                BigDecimal amount = base.add(fee);
                lines.add(debit(poolClearing.get(), amount, narration, cmd));
                lines.add(credit(poolLiability.get(), amount, narration, cmd));
            }
            case KITTY_PAYOUT_RECORDED -> {
                Optional<String> poolLiability = resolveAccount(communityId, "2520", "2500", "2000");
                Optional<String> poolClearing = resolveAccount(communityId, "1220", "1210", "1200");
                if (poolLiability.isEmpty() || poolClearing.isEmpty()) {
                    logMissingAccounts(cmd, "SocialCirclePool(Liability/Clearing)");
                    return Optional.empty();
                }
                BigDecimal amount = base.add(fee);
                lines.add(debit(poolLiability.get(), amount, narration, cmd));
                lines.add(credit(poolClearing.get(), amount, narration, cmd));
            }
        }
        return Optional.of(lines);
    }

    private Optional<String> resolveSettlementAccount(FinancialPostingCommand cmd) {
        Long communityId = cmd.getCommunityId();
        FinancialPostingCommand.PaymentChannel channel = cmd.getPaymentChannel() != null
                ? cmd.getPaymentChannel()
                : FinancialPostingCommand.PaymentChannel.BANK;
        return switch (channel) {
            case CASH -> resolveCashAccount(communityId);
            case COD_RIDER -> resolveCodRiderAccount(communityId);
            case PARTNER_RECEIVABLE -> resolvePartnerReceivableAccount(communityId);
            case BANK -> resolveBankAccount(communityId);
        };
    }

    private Optional<String> resolveBankAccount(Long communityId) {
        return resolveAccount(communityId, configuredBankAccountCode, "1110", "1010", "1001", "1000");
    }

    private Optional<String> resolveCashAccount(Long communityId) {
        return resolveAccount(communityId, "1001", "1000", "1110");
    }

    private Optional<String> resolveCodRiderAccount(Long communityId) {
        return resolveAccount(communityId, "1020", "1001", "1110");
    }

    private Optional<String> resolvePartnerReceivableAccount(Long communityId) {
        return resolveAccount(communityId, "1210", "1200", "1100");
    }

    private Optional<String> resolveFeeAccount(Long communityId) {
        return resolveAccount(communityId, configuredFeeIncomeAccountCode, "4002", "4100", "4001", "4000");
    }

    private Optional<String> resolveRevenueAccount(Long communityId, SourceModule module) {
        return switch (module) {
            case BILLING, MAINTENANCE -> resolveAccount(communityId, "4100", configuredIncomeAccountCode, "4001", "4000");
            case EVENTS -> resolveAccount(communityId, "4200", configuredIncomeAccountCode, "4001", "4100", "4000");
            case SPORTS -> resolveAccount(communityId, "4300", configuredIncomeAccountCode, "4001", "4100", "4000");
            case MARKETPLACE -> resolveAccount(communityId, "4400", configuredIncomeAccountCode, "4001", "4100", "4000");
            case RESOURCE_BOOKING -> resolveAccount(communityId, "4500", configuredIncomeAccountCode, "4001", "4100", "4000");
            case SOCIAL_CIRCLES -> resolveAccount(communityId, "4600", configuredIncomeAccountCode, "4001", "4100", "4000");
            default -> resolveAccount(communityId, configuredIncomeAccountCode, "4001", "4100", "4000");
        };
    }

    /** Adds a credit line only when the amount is positive (payroll runs often have no ESI or TDS). */
    private void addCredit(List<JournalEntryRequest.LineRequest> lines, String account, BigDecimal amount,
                           String narration, FinancialPostingCommand cmd) {
        if (amount != null && amount.signum() > 0) {
            lines.add(credit(account, amount, narration, cmd));
        }
    }

    private static final class PayrollSum {
        static BigDecimal of(BigDecimal a, BigDecimal b) {
            return FinancialPostingCommand.PayrollAmounts.nz(a).add(FinancialPostingCommand.PayrollAmounts.nz(b));
        }
    }

    private Optional<String> resolveExpenseAccount(Long communityId, SourceModule module) {
        return switch (module) {
            case EVENTS -> resolveAccount(communityId, "5200", "5000", "6000");
            case SPORTS -> resolveAccount(communityId, "5300", "5000", "6000");
            case SOCIAL_CIRCLES -> resolveAccount(communityId, "5400", "5000", "6000");
            default -> resolveAccount(communityId, "5000", "6000");
        };
    }

    private Optional<String> resolveAccount(Long communityId, String... candidates) {
        for (String code : candidates) {
            if (code == null || code.isBlank()) {
                continue;
            }
            if (communityId != null) {
                Optional<Account> scoped = accountRepository.findByCommunityIdAndCode(communityId, code);
                if (scoped.isPresent()) {
                    return Optional.of(scoped.get().getCode());
                }
            }
            Optional<Account> global = accountRepository.findByCommunityIdIsNullAndCode(code);
            if (global.isPresent()) {
                return Optional.of(global.get().getCode());
            }
        }
        return Optional.empty();
    }

    private void logMissingAccounts(FinancialPostingCommand cmd, String pair) {
        log.warn("[CANONICAL-LEDGER] Chart of Accounts ({}) not configured for community={} — skipping {}:{}",
                pair, cmd.getCommunityId(), cmd.getSourceDocumentType(), cmd.getSourceDocumentId());
    }

    private static void validateCommand(FinancialPostingCommand cmd) {
        if (cmd == null || cmd.getSourceModule() == null || cmd.getPostingType() == null
                || cmd.getSourceDocumentType() == null || cmd.getSourceDocumentType().isBlank()
                || cmd.getSourceDocumentId() == null) {
            throw new IllegalArgumentException("sourceModule, postingType, sourceDocumentType, and sourceDocumentId are required");
        }
        if (cmd.getCommunityId() == null) {
            throw new IllegalStateException("communityId is required for canonical ledger posting");
        }
    }

    private static BigDecimal nonNegative(BigDecimal value) {
        return value != null && value.signum() > 0 ? value : BigDecimal.ZERO;
    }

    private static JournalEntryRequest.LineRequest debit(
            String accountCode, BigDecimal amount, String narration, FinancialPostingCommand cmd) {
        return JournalEntryRequest.LineRequest.builder()
                .accountCode(accountCode)
                .debitAmount(amount)
                .creditAmount(BigDecimal.ZERO)
                .narration(narration)
                .costCenterId(cmd.getCostCenterId())
                .fundId(cmd.getFundId())
                .build();
    }

    private static JournalEntryRequest.LineRequest credit(
            String accountCode, BigDecimal amount, String narration, FinancialPostingCommand cmd) {
        return JournalEntryRequest.LineRequest.builder()
                .accountCode(accountCode)
                .debitAmount(BigDecimal.ZERO)
                .creditAmount(amount)
                .narration(narration)
                .costCenterId(cmd.getCostCenterId())
                .fundId(cmd.getFundId())
                .build();
    }
}
