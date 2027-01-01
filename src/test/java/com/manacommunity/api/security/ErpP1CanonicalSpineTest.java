package com.manacommunity.api.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.accounting.repository.*;
import com.manacommunity.api.accounting.service.ImmutableAuditChainService;
import com.manacommunity.api.accounting.service.StatutoryTaxRuleService;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.dto.TrialBalanceDto;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.*;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus;
import com.manacommunity.api.cfbos.accounting.repository.*;
import com.manacommunity.api.cfbos.accounting.service.FinancialReportService;
import com.manacommunity.api.cfbos.accounting.service.FiscalYearService;
import com.manacommunity.api.cfbos.accounting.service.TrialBalanceService;
import com.manacommunity.api.cfbos.integrations.service.PaymentWebhookReconciliationService;
import com.manacommunity.api.cfbos.integrations.service.TallyXmlExportService;
import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoice;
import com.manacommunity.api.cfbos.invoice.enums.InvoiceStatus;
import com.manacommunity.api.cfbos.invoice.repository.CfbosInvoiceRepository;
import com.manacommunity.api.cfbos.payment.repository.CfbosPaymentRepository;
import com.manacommunity.api.cfbos.shared.sequence.service.DocumentSequenceService;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.controller.BillingController;
import com.manacommunity.api.finance.controller.ChequePaymentController;
import com.manacommunity.api.finance.controller.MaintenanceDuesController;
import com.manacommunity.api.finance.entity.*;
import com.manacommunity.api.finance.ledger.GeneralLedgerEntryService;
import com.manacommunity.api.finance.repository.*;
import com.manacommunity.api.finance.service.*;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.governance.entity.NocRequest;
import com.manacommunity.api.iot.metering.MeterBillingCycleSummary;
import com.manacommunity.api.iot.metering.MeterBillingCycleSummaryRepository;
import com.manacommunity.api.iot.metering.MeterTelemetryReadingRepository;
import com.manacommunity.api.iot.metering.SmartMeterServiceImpl;
import com.manacommunity.api.iot.metering.MeteringEnums.MeterBillingStatus;
import com.manacommunity.api.iot.metering.MeteringEnums.MeterType;
import com.manacommunity.api.iot.metering.engine.MeterPulseIngestionEngine;
import com.manacommunity.api.iot.metering.engine.UtilityTierSlabEngine;
import com.manacommunity.api.model.*;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.repository.RazorpayOrderRepository;
import com.manacommunity.api.platform.tenant.TenantContextHolder;
import com.manacommunity.api.procurement.entity.*;
import com.manacommunity.api.procurement.repository.*;
import com.manacommunity.api.procurement.service.ThreeWayMatchingService;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.service.BillingService;
import com.manacommunity.api.service.BudgetService;
import com.manacommunity.api.transactioncore.repository.TransactionIntentRepository;
import com.manacommunity.api.transactioncore.service.ManaTransactionCoreService;
import com.manacommunity.api.trip.p2p.service.TripP2PCollectService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageImpl;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ErpP1CanonicalSpineTest {

    @AfterEach
    void clearTenantContext() {
        TenantContextHolder.clear();
        TenantContext.clear();
    }

    private UserPrincipal adminPrincipal(Long userId, Long communityId) {
        return new UserPrincipal(userId, "admin@mana.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"),
                        new SimpleGrantedAuthority("ROLE_FINANCE_MANAGER"),
                        new SimpleGrantedAuthority("View Admin")),
                null, communityId);
    }

    private Community community(Long id, String name) {
        Community c = new Community();
        c.setId(id);
        c.setName(name);
        c.setActive(true);
        return c;
    }

    private AppUser resident(Long id, Community c, String name, String flatNo) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setCommunity(c);
        u.setFullName(name);
        u.setFlatNo(flatNo);
        u.setIsActive(true);
        return u;
    }

    @Test
    void billingController_computesSqftMaintenanceAndApplies7500GstCliffExcludingPureAgent() {
        Community comm = community(10L, "Mana Heights");
        AppUser admin = resident(1L, comm, "Admin", "ADMIN");
        AppUser smallFlatUser = resident(11L, comm, "Small Flat Resident", "A-101");
        AppUser largeFlatUser = resident(12L, comm, "Large Flat Resident", "A-901");

        FlatMembershipRepository fmRepo = mock(FlatMembershipRepository.class);
        when(fmRepo.findByUserIdWithFlatAndCommunity(11L)).thenReturn(List.of(
                FlatMembership.builder()
                        .user(smallFlatUser)
                        .flat(CommunityFlat.builder().id(101L).community(comm).udsSqft(new BigDecimal("1200.00"))
                                .verificationStatus("VERIFIED").build())
                        .isPrimaryResident(true)
                        .appAccessStatus("FULL_ACCESS")
                        .build()));
        when(fmRepo.findByUserIdWithFlatAndCommunity(12L)).thenReturn(List.of(
                FlatMembership.builder()
                        .user(largeFlatUser)
                        .flat(CommunityFlat.builder().id(102L).community(comm).udsSqft(new BigDecimal("1800.00"))
                                .verificationStatus("VERIFIED").build())
                        .isPrimaryResident(true)
                        .appAccessStatus("FULL_ACCESS")
                        .build()));

        com.manacommunity.api.finance.office.CommunityBillingSettingsRepository settingsRepo =
                mock(com.manacommunity.api.finance.office.CommunityBillingSettingsRepository.class);
        when(settingsRepo.findById(10L)).thenReturn(Optional.of(
                com.manacommunity.api.finance.office.CommunityBillingSettings.builder()
                        .communityId(10L)
                        .gstRegistered(true)
                        .gstin("29ABCDE1234F1Z5")
                        .build()));
        CanonicalBillingHelper helper = new CanonicalBillingHelper(fmRepo, settingsRepo, null);

        InvoiceRepository invoiceRepo = mock(InvoiceRepository.class);
        List<Invoice> saved = new ArrayList<>();
        when(invoiceRepo.countByCommunityId(10L)).thenReturn(0L);
        when(invoiceRepo.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice i = inv.getArgument(0);
            saved.add(i);
            return i;
        });

        BillingService billingService = mock(BillingService.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        CommunityRepository commRepo = mock(CommunityRepository.class);
        UserPrincipal principal = adminPrincipal(1L, 10L);
        when(loggedIn.resolve(principal)).thenReturn(admin);
        when(commRepo.findById(10L)).thenReturn(Optional.of(comm));
        when(userRepo.findByCommunityIdAndIsActiveTrue(10L)).thenReturn(List.of(smallFlatUser, largeFlatUser));

        BillingController controller = new BillingController(invoiceRepo, billingService, loggedIn, userRepo, commRepo);
        ReflectionTestUtils.setField(controller, "canonicalBillingHelper", helper);

        // 5.00/sqft maintenance + 400.00 water pass-through
        // A-101: 1200*5 = 6000 <= 7500 -> GST = 0, total = 6400
        // A-901: 1800*5 = 9000 > 7500 -> GST 18% on 9000 = 810+810 = 1620 (water 400 excluded), total = 11020
        BillingController.BulkBillingRequest req = new BillingController.BulkBillingRequest(
                new BigDecimal("5.00"), BigDecimal.ZERO, new BigDecimal("400.00"),
                BigDecimal.ZERO, true, 15, "2026-05");
        var resp = controller.generateBulk(principal, req);
        assertThat(resp.getBody()).containsEntry("generated", 2);
        assertThat(saved).hasSize(2);

        Invoice invSmall = saved.get(0);
        assertThat(invSmall.getTaxableAmount()).isEqualByComparingTo("6400.00");
        assertThat(invSmall.getCgst()).isEqualByComparingTo("0.00");
        assertThat(invSmall.getSgst()).isEqualByComparingTo("0.00");
        assertThat(invSmall.getTotalAmount()).isEqualByComparingTo("6400.00");

        Invoice invLarge = saved.get(1);
        assertThat(invLarge.getTaxableAmount()).isEqualByComparingTo("9400.00");
        assertThat(invLarge.getCgst()).isEqualByComparingTo("810.00");
        assertThat(invLarge.getSgst()).isEqualByComparingTo("810.00");
        assertThat(invLarge.getTotalAmount()).isEqualByComparingTo("11020.00");
    }

    @Test
    void maintenanceDuesController_rejectsEmptyGenerateAndReturnsRealAmounts() {
        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        GeneralLedgerEntryRepository glRepo = mock(GeneralLedgerEntryRepository.class);
        CommunityWalletService walletService = mock(CommunityWalletService.class);
        RazorpayProperties rzpProps = new RazorpayProperties();
        MaintenanceDuesController controller = new MaintenanceDuesController(
                invRepo, userRepo, glRepo, walletService, rzpProps,
                new com.manacommunity.api.finance.service.InvoiceSettlementService(invRepo,
                        mock(com.manacommunity.api.payments.repository.PaymentOrderRepository.class)));

        UserPrincipal principal = adminPrincipal(1L, 10L);
        assertThatThrownBy(() -> controller.generateBulkDues(Map.of(), principal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive billing rate");

        Community comm = community(10L, "Mana");
        AppUser res = resident(21L, comm, "Res", "B-202");
        Invoice realInv = Invoice.builder()
                .id(77L)
                .invoiceNumber("INV-202605-0077")
                .resident(res)
                .community(comm)
                .taxableAmount(new BigDecimal("4200.00"))
                .cgst(BigDecimal.ZERO)
                .sgst(BigDecimal.ZERO)
                .totalAmount(new BigDecimal("4200.00"))
                .status("PAID")
                .dueDate(LocalDate.now().plusDays(10))
                .paidAt(LocalDateTime.now())
                .build();
        when(invRepo.findByResidentIdOrderByGeneratedAtDesc(21L)).thenReturn(List.of(realInv));
        UserPrincipal resPrincipal = new UserPrincipal(21L, "res@mana.test", "", List.of(), null, 10L);

        var myBills = controller.getPaymentHistory(resPrincipal).getBody();
        assertThat(myBills).hasSize(1);
        assertThat(myBills.get(0).getTotalAmount()).isEqualByComparingTo("4200.00");
        assertThat(myBills.get(0).getReceiptUrl()).isEqualTo("/api/finance/maintenance/receipt/77/pdf");

        // Itemized charge breakdown from BillingRunLineItem in bills + filtered CSV statement
        var lineItemRepo = mock(com.manacommunity.api.repository.BillingRunLineItemRepository.class);
        controller.setLineItemRepository(lineItemRepo);
        realInv.setGeneratedAt(LocalDateTime.of(2026, 5, 1, 10, 0));
        Invoice waterOnlyInv = Invoice.builder()
                .id(78L).invoiceNumber("INV-202605-0078").resident(res).community(comm)
                .taxableAmount(new BigDecimal("3500.00")).cgst(new BigDecimal("315.00")).sgst(new BigDecimal("315.00"))
                .totalAmount(new BigDecimal("4130.00")).status("UNPAID")
                .dueDate(LocalDate.now().plusDays(10)).generatedAt(LocalDateTime.of(2026, 5, 2, 10, 0)).build();
        when(invRepo.findByResidentIdOrderByGeneratedAtDesc(21L)).thenReturn(List.of(realInv, waterOnlyInv));
        when(lineItemRepo.findByInvoiceIdIn(any())).thenReturn(List.of(BillingRunLineItem.builder()
                .invoice(waterOnlyInv)
                .maintenanceAmount(new BigDecimal("2500.00"))
                .sinkingFund(new BigDecimal("500.00"))
                .waterCharges(new BigDecimal("300.00"))
                .parkingCharges(new BigDecimal("200.00"))
                .penaltyAmount(new BigDecimal("50.00"))
                .discountAmount(new BigDecimal("100.00"))
                .totalAmount(new BigDecimal("4130.00"))
                .dueDate(waterOnlyInv.getDueDate())
                .build()));

        var pendingBills = controller.getPendingBills(resPrincipal).getBody();
        assertThat(pendingBills).hasSize(1);
        assertThat(pendingBills.get(0).getMaintenanceAmount()).isEqualByComparingTo("2500.00");
        assertThat(pendingBills.get(0).getWaterCharges()).isEqualByComparingTo("300.00");
        assertThat(pendingBills.get(0).getSinkingFund()).isEqualByComparingTo("500.00");
        assertThat(pendingBills.get(0).getParkingCharges()).isEqualByComparingTo("200.00");
        assertThat(pendingBills.get(0).getPenaltyLateFee()).isEqualByComparingTo("50.00");
        assertThat(pendingBills.get(0).getDiscountAmount()).isEqualByComparingTo("100.00");
        assertThat(pendingBills.get(0).getCharges()).extracting(MaintenanceDuesController.BillChargeDto::getItem)
                .contains("Maintenance Charge", "Sinking Fund Reserve", "Water Consumption Charges",
                        "Parking Charges", "Late Penalty Surcharge", "Scheduled Discount");

        byte[] csvBytes = controller.downloadStatement(null, null, null, "WATER", resPrincipal).getBody();
        String csv = new String(csvBytes, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).contains("Maintenance,Sinking Fund,Water,Parking,Penalty,Discount");
        assertThat(csv).contains("INV-202605-0078").contains("300.00");
        assertThat(csv).doesNotContain("INV-202605-0077");
    }

    @Test
    void smartMeterSync_createsRealCfbosInvoiceInsteadOfDummyOffset() {
        com.manacommunity.api.iot.metering.SmartMeterRepository meterRepo =
                mock(com.manacommunity.api.iot.metering.SmartMeterRepository.class);
        MeterTelemetryReadingRepository readingRepo = mock(MeterTelemetryReadingRepository.class);
        MeterBillingCycleSummaryRepository summaryRepo = mock(MeterBillingCycleSummaryRepository.class);
        CommunityRepository commRepo = mock(CommunityRepository.class);
        MeterPulseIngestionEngine ingestionEngine = mock(MeterPulseIngestionEngine.class);
        UtilityTierSlabEngine slabEngine = mock(UtilityTierSlabEngine.class);
        SimpMessagingTemplate ws = mock(SimpMessagingTemplate.class);
        CfbosInvoiceRepository cfbosInvRepo = mock(CfbosInvoiceRepository.class);

        Community comm = community(5L, "Mana Eco");
        com.manacommunity.api.iot.metering.SmartMeter meter = com.manacommunity.api.iot.metering.SmartMeter.builder()
                .id(8L).community(comm).meterSerialNumber("SM-8").unitNumber("C-303").meterType(MeterType.ELECTRICITY_METER).build();
        MeterBillingCycleSummary summary = MeterBillingCycleSummary.builder()
                .id(42L).meter(meter).community(comm).unitNumber("C-303").meterType(MeterType.ELECTRICITY_METER)
                .billingMonth("2026-05").startReading(BigDecimal.ZERO).endReading(new BigDecimal("150"))
                .totalUnitsConsumed(new BigDecimal("150")).slabAmount(new BigDecimal("1275.00"))
                .billingStatus(MeterBillingStatus.PENDING_SYNC).build();

        when(summaryRepo.findByCommunityIdAndBillingMonth(5L, "2026-05")).thenReturn(List.of(summary));
        when(cfbosInvRepo.save(any(CfbosInvoice.class))).thenAnswer(inv -> {
            CfbosInvoice ci = inv.getArgument(0);
            ci.setId(9901L);
            return ci;
        });

        SmartMeterServiceImpl svc = new SmartMeterServiceImpl(
                meterRepo, readingRepo, summaryRepo, commRepo, ingestionEngine, slabEngine, ws);
        ReflectionTestUtils.setField(svc, "cfbosInvoiceRepository", cfbosInvRepo);

        var dtos = svc.syncMonthlyBillingToCfbos(5L, "2026-05");
        assertThat(dtos).hasSize(1);
        assertThat(dtos.get(0).getCfbosInvoiceId()).isEqualTo(9901L);
        assertThat(dtos.get(0).getBillingStatus()).isEqualTo(MeterBillingStatus.BILLED_IN_CFBOS);
        verify(cfbosInvRepo).save(argThat(ci -> ci.getTotalAmount().compareTo(new BigDecimal("1275.00")) == 0));
    }

    @Test
    void accountingEngine_blocksJournalPostingInsideFrozenPeriod() {
        JournalEntryRepository jeRepo = mock(JournalEntryRepository.class);
        JournalLineRepository jlRepo = mock(JournalLineRepository.class);
        AccountRepository acctRepo = mock(AccountRepository.class);
        FiscalYearRepository fyRepo = mock(FiscalYearRepository.class);
        AccountingPeriodRepository periodRepo = mock(AccountingPeriodRepository.class);
        DocumentSequenceService seqSvc = mock(DocumentSequenceService.class);
        CommunitySettingsRepository settingsRepo = mock(CommunitySettingsRepository.class);

        FiscalYear fy = FiscalYear.builder().id(1L).communityId(10L).name("FY 2026-27")
                .startDate(LocalDate.of(2026, 4, 1)).endDate(LocalDate.of(2027, 3, 31)).isCurrent(true).build();
        when(fyRepo.findByIsCurrentTrueAndCommunityId(10L)).thenReturn(Optional.of(fy));
        CommunitySettings settings = CommunitySettings.builder()
                .accountingFreezeDate(LocalDate.of(2026, 4, 30)).build();
        when(settingsRepo.findByCommunityId(10L)).thenReturn(Optional.of(settings));

        AccountingEngine engine = new AccountingEngine(jeRepo, jlRepo, acctRepo, fyRepo, periodRepo, seqSvc);
        ReflectionTestUtils.setField(engine, "accountingFreezeChecker", new AccountingFreezeChecker(settingsRepo));

        JournalEntryRequest req = JournalEntryRequest.builder()
                .communityId(10L)
                .entryDate(LocalDate.of(2026, 4, 15))
                .narration("Backdated frozen entry")
                .lines(List.of(
                        JournalEntryRequest.LineRequest.builder().accountCode("1010").debitAmount(new BigDecimal("500")).build(),
                        JournalEntryRequest.LineRequest.builder().accountCode("3100").creditAmount(new BigDecimal("500")).build()))
                .build();

        assertThatThrownBy(() -> engine.createAndPostJournalEntry(req))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Period is frozen");
    }

    @Test
    void chequeClearAndBounce_updateLinkedInvoiceAndPostBalancedGl() {
        ChequePaymentRecordRepository chequeRepo = mock(ChequePaymentRecordRepository.class);
        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        GeneralLedgerEntryRepository gleRepo = mock(GeneralLedgerEntryRepository.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<GeneralLedgerEntryService> selfProvider = mock(ObjectProvider.class);
        GeneralLedgerEntryService glService = new GeneralLedgerEntryService(gleRepo, selfProvider);
        when(selfProvider.getObject()).thenReturn(glService);

        ChequePaymentRecord cheque = ChequePaymentRecord.builder()
                .id(50L).communityId(10L).invoiceId(88L).amount(new BigDecimal("5000.00"))
                .chequeNumber("CHQ-1122").bankName("HDFC").status("DEPOSITED").build();
        Invoice invoice = Invoice.builder()
                .id(88L).invoiceNumber("INV-88").totalAmount(new BigDecimal("5000.00"))
                .status("UNPAID").community(community(10L, "Mana")).build();

        when(chequeRepo.findById(50L)).thenReturn(Optional.of(cheque));
        when(chequeRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(invRepo.findByIdAndCommunityId(88L, 10L)).thenReturn(Optional.of(invoice));
        when(invRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        ChequePaymentController controller = new ChequePaymentController(chequeRepo);
        ReflectionTestUtils.setField(controller, "invoiceRepository", invRepo);
        ReflectionTestUtils.setField(controller, "generalLedgerEntryService", glService);

        UserPrincipal principal = adminPrincipal(1L, 10L);
        ChequePaymentRecord cleared = controller.clear(principal, 50L, Map.of()).getBody();
        assertThat(cleared.getStatus()).isEqualTo("CLEARED");
        assertThat(invoice.getStatus()).isEqualTo("PAID");
        verify(gleRepo, atLeast(2)).save(argThat(e ->
                "CHEQUE_CLEAR".equals(e.getReferenceType()) && "CHQ-50".equals(e.getReferenceId())));

        ChequePaymentRecord bounced = controller.bounce(principal, 50L, Map.of("remarks", "Insufficient funds")).getBody();
        assertThat(bounced.getStatus()).isEqualTo("BOUNCED");
        assertThat(invoice.getStatus()).isEqualTo("OVERDUE");
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo("5250.00");
        verify(gleRepo, atLeast(2)).save(argThat(e ->
                "CHEQUE_BOUNCE".equals(e.getReferenceType()) || "CHEQUE_BOUNCE_FEE".equals(e.getReferenceType())));
    }

    @Test
    void razorpayWebhook_settlesCfbosInvoiceAndPostsGl() {
        CfbosPaymentRepository payRepo = mock(CfbosPaymentRepository.class);
        TransactionIntentRepository intentRepo = mock(TransactionIntentRepository.class);
        ManaTransactionCoreService coreSvc = mock(ManaTransactionCoreService.class);
        RazorpayOrderRepository rzpRepo = mock(RazorpayOrderRepository.class);
        TripP2PCollectService p2pSvc = mock(TripP2PCollectService.class);
        CfbosInvoiceRepository cfbosInvRepo = mock(CfbosInvoiceRepository.class);
        GeneralLedgerEntryRepository gleRepo = mock(GeneralLedgerEntryRepository.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<GeneralLedgerEntryService> selfProvider = mock(ObjectProvider.class);
        GeneralLedgerEntryService glService = new GeneralLedgerEntryService(gleRepo, selfProvider);
        when(selfProvider.getObject()).thenReturn(glService);

        CfbosInvoice inv = CfbosInvoice.builder()
                .id(301L).communityId(10L).invoiceNumber("INV-CF-301")
                .totalAmount(new BigDecimal("8500.00")).balanceDue(new BigDecimal("8500.00"))
                .amountPaid(BigDecimal.ZERO).status(InvoiceStatus.ISSUED).build();
        when(cfbosInvRepo.findById(301L)).thenReturn(Optional.of(inv));

        PaymentWebhookReconciliationService svc = new PaymentWebhookReconciliationService(
                payRepo, intentRepo, coreSvc, rzpRepo, p2pSvc);
        ReflectionTestUtils.setField(svc, "cfbosInvoiceRepository", cfbosInvRepo);
        ReflectionTestUtils.setField(svc, "generalLedgerEntryService", glService);

        Map<String, Object> payload = Map.of(
                "id", "evt_cfbos_301",
                "event", "payment.captured",
                "payload", Map.of("payment", Map.of("entity", Map.of(
                        "id", "pay_301",
                        "order_id", "order_301",
                        "amount", 850000L,
                        "method", "upi",
                        "notes", Map.of("cfbosInvoiceId", "301")))));

        assertThat(svc.processRazorpayWebhook(payload, "sig")).isTrue();
        assertThat(inv.getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(inv.getBalanceDue()).isEqualByComparingTo("0.00");
        verify(gleRepo, times(2)).save(any(GeneralLedgerEntry.class));
    }

    @Test
    void tallyXmlAndFinancialStatements_useRealLedgerDataAndFiscalCloseRollsForward() {
        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        Community comm = community(10L, "Mana Residency");
        AppUser flatUser = resident(11L, comm, "Priya", "D-404");
        Invoice paid = Invoice.builder()
                .id(15L).invoiceNumber("INV-REAL-15").community(comm).resident(flatUser)
                .totalAmount(new BigDecimal("9250.00")).status("PAID").paidAt(LocalDateTime.now()).build();
        when(invRepo.findByCommunityIdAndStatusOrderByGeneratedAtDesc(eq(10L), eq("PAID"), any()))
                .thenReturn(new PageImpl<>(List.of(paid)));

        TallyXmlExportService tally = new TallyXmlExportService();
        ReflectionTestUtils.setField(tally, "invoiceRepository", invRepo);
        String xml = tally.exportReceiptVouchers(10L, LocalDate.now().minusDays(7), LocalDate.now().plusDays(1));
        assertThat(xml).contains("9250.00").doesNotContain("5500.00").contains("INV-REAL-15");

        // SocietyFinanceService real Income & Expenditure and Cash/Bank Book
        GeneralLedgerEntryRepository glRepo = mock(GeneralLedgerEntryRepository.class);
        when(glRepo.findByCommunityIdOrderByEntryDateDesc(10L)).thenReturn(List.of(
                GeneralLedgerEntry.builder().id(1L).communityId(10L).entryDate(LocalDate.now())
                        .voucherNumber("RCP-1").accountCode("1010").accountName("Operating Bank")
                        .debit(new BigDecimal("9250.00")).credit(BigDecimal.ZERO).description("Maint Receipt").build(),
                GeneralLedgerEntry.builder().id(2L).communityId(10L).entryDate(LocalDate.now())
                        .voucherNumber("RCP-1").accountCode("3010").accountName("Maintenance Collections")
                        .debit(BigDecimal.ZERO).credit(new BigDecimal("9250.00")).description("Maintenance fee").build(),
                GeneralLedgerEntry.builder().id(3L).communityId(10L).entryDate(LocalDate.now())
                        .voucherNumber("EXP-1").accountCode("5200").accountName("Security Services")
                        .debit(new BigDecimal("3000.00")).credit(BigDecimal.ZERO).description("Security guards").build()));
        when(glRepo.sumIncomeCredits(eq(10L), any(), any())).thenReturn(new BigDecimal("9250.00"));
        when(glRepo.sumExpenseDebits(eq(10L), any(), any())).thenReturn(new BigDecimal("3000.00"));

        SocietyFinanceService socFin = new SocietyFinanceService(
                mock(SocietyExpenseRepository.class), mock(SocietyVendorBillRepository.class),
                mock(FinanceInvoiceRepository.class), mock(ChartOfAccountRepository.class), glRepo);
        // the entries are dated today, so ask for the April to March year that today falls in
        int fyStartYear = LocalDate.now().getMonthValue() >= 4 ? LocalDate.now().getYear() : LocalDate.now().getYear() - 1;
        Map<String, Object> pnl = socFin.getIncomeExpenseStatement(10L, fyStartYear + "-" + (fyStartYear + 1));
        assertThat((BigDecimal) socFin.getIncomeExpenseStatement(10L, null).get("maintenanceCollections")).isEqualByComparingTo("9250.00");
        assertThat((BigDecimal) pnl.get("maintenanceCollections")).isEqualByComparingTo("9250.00");
        assertThat((BigDecimal) pnl.get("securityExpenses")).isEqualByComparingTo("3000.00");
        Map<String, Object> bankBook = socFin.getBankBook(10L, LocalDate.now().minusDays(5), LocalDate.now().plusDays(1));
        assertThat((BigDecimal) bankBook.get("closingBalance")).isEqualByComparingTo("9250.00");

        // CFBOS TrialBalanceService & FiscalYearService period close rollover
        AccountRepository acctRepo = mock(AccountRepository.class);
        FiscalYearRepository fyRepo = mock(FiscalYearRepository.class);
        JournalLineRepository jlRepo = mock(JournalLineRepository.class);
        AccountingPeriodRepository periodRepo = mock(AccountingPeriodRepository.class);
        FiscalYear fy25 = FiscalYear.builder().id(25L).communityId(10L).name("FY 2025-26")
                .startDate(LocalDate.of(2025, 4, 1)).endDate(LocalDate.of(2026, 3, 31)).status("OPEN").isCurrent(true).build();
        Account bank = Account.builder().id(1L).communityId(10L).code("1010").name("HDFC Bank")
                .accountType(AccountType.ASSET).isBankAccount(true).openingBalance(BigDecimal.ZERO).build();
        Account rev = Account.builder().id(2L).communityId(10L).code("4100").name("Maint Income")
                .accountType(AccountType.INCOME).openingBalance(BigDecimal.ZERO).build();
        Account equity = Account.builder().id(3L).communityId(10L).code("3000").name("Retained Surplus")
                .accountType(AccountType.EQUITY).openingBalance(BigDecimal.ZERO).build();
        JournalEntry je = JournalEntry.builder().id(9L).entryNumber("JE-9").entryDate(LocalDate.of(2026, 3, 15))
                .fiscalYear(fy25).status(JournalEntryStatus.POSTED).build();

        when(fyRepo.findById(25L)).thenReturn(Optional.of(fy25));
        when(acctRepo.findByCommunityIdAndIsActiveTrue(10L)).thenReturn(List.of(bank, rev, equity));
        when(jlRepo.findPostedLinesForFiscalYear(25L, 10L)).thenReturn(List.of(
                JournalLine.builder().account(bank).journalEntry(je).debitAmount(new BigDecimal("12000.00")).creditAmount(BigDecimal.ZERO).build(),
                JournalLine.builder().account(rev).journalEntry(je).debitAmount(BigDecimal.ZERO).creditAmount(new BigDecimal("12000.00")).build()));

        TrialBalanceService tbService = new TrialBalanceService(acctRepo, fyRepo);
        ReflectionTestUtils.setField(tbService, "journalLineRepository", jlRepo);
        TrialBalanceDto tb = tbService.generate(25L);
        assertThat(tb.getTotalDebit()).isEqualByComparingTo("12000.00");
        assertThat(tb.getTotalCredit()).isEqualByComparingTo("12000.00");

        FinancialReportService repSvc = new FinancialReportService(acctRepo, fyRepo, tbService);
        ReflectionTestUtils.setField(repSvc, "journalLineRepository", jlRepo);
        assertThat(repSvc.generateProfitAndLoss(25L).getNetProfit()).isEqualByComparingTo("12000.00");
        assertThat(repSvc.generateCashOrBankBook(25L, true, null, null).getNetCashFlow()).isEqualByComparingTo("12000.00");

        FiscalYearService fySvc = new FiscalYearService(fyRepo, periodRepo);
        ReflectionTestUtils.setField(fySvc, "accountRepository", acctRepo);
        ReflectionTestUtils.setField(fySvc, "trialBalanceService", tbService);
        when(fyRepo.save(any(FiscalYear.class))).thenAnswer(inv -> {
            FiscalYear f = inv.getArgument(0);
            if (f.getId() == null) f.setId(26L);
            return f;
        });
        Map<String, Object> closed = fySvc.closeFiscalYearAndRollover(25L, 1L);
        assertThat(closed).containsEntry("closedFiscalYearName", "FY 2025-26");
        assertThat((BigDecimal) closed.get("netSurplusTransferredToEquity")).isEqualByComparingTo("12000.00");
        assertThat(equity.getOpeningBalance()).isEqualByComparingTo("12000.00");
    }

    @Test
    void procurementThreeWayMatch_postsGlWithTdsAndEnforcesBudgetAndCreditNoteAndPdfs() {
        // 1. Budget allocation & overrun enforcement
        BudgetAllocationRepository budgetRepo = mock(BudgetAllocationRepository.class);
        BudgetAllocation alloc = BudgetAllocation.builder()
                .id(1L).communityId(10L).financialYear(BudgetService.currentFinancialYearCode())
                .category(ExpenseCategory.OpEx_Maintenance)
                .allocatedAmount(new BigDecimal("50000.00")).spentAmount(new BigDecimal("10000.00")).build();
        when(budgetRepo.findByCommunityIdAndFinancialYearAndCategory(
                10L, BudgetService.currentFinancialYearCode(), ExpenseCategory.OpEx_Maintenance))
                .thenReturn(Optional.of(alloc));
        BudgetService budgetService = new BudgetService(budgetRepo);

        ProcPurchaseOrderRepository poRepo = mock(ProcPurchaseOrderRepository.class);
        ProcGoodsReceiptRepository grnRepo = mock(ProcGoodsReceiptRepository.class);
        ProcVendorInvoiceRepository vInvRepo = mock(ProcVendorInvoiceRepository.class);
        ProcApprovalWorkflowRepository wfRepo = mock(ProcApprovalWorkflowRepository.class);
        GeneralLedgerEntryRepository gleRepo = mock(GeneralLedgerEntryRepository.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<GeneralLedgerEntryService> selfProvider = mock(ObjectProvider.class);
        GeneralLedgerEntryService glSvc = new GeneralLedgerEntryService(gleRepo, selfProvider);
        when(selfProvider.getObject()).thenReturn(glSvc);
        SocietyVendorBillRepository vendorBillRepo = mock(SocietyVendorBillRepository.class);

        StatutoryTaxRuleService taxRuleSvc = new StatutoryTaxRuleService(
                mock(TaxRuleVersionRepository.class), mock(VendorPanRegistryRepository.class),
                mock(VendorFyTdsLedgerRepository.class), mock(TaxCalculationSnapshotRepository.class),
                mock(TaxRecalculationBatchRepository.class), mock(TaxAdjustmentNoteRepository.class),
                new ImmutableAuditChainService(mock(AuditLedgerEntryRepository.class), new ObjectMapper()));

        ThreeWayMatchingService matchSvc = new ThreeWayMatchingService(poRepo, grnRepo, vInvRepo, wfRepo);
        ReflectionTestUtils.setField(matchSvc, "generalLedgerEntryService", glSvc);
        ReflectionTestUtils.setField(matchSvc, "statutoryTaxRuleService", taxRuleSvc);
        ReflectionTestUtils.setField(matchSvc, "budgetService", budgetService);
        ReflectionTestUtils.setField(matchSvc, "vendorBillRepository", vendorBillRepo);

        ProcPurchaseOrder po = new ProcPurchaseOrder();
        po.setId(1L);
        po.setCommunityId(10L);
        po.setPoNumber("PO-1");
        po.setVendorName("Otis Elevators");
        po.setCategory("ELEVATOR");
        po.setTotalAmount(new BigDecimal("35000.00"));
        ProcPoLineItem item = new ProcPoLineItem();
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal("35000.00"));
        po.setLineItems(List.of(item));

        ProcGoodsReceipt grn = new ProcGoodsReceipt();
        grn.setId(2L);
        grn.setQuantityReceived(1);
        grn.setReceivedValue(new BigDecimal("35000.00"));

        ProcVendorInvoice vInv = new ProcVendorInvoice();
        vInv.setId(3L);
        vInv.setCommunityId(10L);
        vInv.setInvoiceNumber("VI-3");
        vInv.setPurchaseOrder(po);
        vInv.setInvoiceAmount(new BigDecimal("35000.00"));
        vInv.setGstAmount(BigDecimal.ZERO);
        vInv.setInvoiceDate(LocalDate.now());
        matchSvc.applyStatutoryTds(vInv, "AAACO1234F", "194C");
        // Company PAN under Sec 194C (> 30,000 single payment) -> 2% TDS = 700.00
        assertThat(vInv.getTdsDeducted()).isEqualByComparingTo("700.00");
        assertThat(vInv.getNetPayable()).isEqualByComparingTo("34300.00");

        when(vInvRepo.findById(3L)).thenReturn(Optional.of(vInv));
        when(grnRepo.findByPurchaseOrderId(1L)).thenReturn(List.of(grn));

        ThreeWayMatchingService.MatchResult matchRes = matchSvc.performThreeWayMatch(3L);
        assertThat(matchRes.matched()).isTrue();
        assertThat(vInv.getStatus()).isEqualTo(ProcVendorInvoice.InvoiceStatus.APPROVED);
        assertThat(alloc.getSpentAmount()).isEqualByComparingTo("45000.00"); // 10k + 35k
        verify(gleRepo, times(4)).save(any(GeneralLedgerEntry.class)); // Exp->Payable (2) + Payable->TDS (2)
        verify(vendorBillRepo).save(argThat(b -> b.getNetPayable().compareTo(new BigDecimal("34300.00")) == 0));

        // Exceed remaining budget (45k + 10k > 50k allocated)
        ProcVendorInvoice overBudgetInv = new ProcVendorInvoice();
        overBudgetInv.setId(4L);
        overBudgetInv.setCommunityId(10L);
        overBudgetInv.setPurchaseOrder(po);
        overBudgetInv.setInvoiceAmount(new BigDecimal("10000.00"));
        overBudgetInv.setGstAmount(BigDecimal.ZERO);
        assertThatThrownBy(() -> matchSvc.postApprovedInvoiceToGlAndBudget(overBudgetInv))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Budget exceeded");

        // 2. Credit Note invoice reduction + GL reversal
        TenantContextHolder.set(10L);
        FinanceCreditNoteRepository cnRepo = mock(FinanceCreditNoteRepository.class);
        FinanceInvoiceRepository fiRepo = mock(FinanceInvoiceRepository.class);
        FinanceCreditNote cn = FinanceCreditNote.builder()
                .id(12L).communityId(10L).code("CN/012").status("Open")
                .grandTotal(new BigDecimal("500.00")).docDate(LocalDate.now()).build();
        FinanceInvoice fi = FinanceInvoice.builder()
                .id(70L).communityId(10L).grandTotal(new BigDecimal("2000.00")).status("Unpaid").build();
        when(cnRepo.findByIdAndCommunityId(12L, 10L)).thenReturn(Optional.of(cn));
        when(cnRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(fiRepo.findByIdAndCommunityId(70L, 10L)).thenReturn(Optional.of(fi));

        FinanceCreditNoteService cnSvc = new FinanceCreditNoteService(cnRepo);
        ReflectionTestUtils.setField(cnSvc, "financeInvoiceRepository", fiRepo);
        ReflectionTestUtils.setField(cnSvc, "generalLedgerEntryService", glSvc);
        var appliedCn = cnSvc.applyToInvoice(12L, 70L, 10L);
        assertThat(appliedCn.getStatus()).isEqualTo("Applied");
        assertThat(fi.getGrandTotal()).isEqualByComparingTo("1500.00");

        // 3. Real OpenPDF binary generation
        ErpPdfGeneratorService pdfSvc = new ErpPdfGeneratorService();
        byte[] receiptPdf = pdfSvc.generateReceiptPdf(
                "RCP-1", "INV-1", LocalDateTime.now(), "Aarav", "A-101", "UPI", new BigDecimal("4200.00"));
        assertThat(receiptPdf.length).isGreaterThan(200);
        assertThat(new String(receiptPdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        NocRequest noc = NocRequest.builder()
                .id(5L).communityId(10L).residentId(11L).nocType("PASSPORT")
                .nocNumber("NOC/2026/0005").status("APPROVED").description("Residential proof")
                .validUntil(LocalDate.now().plusMonths(6)).build();
        byte[] nocPdf = pdfSvc.generateNocPdf(noc);
        assertThat(nocPdf.length).isGreaterThan(200);
        assertThat(new String(nocPdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }
}
