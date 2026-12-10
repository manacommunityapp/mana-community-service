package com.manacommunity.api.service;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.finance.gst.LineGst;
import com.manacommunity.api.finance.service.CanonicalBillingHelper;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class IdempotentBillingService {

    private static final Logger log = LoggerFactory.getLogger(IdempotentBillingService.class);
    private static final BigDecimal PENALTY_RATE = new BigDecimal("0.02");

    private final BillingRunRepository billingRunRepo;
    private final BillingRunLineItemRepository lineItemRepo;
    private final InvoiceRepository invoiceRepo;
    private final AppUserRepository appUserRepo;
    private final CommunityRepository communityRepo;
    private final LedgerService ledgerService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.office.CommunityBillingSettingsRepository billingSettings;

    @Autowired(required = false)
    private CanonicalBillingHelper canonicalBillingHelper;

    @Autowired(required = false)
    private com.manacommunity.api.resident.repository.CommunityFlatRepository flatRepo;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private com.manacommunity.api.finance.gst.GstRateService gstRates;

    @Autowired(required = false)
    private com.manacommunity.api.finance.discount.ScheduledDiscountService scheduledDiscounts;

    public IdempotentBillingService(BillingRunRepository billingRunRepo,
                                    BillingRunLineItemRepository lineItemRepo,
                                    InvoiceRepository invoiceRepo,
                                    AppUserRepository appUserRepo,
                                    CommunityRepository communityRepo,
                                    LedgerService ledgerService) {
        this.billingRunRepo = billingRunRepo;
        this.lineItemRepo = lineItemRepo;
        this.invoiceRepo = invoiceRepo;
        this.appUserRepo = appUserRepo;
        this.communityRepo = communityRepo;
        this.ledgerService = ledgerService;
    }

    /** Charges applied to every billed flat in one run. */
    public record Charges(BigDecimal maintenancePerSqft, BigDecimal flatRate, BigDecimal sinkingFund,
                          BigDecimal waterCharges, BigDecimal parkingCharges,
                          boolean applyGst, boolean applyPenalty, int dueDays) {
    }

    @Transactional
    public BillingRun startOrResumeBillingRun(Long communityId, int month, int year,
                                               BigDecimal maintenancePerSqft,
                                               BigDecimal sinkingFund,
                                               BigDecimal waterCharges,
                                               BigDecimal parkingCharges,
                                               boolean applyGst, boolean applyPenalty,
                                               int dueDays) {
        return startOrResumeBillingRun(communityId, month, year, null,
                new Charges(maintenancePerSqft, BigDecimal.ZERO, sinkingFund, waterCharges, parkingCharges,
                        applyGst, applyPenalty, dueDays));
    }

    /** Whether empty flats are billed too, and who pays for those with no owner on record. */
    public record VacantFlats(boolean include, String payerEmail) {
        public static final VacantFlats SKIP = new VacantFlats(false, null);
    }

    /** Limits a run to one tower and/or one kind of resident (Owner or Tenant); blank means everyone. */
    public record Target(String tower, String occupancy) {
        public static final Target ALL = new Target(null, null);

        public boolean limited() {
            return (tower != null && !tower.isBlank()) || (occupancy != null && !occupancy.isBlank());
        }

        public boolean includes(AppUser user) {
            boolean towerOk = tower == null || tower.isBlank() || tower.trim().equalsIgnoreCase(user.getTower());
            boolean kindOk = occupancy == null || occupancy.isBlank() || occupancy.trim().equalsIgnoreCase(user.getOccupancyStatus());
            return towerOk && kindOk;
        }
    }

    /** Registered flats a run with these settings would leave without an invoice. */
    @Transactional(readOnly = true)
    public List<String> unbilledFlats(Long communityId, VacantFlats vacant) {
        if (canonicalBillingHelper == null || flatRepo == null) {
            return List.of();
        }
        List<CanonicalBillingHelper.BillableUnit> occupied = canonicalBillingHelper.resolveBillableUnits(
                communityId, appUserRepo.findByCommunityIdAndIsActiveTrue(communityId));
        CanonicalBillingHelper.VacantUnits empty = vacantUnits(communityId, occupied, vacant);
        List<String> unbilled = new java.util.ArrayList<>(empty.unbilled());
        if (!vacant.include()) {
            empty.billable().forEach(unit -> unbilled.add(unit.flatLabel()));
        }
        return unbilled;
    }

    private CanonicalBillingHelper.VacantUnits vacantUnits(Long communityId,
                                                           List<CanonicalBillingHelper.BillableUnit> occupied,
                                                           VacantFlats vacant) {
        AppUser payer = null;
        if (vacant.include() && vacant.payerEmail() != null && !vacant.payerEmail().isBlank()) {
            payer = appUserRepo.findByEmailIgnoreCase(vacant.payerEmail().trim())
                    .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                    .orElseThrow(() -> new IllegalArgumentException(
                            "No account in this community has the email " + vacant.payerEmail().trim()));
        }
        if (payer == null && vacant.include()) {
            payer = societysVacantPayer(communityId);
        }
        return canonicalBillingHelper.resolveVacantUnits(communityId, occupied,
                flatRepo.findByCommunityId(communityId), payer);
    }

    /**
     * The account the society chose for flats with no owner. If that account has since gone, those flats
     * are reported as unbilled and the rest of the run goes ahead.
     */
    private AppUser societysVacantPayer(Long communityId) {
        if (billingSettings == null) {
            return null;
        }
        return billingSettings.findById(communityId)
                .map(com.manacommunity.api.finance.office.CommunityBillingSettings::getVacantFlatsPayerEmail)
                .filter(email -> !email.isBlank())
                .flatMap(appUserRepo::findByEmailIgnoreCase)
                .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                .orElse(null);
    }

    /** The run already created for this period, if any. */
    @Transactional(readOnly = true)
    public Optional<BillingRun> findRun(Long communityId, int month, int year, String additionalReference) {
        return billingRunRepo.findByIdempotencyKey(idempotencyKey(communityId, month, year, additionalReference));
    }

    /**
     * Bills every flat once for a period. A completed run is returned unchanged, so repeating the
     * request cannot bill twice. {@code additionalReference} distinguishes a deliberate extra
     * levy in the same month.
     */
    @Transactional
    public BillingRun startOrResumeBillingRun(Long communityId, int month, int year,
                                              String additionalReference, Charges charges) {
        return startOrResumeBillingRun(communityId, month, year, additionalReference, charges, VacantFlats.SKIP);
    }

    @Transactional
    public BillingRun startOrResumeBillingRun(Long communityId, int month, int year,
                                              String additionalReference, Charges charges, VacantFlats vacant) {
        return startOrResumeBillingRun(communityId, month, year, additionalReference, charges, vacant, Target.ALL);
    }

    /** A run for one tower or one kind of resident needs its own reference, so it cannot clash with the main run. */
    @Transactional
    public BillingRun startOrResumeBillingRun(Long communityId, int month, int year,
                                              String additionalReference, Charges charges, VacantFlats vacant,
                                              Target target) {
        if (target.limited() && (additionalReference == null || additionalReference.isBlank())) {
            throw new IllegalArgumentException(
                    "A run for one tower or one kind of resident needs a reference, such as 'Tower A lift levy'.");
        }
        if (canonicalBillingHelper == null) {
            throw new IllegalStateException("Billing is unavailable: flat resolution is not configured");
        }
        String key = idempotencyKey(communityId, month, year, additionalReference);

        Optional<BillingRun> existing = billingRunRepo.findByIdempotencyKey(key);
        if (existing.isPresent() && "COMPLETED".equals(existing.get().getStatus())) {
            return existing.get();
        }

        Community community = existing.map(BillingRun::getCommunity).orElseGet(() ->
                communityRepo.findById(communityId)
                        .orElseThrow(() -> new IllegalArgumentException("Community not found: " + communityId)));

        List<CanonicalBillingHelper.BillableUnit> units = new java.util.ArrayList<>(
                canonicalBillingHelper.resolveBillableUnits(
                        communityId, appUserRepo.findByCommunityIdAndIsActiveTrue(communityId)));
        if (target.limited()) {
            units.removeIf(unit -> unit.billedTo() == null || !target.includes(unit.billedTo()));
        } else if (vacant.include() && flatRepo != null) {
            units.addAll(vacantUnits(communityId, units, vacant).billable());
        }
        if (units.isEmpty()) {
            throw new IllegalStateException(target.limited()
                    ? "No flats match the tower or resident type you chose."
                    : "No flats to bill. Link residents to flats, or include vacant flats.");
        }

        BillingRun run = existing.orElseGet(() -> billingRunRepo.save(BillingRun.builder()
                .idempotencyKey(key)
                .community(community)
                .billingMonth(month)
                .billingYear(year)
                .runType("MAINTENANCE")
                .status("RUNNING")
                .totalFlats(units.size())
                .processedFlats(0)
                .failedFlats(0)
                .totalAmount(BigDecimal.ZERO)
                .gstAmount(BigDecimal.ZERO)
                .penaltyAmount(BigDecimal.ZERO)
                .startedAt(LocalDateTime.now())
                .build()));
        run.setStatus("RUNNING");
        run.setTotalFlats(units.size());
        run.setFailedFlats(0);

        return executeBillingRun(run, units, charges);
    }

    private static String idempotencyKey(Long communityId, int month, int year, String additionalReference) {
        String key = String.format("MAINT-%d-%04d%02d", communityId, year, month);
        return additionalReference == null || additionalReference.isBlank()
                ? key : key + "-" + additionalReference.trim().toUpperCase();
    }

    private BillingRun executeBillingRun(BillingRun run, List<CanonicalBillingHelper.BillableUnit> units,
                                         Charges charges) {
        LocalDate periodStart = LocalDate.of(run.getBillingYear(), run.getBillingMonth(), 1);
        LocalDate today = LocalDate.now();
        // A run raised part-way through its own month must not fall due before it was raised.
        LocalDate dueBase = today.getYear() == periodStart.getYear() && today.getMonth() == periodStart.getMonth()
                ? today : periodStart;
        LocalDate dueDate = dueBase.plusDays(charges.dueDays());
        String datePrefix = String.format("%04d%02d", run.getBillingYear(), run.getBillingMonth());
        long baseSeq = invoiceRepo.countByCommunityId(run.getCommunity().getId());
        BigDecimal runTotal = run.getTotalAmount() != null ? run.getTotalAmount() : BigDecimal.ZERO;
        BigDecimal runGst = run.getGstAmount() != null ? run.getGstAmount() : BigDecimal.ZERO;
        BigDecimal runPenalty = run.getPenaltyAmount() != null ? run.getPenaltyAmount() : BigDecimal.ZERO;
        BigDecimal sinkingFund = orZero(charges.sinkingFund());
        BigDecimal waterCharges = orZero(charges.waterCharges());
        BigDecimal parkingCharges = orZero(charges.parkingCharges());

        StringBuilder errorLog = new StringBuilder();

        Long communityId = run.getCommunity().getId();
        // Discounts belong to the month's main bill, not to an extra levy raised in the same month.
        boolean mainRun = idempotencyKey(communityId, run.getBillingMonth(), run.getBillingYear(), null)
                .equals(run.getIdempotencyKey());
        List<com.manacommunity.api.finance.discount.ScheduledDiscount> discounts =
                mainRun && scheduledDiscounts != null
                        ? scheduledDiscounts.forMonth(communityId, java.time.YearMonth.from(periodStart))
                        : List.of();
        LineGst.Rates rates = gstRates != null ? gstRates.ratesOn(communityId, periodStart) : LineGst.Rates.standard();

        for (CanonicalBillingHelper.BillableUnit unit : units) {
            AppUser resident = unit.billedTo();
            Optional<BillingRunLineItem> existingLine = lineItemRepo.findByBillingRunIdAndResidentIdAndFlatNo(
                    run.getId(), resident.getId(), unit.flatLabel());
            if (existingLine.isPresent() && "GENERATED".equals(existingLine.get().getStatus())) {
                continue;
            }
            BillingRunLineItem line = existingLine.orElseGet(() -> BillingRunLineItem.builder()
                    .billingRun(run)
                    .resident(resident)
                    .flatNo(unit.flatLabel())
                    .build());
            line.setDueDate(dueDate);
            line.setProcessedAt(LocalDateTime.now());

            try {
                BigDecimal fullMaintenance = orZero(charges.maintenancePerSqft()).multiply(unit.areaSqft())
                        .add(orZero(charges.flatRate()))
                        .setScale(2, RoundingMode.HALF_UP);
                BigDecimal discount = com.manacommunity.api.finance.discount.ScheduledDiscountService
                        .amountOff(discounts, fullMaintenance);
                BigDecimal maintenance = fullMaintenance.subtract(discount);
                BigDecimal taxable = maintenance.add(sinkingFund).add(parkingCharges).add(waterCharges);

                BigDecimal penalty = BigDecimal.ZERO;
                if (charges.applyPenalty()
                        && invoiceRepo.countByResidentIdAndStatus(resident.getId(), "OVERDUE") > 0) {
                    penalty = taxable.multiply(PENALTY_RATE).setScale(2, RoundingMode.HALF_UP);
                }

                BigDecimal cgst = BigDecimal.ZERO;
                BigDecimal sgst = BigDecimal.ZERO;
                if (charges.applyGst() && canonicalBillingHelper.isCommunityGstRegistered(run.getCommunity())) {
                    LineGst.Result gst = LineGst.compute(Map.of(
                            LineGst.Charge.MAINTENANCE, maintenance,
                            LineGst.Charge.SINKING_FUND, sinkingFund,
                            LineGst.Charge.PARKING, parkingCharges,
                            LineGst.Charge.WATER, waterCharges,
                            LineGst.Charge.PENALTY, penalty), rates);
                    cgst = gst.cgst();
                    sgst = gst.sgst();
                }

                BigDecimal total = taxable.add(cgst).add(sgst).add(penalty);
                String invoiceNumber = String.format("INV-%s-%04d", datePrefix, baseSeq + run.getProcessedFlats() + 1);

                Invoice invoice = invoiceRepo.save(Invoice.builder()
                        .invoiceNumber(invoiceNumber)
                        .resident(resident)
                        .community(run.getCommunity())
                        .taxableAmount(taxable)
                        .cgst(cgst)
                        .sgst(sgst)
                        .totalAmount(total)
                        .dueDate(dueDate)
                        .status("UNPAID")
                        .build());

                line.setMaintenanceAmount(maintenance);
                line.setDiscountAmount(discount);
                line.setSinkingFund(sinkingFund);
                line.setWaterCharges(waterCharges);
                line.setParkingCharges(parkingCharges);
                line.setPenaltyAmount(penalty);
                line.setCgst(cgst);
                line.setSgst(sgst);
                line.setTotalAmount(total);
                line.setStatus("GENERATED");
                line.setErrorMessage(null);
                line.setInvoice(invoice);
                lineItemRepo.save(line);

                ledgerService.recordBillingEntry(run.getCommunity().getId(), invoice);
                if (eventPublisher != null && total.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal tax = cgst.add(sgst);
                    BigDecimal base = total.subtract(tax).max(BigDecimal.ZERO);
                    eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                            .communityId(run.getCommunity().getId())
                            .sourceModule(SourceModule.MAINTENANCE)
                            .sourceDocumentType("MAINTENANCE_BILL_ISSUED")
                            .sourceDocumentId(invoice.getId())
                            .postingType(FinancialPostingCommand.PostingType.RECEIVABLE_INVOICE_ISSUED)
                            .baseAmount(base)
                            .taxAmount(tax)
                            .entryDate(LocalDate.now())
                            .narration("Maintenance invoice issued: " + invoice.getInvoiceNumber())
                            .build()));
                }

                run.setProcessedFlats(run.getProcessedFlats() + 1);
                run.setLastProcessedFlatId(resident.getId());
                runTotal = runTotal.add(total);
                runGst = runGst.add(cgst).add(sgst);
                runPenalty = runPenalty.add(penalty);

            } catch (Exception e) {
                log.error("Failed to bill flat {} in run {}", unit.flatLabel(), run.getId(), e);
                run.setFailedFlats(run.getFailedFlats() + 1);
                errorLog.append(String.format("Flat %s (user %d): %s\n",
                        unit.flatLabel(), resident.getId(), e.getMessage()));
                line.setMaintenanceAmount(BigDecimal.ZERO);
                line.setTotalAmount(BigDecimal.ZERO);
                line.setStatus("FAILED");
                line.setErrorMessage(e.getMessage());
                lineItemRepo.save(line);
            }
        }

        run.setTotalAmount(runTotal);
        run.setGstAmount(runGst);
        run.setPenaltyAmount(runPenalty);
        // A run with failures stays open so repeating the request retries only the failed flats.
        run.setStatus(run.getFailedFlats() > 0 ? "PARTIAL" : "COMPLETED");
        run.setCompletedAt(LocalDateTime.now());
        run.setErrorLog(errorLog.isEmpty() ? null : errorLog.toString());
        return billingRunRepo.save(run);
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    @Transactional(readOnly = true)
    public List<BillingRun> getBillingRuns(Long communityId) {
        return billingRunRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
    }

    @Transactional(readOnly = true)
    public BillingRun getBillingRunDetail(Long runId) {
        return billingRunRepo.findById(runId)
                .orElseThrow(() -> new IllegalArgumentException("Billing run not found: " + runId));
    }

    @Transactional(readOnly = true)
    public List<BillingRunLineItem> getLineItems(Long runId) {
        return lineItemRepo.findByBillingRunId(runId);
    }
}
