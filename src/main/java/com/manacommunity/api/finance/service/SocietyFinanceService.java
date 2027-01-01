package com.manacommunity.api.finance.service;

import com.manacommunity.api.exception.InvalidInputException;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.dto.*;
import com.manacommunity.api.finance.entity.*;
import com.manacommunity.api.finance.repository.*;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SocietyFinanceService {

    private final SocietyExpenseRepository expenseRepo;
    private final SocietyVendorBillRepository vendorBillRepo;
    private final FinanceInvoiceRepository invoiceRepo;
    private final ChartOfAccountRepository coaRepo;
    private final GeneralLedgerEntryRepository ledgerRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.repository.InvoiceRepository billingInvoiceRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.service.BudgetService budgetService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    // ── Dashboard Summary ──────────────────────────────────────────

    @Transactional(readOnly = true)
    public SocietyDashboardSummaryDto getDashboardSummary(Long communityId) {
        LocalDate today = LocalDate.now();
        LocalDate monthStart = today.withDayOfMonth(1);

        BigDecimal assetBalance = coaRepo.sumBalanceByType(communityId, ChartOfAccount.AccountType.ASSET);
        BigDecimal sinkingFund = coaRepo.sumReserveFundBalances(communityId);
        BigDecimal fixedDeposits = coaRepo.sumFixedDepositBalances(communityId);
        BigDecimal totalCollected = ledgerRepo.sumMonthlyCollections(communityId, monthStart, today);
        BigDecimal outstandingReceivables = invoiceRepo.sumOutstandingReceivables(communityId);
        BigDecimal pendingPayables = vendorBillRepo.sumPendingPayables(communityId,
                List.of(SocietyVendorBill.BillStatus.PAID, SocietyVendorBill.BillStatus.DRAFT));

        BigDecimal totalDemand = totalCollected.add(outstandingReceivables);
        BigDecimal collectionRate = totalDemand.compareTo(BigDecimal.ZERO) > 0
                ? totalCollected.multiply(BigDecimal.valueOf(100))
                        .divide(totalDemand, 1, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(100);

        long pendingApprovals = expenseRepo.countByCommunityIdAndStatusIn(communityId,
                List.of(SocietyExpense.ApprovalStatus.PENDING_CHECKER, SocietyExpense.ApprovalStatus.PENDING_APPROVER));
        long recentTxns = ledgerRepo.findByCommunityIdOrderByEntryDateDesc(communityId).stream()
                .filter(e -> e.getEntryDate().isAfter(today.minusDays(30)))
                .count();

        return SocietyDashboardSummaryDto.builder()
                .operatingBalance(assetBalance)
                .sinkingFundBalance(sinkingFund)
                .fixedDepositsBalance(fixedDeposits)
                .totalReserves(sinkingFund.add(fixedDeposits))
                .totalMonthlyDemand(totalDemand)
                .totalCollected(totalCollected)
                .collectionRate(collectionRate)
                .outstandingReceivables(outstandingReceivables)
                .pendingPayables(pendingPayables)
                .pendingApprovalsCount(pendingApprovals)
                .recentTransactionsCount(recentTxns)
                .build();
    }

    // ── Expenses ───────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<SocietyExpenseDto> getExpenses(Long communityId, String status) {
        List<SocietyExpense> list;
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            list = expenseRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(
                    communityId, SocietyExpense.ApprovalStatus.valueOf(status));
        } else {
            list = expenseRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        }
        return list.stream().map(this::toExpenseDto).toList();
    }

    @Transactional
    public SocietyExpenseDto createExpense(Long communityId, CreateSocietyExpenseDto dto, AppUser maker) {
        String voucherNumber = "VCH-" + LocalDate.now().getYear() + "-" +
                String.format("%04d", expenseRepo.findByCommunityIdOrderByCreatedAtDesc(communityId).size() + 1);

        SocietyExpense expense = SocietyExpense.builder()
                .communityId(communityId)
                .voucherNumber(voucherNumber)
                .category(dto.getCategory())
                .title(dto.getTitle())
                .description(dto.getDescription())
                .amount(dto.getAmount())
                .accountId(dto.getAccountId())
                .accountName(resolveAccountName(communityId, dto.getAccountId()))
                .vendorId(dto.getVendorId())
                .receiptUrl(dto.getReceiptUrl())
                .status(SocietyExpense.ApprovalStatus.PENDING_CHECKER)
                .makerUserId(maker.getId())
                .makerName(maker.getFullName())
                .makerDate(LocalDate.now())
                .build();

        return toExpenseDto(expenseRepo.save(expense));
    }

    @Transactional
    public SocietyExpenseDto verifyExpense(Long id, String notes, AppUser checker) {
        return verifyExpense(id, notes, checker, null, true);
    }

    @Transactional
    public SocietyExpenseDto verifyExpense(Long id, String notes, AppUser checker,
                                           Long callerCommunityId, boolean isSuperAdmin) {
        SocietyExpense exp = requireExpense(id);
        assertExpenseCommunityAccess(exp, callerCommunityId, isSuperAdmin);
        requireExpenseStatus(exp, SocietyExpense.ApprovalStatus.PENDING_CHECKER, "verified");
        if (checker.getId() != null && checker.getId().equals(exp.getMakerUserId())) {
            throw new InvalidInputException("The person who recorded an expense cannot also verify it.");
        }
        exp.setStatus(SocietyExpense.ApprovalStatus.PENDING_APPROVER);
        exp.setCheckerUserId(checker.getId());
        exp.setCheckerName(checker.getFullName());
        exp.setCheckerDate(LocalDate.now());
        exp.setCheckerNotes(notes);
        return toExpenseDto(expenseRepo.save(exp));
    }

    @Transactional
    public SocietyExpenseDto approveExpense(Long id, String notes, AppUser approver) {
        return approveExpense(id, notes, approver, null, true);
    }

    @Transactional
    public SocietyExpenseDto approveExpense(Long id, String notes, AppUser approver,
                                            Long callerCommunityId, boolean isSuperAdmin) {
        SocietyExpense exp = requireExpense(id);
        assertExpenseCommunityAccess(exp, callerCommunityId, isSuperAdmin);
        requireExpenseStatus(exp, SocietyExpense.ApprovalStatus.PENDING_APPROVER, "approved");
        if (approver.getId() != null && (approver.getId().equals(exp.getMakerUserId())
                || approver.getId().equals(exp.getCheckerUserId()))) {
            throw new InvalidInputException("An expense must be approved by someone other than whoever recorded or verified it.");
        }
        if (budgetService != null && exp.getStatus() != SocietyExpense.ApprovalStatus.APPROVED
                && exp.getStatus() != SocietyExpense.ApprovalStatus.PAID) {
            budgetService.assertWithinBudgetAndConsume(
                    exp.getCommunityId(),
                    com.manacommunity.api.service.BudgetService.currentFinancialYearCode(),
                    com.manacommunity.api.service.BudgetService.mapCategory(exp.getCategory()),
                    exp.getAmount());
        }
        exp.setStatus(SocietyExpense.ApprovalStatus.APPROVED);
        exp.setApproverUserId(approver.getId());
        exp.setApproverName(approver.getFullName());
        exp.setApproverDate(LocalDate.now());
        exp.setApproverNotes(notes);
        return toExpenseDto(expenseRepo.save(exp));
    }

    @Transactional
    public SocietyExpenseDto disburseExpense(Long id, String utr, String method) {
        return disburseExpense(id, utr, method, null, true);
    }

    @Transactional
    public SocietyExpenseDto disburseExpense(Long id, String utr, String method,
                                             Long callerCommunityId, boolean isSuperAdmin) {
        SocietyExpense exp = requireExpense(id);
        assertExpenseCommunityAccess(exp, callerCommunityId, isSuperAdmin);
        requireExpenseStatus(exp, SocietyExpense.ApprovalStatus.APPROVED, "paid out");
        exp.setStatus(SocietyExpense.ApprovalStatus.PAID);
        exp.setUtrReference(utr);
        exp.setPaymentMethod(method);
        return toExpenseDto(expenseRepo.save(exp));
    }

    private static void requireExpenseStatus(SocietyExpense exp, SocietyExpense.ApprovalStatus expected, String action) {
        if (exp.getStatus() != expected) {
            throw new IllegalStateException("This expense is " + exp.getStatus().name().toLowerCase().replace('_', ' ')
                    + " and cannot be " + action + " now.");
        }
    }

    private void assertExpenseCommunityAccess(SocietyExpense exp, Long callerCommunityId, boolean isSuperAdmin) {
        if (isSuperAdmin) {
            return;
        }
        if (callerCommunityId == null || !callerCommunityId.equals(exp.getCommunityId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Access denied: expense belongs to another community");
        }
    }

    // ── Chart of Accounts ──────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getChartOfAccounts(Long communityId) {
        return coaRepo.findByCommunityIdOrderByCode(communityId).stream()
                .map(a -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", a.getId());
                    m.put("code", a.getCode());
                    m.put("name", a.getName());
                    m.put("type", a.getType().name());
                    m.put("balance", a.getBalance());
                    m.put("description", a.getDescription());
                    m.put("isReserveFund", a.getIsReserveFund());
                    return m;
                }).toList();
    }

    // ── General Ledger ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getLedgerEntries(Long communityId) {
        return ledgerRepo.findByCommunityIdOrderByEntryDateDesc(communityId).stream()
                .map(e -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", e.getId());
                    m.put("entryDate", e.getEntryDate().toString());
                    m.put("voucherNumber", e.getVoucherNumber());
                    m.put("accountCode", e.getAccountCode());
                    m.put("accountName", e.getAccountName());
                    m.put("debit", e.getDebit());
                    m.put("credit", e.getCredit());
                    m.put("description", e.getDescription());
                    m.put("referenceType", e.getReferenceType());
                    m.put("referenceId", e.getReferenceId());
                    return m;
                }).toList();
    }

    // ── Reports ────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Map<String, Object> getIncomeExpenseStatement(Long communityId, String year) {
        LocalDate fyStart = parseFyStart(year);
        LocalDate fyEnd = fyStart.plusYears(1).minusDays(1);
        LocalDate today = LocalDate.now();
        LocalDate effectiveEnd = today.isBefore(fyEnd) ? today : fyEnd;

        List<GeneralLedgerEntry> periodEntries = ledgerRepo.findByCommunityIdOrderByEntryDateDesc(communityId).stream()
                .filter(e -> e.getEntryDate() != null
                        && !e.getEntryDate().isBefore(fyStart)
                        && !e.getEntryDate().isAfter(effectiveEnd))
                .toList();

        BigDecimal maintenanceCollections = BigDecimal.ZERO;
        BigDecimal amenityBookings = BigDecimal.ZERO;
        BigDecimal interestEarned = BigDecimal.ZERO;
        BigDecimal otherIncome = BigDecimal.ZERO;
        BigDecimal securityExpenses = BigDecimal.ZERO;
        BigDecimal housekeepingExpenses = BigDecimal.ZERO;
        BigDecimal electricityPowerExpenses = BigDecimal.ZERO;
        BigDecimal repairsMaintenanceExpenses = BigDecimal.ZERO;
        BigDecimal administrativeExpenses = BigDecimal.ZERO;

        for (GeneralLedgerEntry e : periodEntries) {
            String code = e.getAccountCode() != null ? e.getAccountCode() : "";
            String desc = ((e.getAccountName() != null ? e.getAccountName() : "") + " "
                    + (e.getDescription() != null ? e.getDescription() : "")).toUpperCase();
            BigDecimal cr = e.getCredit() != null ? e.getCredit() : BigDecimal.ZERO;
            BigDecimal dr = e.getDebit() != null ? e.getDebit() : BigDecimal.ZERO;

            if (code.startsWith("3") && cr.compareTo(BigDecimal.ZERO) > 0) {
                if (code.equals("3010") || code.equals("3100") || desc.contains("MAINTENANCE")) {
                    maintenanceCollections = maintenanceCollections.add(cr);
                } else if (desc.contains("AMENITY") || desc.contains("FACILITY") || desc.contains("CLUBHOUSE")) {
                    amenityBookings = amenityBookings.add(cr);
                } else if (desc.contains("INTEREST") || desc.contains("FD ")) {
                    interestEarned = interestEarned.add(cr);
                } else {
                    otherIncome = otherIncome.add(cr);
                }
            } else if ((code.startsWith("4") || code.startsWith("5")) && dr.compareTo(BigDecimal.ZERO) > 0) {
                if (desc.contains("SECURITY") || desc.contains("GUARD")) {
                    securityExpenses = securityExpenses.add(dr);
                } else if (desc.contains("HOUSEKEEP") || desc.contains("CLEAN")) {
                    housekeepingExpenses = housekeepingExpenses.add(dr);
                } else if (desc.contains("ELECTRIC") || desc.contains("POWER") || desc.contains("DG ") || desc.contains("DIESEL")) {
                    electricityPowerExpenses = electricityPowerExpenses.add(dr);
                } else if (desc.contains("REPAIR") || desc.contains("PLUMB") || desc.contains("LIFT") || desc.contains("AMC")) {
                    repairsMaintenanceExpenses = repairsMaintenanceExpenses.add(dr);
                } else {
                    administrativeExpenses = administrativeExpenses.add(dr);
                }
            }
        }

        BigDecimal glIncome = ledgerRepo.sumIncomeCredits(communityId, fyStart, effectiveEnd);
        BigDecimal totalIncome = maintenanceCollections.add(amenityBookings).add(interestEarned).add(otherIncome);
        if (glIncome != null && glIncome.compareTo(totalIncome) > 0) {
            totalIncome = glIncome;
        }
        if (totalIncome.compareTo(BigDecimal.ZERO) == 0 && billingInvoiceRepo != null) {
            BigDecimal collectedInvoices = billingInvoiceRepo.sumCollectedBetween(
                    communityId, fyStart.atStartOfDay(), effectiveEnd.atTime(23, 59, 59));
            if (collectedInvoices != null && collectedInvoices.compareTo(BigDecimal.ZERO) > 0) {
                maintenanceCollections = collectedInvoices;
                totalIncome = collectedInvoices;
            }
        }

        BigDecimal totalExpenditure = securityExpenses.add(housekeepingExpenses)
                .add(electricityPowerExpenses).add(repairsMaintenanceExpenses).add(administrativeExpenses);
        BigDecimal glExpense = ledgerRepo.sumExpenseDebits(communityId, fyStart, effectiveEnd);
        if (glExpense != null && glExpense.compareTo(totalExpenditure) > 0) {
            totalExpenditure = glExpense;
        }

        Map<String, Object> report = new HashMap<>();
        report.put("financialYear", year);
        report.put("period", fyStart.getMonth() + " " + fyStart.getYear() + " - " + effectiveEnd.getMonth() + " " + effectiveEnd.getYear());
        report.put("totalIncome", totalIncome);
        report.put("totalExpenditure", totalExpenditure);
        report.put("netSurplusDeficit", totalIncome.subtract(totalExpenditure));
        report.put("maintenanceCollections", maintenanceCollections);
        report.put("amenityBookings", amenityBookings);
        report.put("interestEarned", interestEarned);
        report.put("otherIncome", otherIncome);
        report.put("securityExpenses", securityExpenses);
        report.put("housekeepingExpenses", housekeepingExpenses);
        report.put("electricityPowerExpenses", electricityPowerExpenses);
        report.put("repairsMaintenanceExpenses", repairsMaintenanceExpenses);
        report.put("administrativeExpenses", administrativeExpenses);
        return report;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getBalanceSheet(Long communityId) {
        List<ChartOfAccount> accounts = coaRepo.findByCommunityIdOrderByCode(communityId);
        BigDecimal assets = coaRepo.sumBalanceByType(communityId, ChartOfAccount.AccountType.ASSET);
        BigDecimal liabilities = coaRepo.sumBalanceByType(communityId, ChartOfAccount.AccountType.LIABILITY);
        BigDecimal equity = coaRepo.sumBalanceByType(communityId, ChartOfAccount.AccountType.EQUITY_RESERVE);

        BigDecimal operatingBank = BigDecimal.ZERO;
        BigDecimal fixedDeposits = coaRepo.sumFixedDepositBalances(communityId);
        BigDecimal receivables = invoiceRepo.sumOutstandingReceivables(communityId);
        BigDecimal securityDeposits = BigDecimal.ZERO;
        BigDecimal sinkingReserve = BigDecimal.ZERO;
        BigDecimal repairReserve = BigDecimal.ZERO;
        BigDecimal memberAdvances = BigDecimal.ZERO;

        for (ChartOfAccount a : accounts) {
            BigDecimal bal = a.getBalance() != null ? a.getBalance() : BigDecimal.ZERO;
            String upper = a.getName() != null ? a.getName().toUpperCase() : "";
            String code = a.getCode() != null ? a.getCode() : "";
            if (a.getType() == ChartOfAccount.AccountType.ASSET) {
                if (code.equals("1010") || code.equals("1000") || upper.contains("BANK") || upper.contains("CASH")) {
                    operatingBank = operatingBank.add(bal);
                } else if (code.equals("1100") || upper.contains("RECEIVABLE")) {
                    receivables = receivables.max(bal);
                } else if (upper.contains("DEPOSIT") && !upper.contains("FIXED DEPOSIT")) {
                    securityDeposits = securityDeposits.add(bal);
                }
            } else if (a.getType() == ChartOfAccount.AccountType.EQUITY_RESERVE) {
                if (upper.contains("SINKING")) sinkingReserve = sinkingReserve.add(bal);
                else if (upper.contains("REPAIR")) repairReserve = repairReserve.add(bal);
            } else if (a.getType() == ChartOfAccount.AccountType.LIABILITY) {
                if (upper.contains("ADVANCE")) memberAdvances = memberAdvances.add(bal);
            }
        }
        if (billingInvoiceRepo != null) {
            BigDecimal billingReceivables = billingInvoiceRepo.sumOutstandingAmount(communityId);
            if (billingReceivables != null && billingReceivables.compareTo(receivables) > 0) {
                receivables = billingReceivables;
            }
        }
        BigDecimal pendingPayables = vendorBillRepo.sumPendingPayables(communityId,
                List.of(SocietyVendorBill.BillStatus.PAID, SocietyVendorBill.BillStatus.DRAFT));
        BigDecimal effectiveLiabilities = liabilities.max(pendingPayables);
        BigDecimal effectiveAssets = assets.compareTo(BigDecimal.ZERO) > 0
                ? assets
                : operatingBank.add(fixedDeposits).add(receivables).add(securityDeposits);

        Map<String, Object> bs = new HashMap<>();
        bs.put("asOfDate", LocalDate.now().toString());
        bs.put("totalAssets", effectiveAssets);
        bs.put("operatingBankAccounts", operatingBank);
        bs.put("sinkingFundFixedDeposits", fixedDeposits);
        bs.put("memberMaintenanceReceivables", receivables);
        bs.put("securityDepositsWithUtilities", securityDeposits);
        bs.put("totalLiabilitiesAndReserves", effectiveLiabilities.add(equity));
        bs.put("sinkingFundReserve", sinkingReserve.max(coaRepo.sumReserveFundBalances(communityId)));
        bs.put("buildingRepairReserve", repairReserve);
        bs.put("generalReserveSurplus", equity);
        bs.put("vendorPayables", effectiveLiabilities);
        bs.put("memberAdvanceCollections", memberAdvances);
        return bs;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getGstSummary(Long communityId, String month) {
        java.time.YearMonth ym;
        try {
            ym = (month != null && !month.isBlank()) ? java.time.YearMonth.parse(month.trim()) : java.time.YearMonth.now();
        } catch (Exception ex) {
            ym = java.time.YearMonth.now();
        }
        LocalDate from = ym.atDay(1);
        LocalDate to = ym.atEndOfMonth();

        BigDecimal outwardTaxable = BigDecimal.ZERO;
        BigDecimal cgstCollected = BigDecimal.ZERO;
        BigDecimal sgstCollected = BigDecimal.ZERO;
        if (billingInvoiceRepo != null) {
            for (com.manacommunity.api.model.Invoice inv : billingInvoiceRepo.findByCommunityIdAndGeneratedAtBetween(
                    communityId, from.atStartOfDay(), to.atTime(23, 59, 59))) {
                if (inv.getTaxableAmount() != null) outwardTaxable = outwardTaxable.add(inv.getTaxableAmount());
                if (inv.getCgst() != null) cgstCollected = cgstCollected.add(inv.getCgst());
                if (inv.getSgst() != null) sgstCollected = sgstCollected.add(inv.getSgst());
            }
        }

        BigDecimal inwardItc = BigDecimal.ZERO;
        BigDecimal tdsTotal = BigDecimal.ZERO;
        for (SocietyVendorBill bill : vendorBillRepo.findByCommunityIdOrderByCreatedAtDesc(communityId)) {
            if (bill.getBillDate() == null || bill.getBillDate().isBefore(from) || bill.getBillDate().isAfter(to)) {
                continue;
            }
            if (bill.getGstAmount() != null) inwardItc = inwardItc.add(bill.getGstAmount());
            if (bill.getTdsAmount() != null) tdsTotal = tdsTotal.add(bill.getTdsAmount());
        }
        BigDecimal halfItc = inwardItc.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
        BigDecimal totalGstCollected = cgstCollected.add(sgstCollected);

        Map<String, Object> gst = new HashMap<>();
        gst.put("month", ym.toString());
        gst.put("outwardTaxableSupplies", outwardTaxable);
        gst.put("cgstCollected", cgstCollected);
        gst.put("sgstCollected", sgstCollected);
        gst.put("totalGstCollected", totalGstCollected);
        gst.put("inwardEligibleItc", inwardItc);
        gst.put("cgstItc", halfItc);
        gst.put("sgstItc", inwardItc.subtract(halfItc));
        gst.put("netGstPayable", totalGstCollected.subtract(inwardItc).max(BigDecimal.ZERO));
        gst.put("tdsDeductedTotal", tdsTotal);
        return gst;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getCashBook(Long communityId, LocalDate from, LocalDate to) {
        return buildCashOrBankBook(communityId, false, from, to);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getBankBook(Long communityId, LocalDate from, LocalDate to) {
        return buildCashOrBankBook(communityId, true, from, to);
    }

    private Map<String, Object> buildCashOrBankBook(Long communityId, boolean bankBook, LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.withDayOfMonth(1);
        List<GeneralLedgerEntry> entries = ledgerRepo.findByCommunityIdOrderByEntryDateDesc(communityId).stream()
                .filter(e -> e.getEntryDate() != null && !e.getEntryDate().isBefore(start) && !e.getEntryDate().isAfter(end))
                .filter(e -> {
                    String code = e.getAccountCode() != null ? e.getAccountCode() : "";
                    String name = e.getAccountName() != null ? e.getAccountName().toUpperCase() : "";
                    if (bankBook) {
                        return code.equals("1010") || code.equals("1020") || name.contains("BANK");
                    }
                    return code.equals("1000") || code.equals("1001") || name.contains("CASH");
                })
                .sorted(java.util.Comparator.comparing(GeneralLedgerEntry::getEntryDate)
                        .thenComparing(e -> e.getId() != null ? e.getId() : 0L))
                .toList();

        BigDecimal running = BigDecimal.ZERO;
        BigDecimal totalReceipts = BigDecimal.ZERO;
        BigDecimal totalPayments = BigDecimal.ZERO;
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        for (GeneralLedgerEntry e : entries) {
            BigDecimal dr = e.getDebit() != null ? e.getDebit() : BigDecimal.ZERO;
            BigDecimal cr = e.getCredit() != null ? e.getCredit() : BigDecimal.ZERO;
            running = running.add(dr).subtract(cr);
            totalReceipts = totalReceipts.add(dr);
            totalPayments = totalPayments.add(cr);
            Map<String, Object> row = new HashMap<>();
            row.put("date", e.getEntryDate().toString());
            row.put("voucherNumber", e.getVoucherNumber());
            row.put("accountCode", e.getAccountCode());
            row.put("accountName", e.getAccountName());
            row.put("description", e.getDescription());
            row.put("receipt", dr);
            row.put("payment", cr);
            row.put("runningBalance", running);
            rows.add(row);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("bookType", bankBook ? "BANK_BOOK" : "CASH_BOOK");
        result.put("communityId", communityId);
        result.put("fromDate", start.toString());
        result.put("toDate", end.toString());
        result.put("totalReceipts", totalReceipts);
        result.put("totalPayments", totalPayments);
        result.put("closingBalance", running);
        result.put("entries", rows);
        return result;
    }

    // ── Vendor Bills ───────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<SocietyVendorBillDto> getVendorBills(Long communityId, String status) {
        List<SocietyVendorBill> bills;
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            bills = vendorBillRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(
                    communityId, SocietyVendorBill.BillStatus.valueOf(status));
        } else {
            bills = vendorBillRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        }
        return bills.stream().map(this::toBillDto).toList();
    }

    @Transactional
    public SocietyVendorBillDto createVendorBill(Long communityId, CreateSocietyVendorBillDto dto, AppUser creator) {
        BigDecimal gross = dto.getGrossAmount();
        BigDecimal gstPct = dto.getGstPercent() != null ? dto.getGstPercent() : BigDecimal.ZERO;
        BigDecimal gstAmt = gross.multiply(gstPct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal tdsRate = dto.getTdsRate() != null ? dto.getTdsRate() : BigDecimal.ZERO;
        BigDecimal tdsAmt = gross.multiply(tdsRate).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal net = gross.add(gstAmt).subtract(tdsAmt);

        String billNo = dto.getBillNumber() != null ? dto.getBillNumber()
                : "BILL-" + LocalDate.now().getYear() + "-"
                  + String.format("%04d", vendorBillRepo.findByCommunityIdOrderByCreatedAtDesc(communityId).size() + 1);

        SocietyVendorBill bill = SocietyVendorBill.builder()
                .communityId(communityId)
                .billNumber(billNo)
                .vendorId(dto.getVendorId())
                .vendorName(dto.getVendorName())
                .billDate(dto.getBillDate() != null ? dto.getBillDate() : LocalDate.now())
                .dueDate(dto.getDueDate())
                .description(dto.getDescription())
                .grossAmount(gross)
                .gstPercent(gstPct)
                .gstAmount(gstAmt)
                .tdsSection(dto.getTdsSection())
                .tdsAmount(tdsAmt)
                .netPayable(net)
                .paidAmount(BigDecimal.ZERO)
                .balanceDue(net)
                .status(SocietyVendorBill.BillStatus.RECEIVED)
                .createdByName(creator.getFullName())
                .createdByUserId(creator.getId())
                .build();

        return toBillDto(vendorBillRepo.save(bill));
    }

    @Transactional
    public SocietyVendorBillDto approveVendorBill(Long id, String notes, AppUser approver, Long communityId) {
        SocietyVendorBill bill = requireBill(id, communityId);
        if (bill.getStatus() != SocietyVendorBill.BillStatus.RECEIVED) {
            throw new IllegalStateException("Only a newly received bill can be approved; this one is "
                    + bill.getStatus().name().toLowerCase().replace('_', ' ') + ".");
        }
        boolean sameAsCreator = bill.getCreatedByUserId() != null
                ? bill.getCreatedByUserId().equals(approver.getId())
                : bill.getCreatedByName() != null && bill.getCreatedByName().equals(approver.getFullName());
        if (sameAsCreator) {
            throw new InvalidInputException("A bill must be approved by someone other than whoever recorded it.");
        }
        bill.setStatus(SocietyVendorBill.BillStatus.APPROVED);
        bill.setApprovedByName(approver.getFullName());
        bill.setApprovedByUserId(approver.getId());
        bill.setApprovedDate(LocalDate.now());
        bill.setApprovalNotes(notes);
        return toBillDto(vendorBillRepo.save(bill));
    }

    @Transactional
    public SocietyVendorBillDto payVendorBill(Long id, PaySocietyVendorBillDto dto, Long communityId) {
        SocietyVendorBill bill = requireBill(id, communityId);
        if (bill.getStatus() != SocietyVendorBill.BillStatus.APPROVED
                && bill.getStatus() != SocietyVendorBill.BillStatus.PARTIALLY_PAID) {
            throw new IllegalStateException("Only an approved bill can be paid; this one is "
                    + bill.getStatus().name().toLowerCase().replace('_', ' ') + ".");
        }
        BigDecimal alreadyPaid = bill.getPaidAmount() != null ? bill.getPaidAmount() : BigDecimal.ZERO;
        BigDecimal due = bill.getBalanceDue() != null ? bill.getBalanceDue() : bill.getNetPayable().subtract(alreadyPaid);
        requireAmountWithin(dto.getAmount(), due, "on this bill");
        if (dto.getUtrReference() != null && !dto.getUtrReference().isBlank()
                && dto.getUtrReference().trim().equalsIgnoreCase(bill.getUtrReference())) {
            throw new IllegalStateException("A payment with this reference is already recorded on this bill.");
        }
        BigDecimal newPaid = alreadyPaid.add(dto.getAmount());
        bill.setPaidAmount(newPaid);
        BigDecimal newBalance = bill.getNetPayable().subtract(newPaid);
        bill.setBalanceDue(newBalance.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : newBalance);
        bill.setStatus(bill.getBalanceDue().compareTo(BigDecimal.ZERO) == 0
                ? SocietyVendorBill.BillStatus.PAID
                : SocietyVendorBill.BillStatus.PARTIALLY_PAID);
        bill.setPaymentMethod(dto.getPaymentMethod());
        bill.setUtrReference(dto.getUtrReference());
        bill.setPaidDate(LocalDate.now());

        // One ledger posting per payment, so part payments all reach the books.
        String paymentRef = id + ":" + newPaid.toPlainString();
        String voucherNo = "VBP-" + paymentRef;
        bill.setGlVoucherNumber(voucherNo);
        bill = vendorBillRepo.save(bill);

        // GL: Dr Vendor Payables (2030) / Cr Operating Bank (1010)
        if (!ledgerRepo.existsByCommunityIdAndReferenceTypeAndReferenceId(
                bill.getCommunityId(), "VENDOR_BILL", paymentRef)) {
            postGl(bill.getCommunityId(), voucherNo, "2030", "Vendor Payables",
                    dto.getAmount(), BigDecimal.ZERO, "VENDOR_BILL", paymentRef);
            postGl(bill.getCommunityId(), voucherNo, "1010", "Operating Bank",
                    BigDecimal.ZERO, dto.getAmount(), "VENDOR_BILL", paymentRef);
        }
        if (eventPublisher != null && bill.getCommunityId() != null && dto.getAmount() != null
                && dto.getAmount().signum() > 0) {
            eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                    com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                            .communityId(bill.getCommunityId())
                            .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.VENDOR)
                            .sourceDocumentType("SOCIETY_VENDOR_BILL_PAID")
                            .sourceDocumentId(bill.getId())
                            .postingType(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.PAYABLE_INVOICE_PAID)
                            .baseAmount(dto.getAmount())
                            .entryDate(LocalDate.now())
                            .narration("Vendor bill paid: " + bill.getBillNumber())
                            .build()));
        }

        return toBillDto(bill);
    }

    // ── Invoice Payment Recording ──────────────────────────────────

    @Transactional
    public Map<String, Object> recordInvoicePayment(Long communityId, RecordInvoicePaymentDto dto) {
        // Scoped by community: a bare findById here let a caller in one community
        // mark another community's invoice Paid and post against their ledger.
        FinanceInvoice invoice = invoiceRepo.findByIdAndCommunityId(dto.getInvoiceId(), communityId)
                .orElseThrow(() -> new ResourceNotFoundException("FinanceInvoice", dto.getInvoiceId()));
        String status = invoice.getStatus() == null ? "" : invoice.getStatus().toUpperCase();
        if (status.equals("PAID") || status.equals("CANCELLED") || status.equals("VOID")) {
            throw new IllegalStateException("This invoice is " + invoice.getStatus().toLowerCase() + "; nothing can be recorded on it.");
        }
        BigDecimal total = invoice.getGrandTotal() != null ? invoice.getGrandTotal() : BigDecimal.ZERO;
        BigDecimal received = invoice.getPaidAmount() != null ? invoice.getPaidAmount() : BigDecimal.ZERO;
        requireAmountWithin(dto.getAmount(), total.subtract(received), "on this invoice");

        // Paid only once the payments cover the total; a part payment leaves the status as it was.
        BigDecimal newReceived = received.add(dto.getAmount());
        invoice.setPaidAmount(newReceived);
        if (newReceived.compareTo(total) >= 0) {
            invoice.setStatus("Paid");
        }
        invoiceRepo.save(invoice);

        String paymentRef = dto.getInvoiceId() + ":" + newReceived.toPlainString();
        String voucherNo = "RCP-" + paymentRef;

        // GL: Dr Operating Bank (1010) / Cr Maintenance Collections (3010)
        if (!ledgerRepo.existsByCommunityIdAndReferenceTypeAndReferenceId(
                communityId, "INVOICE_PAYMENT", paymentRef)) {
            postGl(communityId, voucherNo, "1010", "Operating Bank",
                    dto.getAmount(), BigDecimal.ZERO, "INVOICE_PAYMENT", paymentRef);
            postGl(communityId, voucherNo, "3010", "Maintenance Collections",
                    BigDecimal.ZERO, dto.getAmount(), "INVOICE_PAYMENT", paymentRef);
        }
        if (eventPublisher != null && communityId != null && dto.getAmount() != null
                && dto.getAmount().signum() > 0) {
            eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                    com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                            .communityId(communityId)
                            .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.BILLING)
                            .sourceDocumentType("FINANCE_INVOICE_PAID")
                            .sourceDocumentId(invoice.getId())
                            .postingType(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                            .baseAmount(dto.getAmount())
                            .entryDate(LocalDate.now())
                            .narration("Payment received for: " + invoice.getCode())
                            .clearReceivable(true)
                            .build()));
        }

        Map<String, Object> result = new HashMap<>();
        result.put("voucherNumber", voucherNo);
        result.put("invoiceId", dto.getInvoiceId());
        result.put("amount", dto.getAmount());
        result.put("status", "Paid");
        return result;
    }

    // ── Helpers ─────────────────────────────────────────────────────

    /** A bill in the caller's own society; another society's bill reads as not found. */
    private SocietyVendorBill requireBill(Long id, Long communityId) {
        return vendorBillRepo.findById(id)
                .filter(b -> communityId != null && communityId.equals(b.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("SocietyVendorBill", id));
    }

    private static void requireAmountWithin(BigDecimal amount, BigDecimal due, String where) {
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException("Enter a positive amount in rupees and paise.");
        }
        if (due == null || due.signum() <= 0) {
            throw new IllegalStateException("Nothing is due " + where + ".");
        }
        if (amount.compareTo(due) > 0) {
            throw new InvalidInputException("Only Rs " + due.toPlainString() + " is due " + where + ".");
        }
    }

    private void postGl(Long communityId, String voucherNo, String accountCode, String accountName,
                        BigDecimal debit, BigDecimal credit, String refType, String refId) {
        ledgerRepo.save(GeneralLedgerEntry.builder()
                .communityId(communityId)
                .entryDate(LocalDate.now())
                .voucherNumber(voucherNo)
                .accountCode(accountCode)
                .accountName(accountName)
                .debit(debit)
                .credit(credit)
                .referenceType(refType)
                .referenceId(refId)
                .build());
    }

    private SocietyVendorBillDto toBillDto(SocietyVendorBill b) {
        return SocietyVendorBillDto.builder()
                .id(b.getId())
                .billNumber(b.getBillNumber())
                .vendorId(b.getVendorId())
                .vendorName(b.getVendorName())
                .billDate(b.getBillDate() != null ? b.getBillDate().toString() : null)
                .dueDate(b.getDueDate() != null ? b.getDueDate().toString() : null)
                .description(b.getDescription())
                .grossAmount(b.getGrossAmount())
                .gstPercent(b.getGstPercent())
                .gstAmount(b.getGstAmount())
                .tdsSection(b.getTdsSection())
                .tdsAmount(b.getTdsAmount())
                .netPayable(b.getNetPayable())
                .paidAmount(b.getPaidAmount())
                .balanceDue(b.getBalanceDue())
                .status(b.getStatus().name())
                .approvedByName(b.getApprovedByName())
                .approvedDate(b.getApprovedDate() != null ? b.getApprovedDate().toString() : null)
                .approvalNotes(b.getApprovalNotes())
                .paymentMethod(b.getPaymentMethod())
                .utrReference(b.getUtrReference())
                .paidDate(b.getPaidDate() != null ? b.getPaidDate().toString() : null)
                .glVoucherNumber(b.getGlVoucherNumber())
                .createdByName(b.getCreatedByName())
                .createdAt(b.getCreatedAt() != null ? b.getCreatedAt().toString() : null)
                .build();
    }

    private SocietyExpense requireExpense(Long id) {
        return expenseRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("SocietyExpense", id));
    }

    private String resolveAccountName(Long communityId, String accountId) {
        if (accountId == null) return null;
        try {
            Long id = Long.valueOf(accountId);
            return coaRepo.findById(id).map(ChartOfAccount::getName).orElse(null);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private LocalDate parseFyStart(String year) {
        if (year != null && year.contains("-")) {
            String startYear = year.split("-")[0].trim();
            return LocalDate.of(Integer.parseInt(startYear), 4, 1);
        }
        return financialYearStart(LocalDate.now());
    }

    /** The financial year runs April to March, so January to March belong to the year that began the previous April. */
    static LocalDate financialYearStart(LocalDate day) {
        return LocalDate.of(day.getMonthValue() >= 4 ? day.getYear() : day.getYear() - 1, 4, 1);
    }

    private SocietyExpenseDto toExpenseDto(SocietyExpense e) {
        return SocietyExpenseDto.builder()
                .id(e.getId())
                .voucherNumber(e.getVoucherNumber())
                .category(e.getCategory())
                .title(e.getTitle())
                .description(e.getDescription())
                .amount(e.getAmount())
                .accountId(e.getAccountId())
                .accountName(e.getAccountName())
                .vendorId(e.getVendorId())
                .vendorName(e.getVendorName())
                .status(e.getStatus().name())
                .makerName(e.getMakerName())
                .makerDate(e.getMakerDate() != null ? e.getMakerDate().toString() : null)
                .checkerName(e.getCheckerName())
                .checkerDate(e.getCheckerDate() != null ? e.getCheckerDate().toString() : null)
                .checkerNotes(e.getCheckerNotes())
                .approverName(e.getApproverName())
                .approverDate(e.getApproverDate() != null ? e.getApproverDate().toString() : null)
                .approverNotes(e.getApproverNotes())
                .receiptUrl(e.getReceiptUrl())
                .paymentMethod(e.getPaymentMethod())
                .utrReference(e.getUtrReference())
                .createdAt(e.getCreatedAt() != null ? e.getCreatedAt().toString() : null)
                .build();
    }
}
