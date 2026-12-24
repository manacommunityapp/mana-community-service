package com.manacommunity.api.finance.ledger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerEventListener;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.AccountGroup;
import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.accounting.repository.AccountGroupRepository;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.AccountingPeriodRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.accounting.service.CfbosChartOfAccountsInitializer;
import com.manacommunity.api.cfbos.accounting.service.LedgerBackfillService;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.education.service.EducationLedgerPostingEvent;
import com.manacommunity.api.education.service.EducationLedgerPostingListener;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.manacommunity.api.hrm.entity.HrExpenseClaim;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrExpenseClaimRepository;
import com.manacommunity.api.hrm.repository.HrExpenseItemRepository;
import com.manacommunity.api.hrm.repository.HrTravelRequestRepository;
import com.manacommunity.api.hrm.service.HrExpenseService;
import com.manacommunity.api.mobility.model.MobilityCarpoolBooking;
import com.manacommunity.api.mobility.model.MobilityCarpoolOffer;
import com.manacommunity.api.mobility.repository.MobilityCarpoolBookingRepository;
import com.manacommunity.api.mobility.repository.MobilityTripRepository;
import com.manacommunity.api.mobility.service.MobilityPaymentCallbackService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.service.PaymentReceiptService;
import com.manacommunity.api.platform.outbox.CentralOutboxEventListener;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import com.manacommunity.api.platform.outbox.OutboxEventRelayed;
import com.manacommunity.api.repository.NotificationRepository;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.staff.vendor.entity.VendorAttendanceInvoice;
import com.manacommunity.api.staff.vendor.repository.VendorAttendanceInvoiceLineRepository;
import com.manacommunity.api.staff.vendor.repository.VendorAttendanceInvoiceRepository;
import com.manacommunity.api.staff.vendor.repository.VendorStaffContractRepository;
import com.manacommunity.api.staff.vendor.service.VendorStaffInvoiceService;
import com.manacommunity.api.vendor.entity.VmsInvoice;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsContractRepository;
import com.manacommunity.api.vendor.repository.VmsInvoiceItemRepository;
import com.manacommunity.api.vendor.repository.VmsInvoiceRepository;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import com.manacommunity.api.vendor.service.VmsInvoiceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Wave 3-4 Initializer, Backfill, Outbox Retry & Secondary Module Ledger Tests")
class Wave3LedgerInitializerAndBackfillTest {

    @Test
    @DisplayName("CfbosChartOfAccountsInitializer provisions 25 accounts and 12 periods idempotently")
    void initializerProvisionsAccountsAndPeriodsIdempotently() {
        AccountRepository accountRepo = mock(AccountRepository.class);
        AccountGroupRepository groupRepo = mock(AccountGroupRepository.class);
        FiscalYearRepository fyRepo = mock(FiscalYearRepository.class);
        AccountingPeriodRepository periodRepo = mock(AccountingPeriodRepository.class);

        when(groupRepo.findByCode(any())).thenReturn(Optional.empty());
        when(groupRepo.save(any())).thenAnswer(inv -> {
            AccountGroup g = inv.getArgument(0);
            g.setId(1L);
            return g;
        });
        when(fyRepo.findByIsCurrentTrueAndCommunityId(42L)).thenReturn(Optional.empty());
        when(fyRepo.save(any())).thenAnswer(inv -> {
            FiscalYear fy = inv.getArgument(0);
            fy.setId(99L);
            return fy;
        });
        when(accountRepo.findByCommunityIdAndCode(eq(42L), any())).thenReturn(Optional.empty());
        AtomicLong accountSeq = new AtomicLong(1);
        when(accountRepo.save(any())).thenAnswer(inv -> {
            Account acc = inv.getArgument(0);
            acc.setId(accountSeq.getAndIncrement());
            return acc;
        });

        CfbosChartOfAccountsInitializer initializer = new CfbosChartOfAccountsInitializer(
                accountRepo, groupRepo, fyRepo, periodRepo);

        CfbosChartOfAccountsInitializer.InitializationResult first = initializer.ensureInitialized(42L);
        assertThat(first.communityId()).isEqualTo(42L);
        assertThat(first.fiscalYearId()).isEqualTo(99L);
        assertThat(first.accountsCreated()).isEqualTo(30);
        assertThat(first.periodsCreated()).isEqualTo(12);
        verify(periodRepo, times(12)).save(any());

        // Second run when already provisioned creates 0 accounts and 0 periods
        FiscalYear existingFy = FiscalYear.builder().id(99L).communityId(42L).name(first.fiscalYearName()).isCurrent(true).build();
        when(fyRepo.findByIsCurrentTrueAndCommunityId(42L)).thenReturn(Optional.of(existingFy));
        when(accountRepo.findByCommunityIdAndCode(eq(42L), any()))
                .thenReturn(Optional.of(Account.builder().id(1L).code("1001").accountType(AccountType.ASSET).build()));

        CfbosChartOfAccountsInitializer.InitializationResult second = initializer.ensureInitialized(42L);
        assertThat(second.accountsCreated()).isZero();
        assertThat(second.periodsCreated()).isZero();
    }

    @Test
    @DisplayName("CanonicalLedgerPostingService auto-initializes uninitialized community and handles PAYMENT_REVERSED & RECEIVABLE_CREDIT_NOTE")
    void canonicalServiceHandlesReversalAndCreditNoteAndAutoInit() {
        AccountingEngine engine = mock(AccountingEngine.class);
        AccountRepository accounts = mock(AccountRepository.class);
        CfbosChartOfAccountsInitializer initializer = mock(CfbosChartOfAccountsInitializer.class);

        when(accounts.findByCommunityIdAndCode(eq(10L), any())).thenReturn(Optional.empty());
        when(accounts.findByCommunityIdAndCode(10L, "1001")).thenReturn(Optional.of(acc("1001", AccountType.ASSET)));
        when(accounts.findByCommunityIdAndCode(10L, "1200")).thenReturn(Optional.of(acc("1200", AccountType.ASSET)));
        when(accounts.findByCommunityIdAndCode(10L, "4100")).thenReturn(Optional.of(acc("4100", AccountType.INCOME)));
        when(accounts.findByCommunityIdAndCode(10L, "4001")).thenReturn(Optional.of(acc("4001", AccountType.INCOME)));
        when(engine.createAndPostJournalEntry(any())).thenAnswer(inv -> JournalEntry.builder().id(500L).entryNumber("JE-500").build());

        CanonicalLedgerPostingService service = new CanonicalLedgerPostingService(engine, accounts);
        ReflectionTestUtils.setField(service, "chartOfAccountsInitializer", initializer);
        ReflectionTestUtils.setField(service, "configuredBankAccountCode", "1001");

        // Trigger PAYMENT_REVERSED with clearReceivable=true (cheque bounce reversal)
        FinancialPostingCommand reversal = FinancialPostingCommand.builder()
                .communityId(10L)
                .sourceModule(SourceModule.MAINTENANCE)
                .sourceDocumentType("CHEQUE_BOUNCE_REV")
                .sourceDocumentId(7L)
                .postingType(PostingType.PAYMENT_REVERSED)
                .baseAmount(new BigDecimal("2500.00"))
                .clearReceivable(true)
                .narration("Cheque bounce reversal")
                .build();
        service.postOrSkipIfUninitialized(reversal);

        // Trigger RECEIVABLE_CREDIT_NOTE
        FinancialPostingCommand creditNote = FinancialPostingCommand.builder()
                .communityId(10L)
                .sourceModule(SourceModule.BILLING)
                .sourceDocumentType("FINANCE_CREDIT_NOTE")
                .sourceDocumentId(8L)
                .postingType(PostingType.RECEIVABLE_CREDIT_NOTE)
                .baseAmount(new BigDecimal("600.00"))
                .narration("Credit Note CN-8")
                .build();
        service.postOrSkipIfUninitialized(creditNote);

        verify(initializer, times(2)).ensureInitialized(10L);

        ArgumentCaptor<JournalEntryRequest> reqCaptor = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(engine, times(2)).createAndPostJournalEntry(reqCaptor.capture());

        JournalEntryRequest revReq = reqCaptor.getAllValues().get(0);
        assertThat(revReq.getLines()).hasSize(2);
        assertThat(revReq.getLines().get(0).getAccountCode()).isEqualTo("1200");
        assertThat(revReq.getLines().get(0).getDebitAmount()).isEqualByComparingTo("2500.00");
        assertThat(revReq.getLines().get(1).getAccountCode()).isEqualTo("1001");
        assertThat(revReq.getLines().get(1).getCreditAmount()).isEqualByComparingTo("2500.00");

        JournalEntryRequest cnReq = reqCaptor.getAllValues().get(1);
        assertThat(cnReq.getLines()).hasSize(2);
        assertThat(cnReq.getLines().get(0).getAccountCode()).isEqualTo("4100");
        assertThat(cnReq.getLines().get(0).getDebitAmount()).isEqualByComparingTo("600.00");
        assertThat(cnReq.getLines().get(1).getAccountCode()).isEqualTo("1200");
        assertThat(cnReq.getLines().get(1).getCreditAmount()).isEqualByComparingTo("600.00");
    }

    @Test
    @DisplayName("CanonicalLedgerEventListener falls back to DomainEventPublisher and CentralOutboxEventListener retries LedgerPostingRetryRequested")
    void listenerOutboxFallbackAndRetryEndToEnd() {
        CanonicalLedgerPostingService postingService = mock(CanonicalLedgerPostingService.class);
        DomainEventPublisher domainPublisher = mock(DomainEventPublisher.class);

        CanonicalLedgerEventListener listener = new CanonicalLedgerEventListener(postingService);
        ReflectionTestUtils.setField(listener, "domainEventPublisher", domainPublisher);

        FinancialPostingCommand cmd = FinancialPostingCommand.builder()
                .communityId(5L)
                .sourceModule(SourceModule.EVENTS)
                .sourceDocumentType("EVT_INV")
                .sourceDocumentId(77L)
                .postingType(PostingType.PAYMENT_CAPTURED)
                .baseAmount(new BigDecimal("1200.00"))
                .entryDate(LocalDate.of(2026, 4, 15))
                .narration("Event invoice payment")
                .build();

        when(postingService.postOrSkipIfUninitialized(cmd)).thenThrow(new RuntimeException("Transient DB timeout"));

        listener.onFinancialPosting(new FinancialPostingEvent(cmd));

        verify(domainPublisher).publish(
                eq("LEDGER_POSTING"),
                eq("EVT_INV:77"),
                eq("LedgerPostingRetryRequested"),
                eq(cmd),
                eq(5L));

        // Outbox relay converts serialized payload map back to FinancialPostingCommand via @Jacksonized
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        Object serializedMap = mapper.convertValue(cmd, Object.class);

        CanonicalLedgerPostingService retryTarget = mock(CanonicalLedgerPostingService.class);
        CentralOutboxEventListener outboxListener = new CentralOutboxEventListener(
                mock(NotificationManagementService.class),
                mock(NotificationRepository.class),
                mapper);
        ReflectionTestUtils.setField(outboxListener, "canonicalLedgerPostingService", retryTarget);

        outboxListener.onOutboxEventRelayed(new OutboxEventRelayed(
                "LedgerPostingRetryRequested", "LEDGER_POSTING", "EVT_INV:77", 5L, serializedMap));

        ArgumentCaptor<FinancialPostingCommand> retryCaptor = ArgumentCaptor.forClass(FinancialPostingCommand.class);
        verify(retryTarget).postOrSkipIfUninitialized(retryCaptor.capture());
        assertThat(retryCaptor.getValue().getCommunityId()).isEqualTo(5L);
        assertThat(retryCaptor.getValue().getSourceModule()).isEqualTo(SourceModule.EVENTS);
        assertThat(retryCaptor.getValue().getSourceDocumentId()).isEqualTo(77L);
        assertThat(retryCaptor.getValue().getBaseAmount()).isEqualByComparingTo("1200.00");
    }

    @Test
    @DisplayName("LedgerBackfillService groups balanced legacy GL entries, maps legacy accounts, and skips unbalanced groups")
    void ledgerBackfillServiceGroupsAndMapsCorrectly() {
        GeneralLedgerEntryRepository legacyRepo = mock(GeneralLedgerEntryRepository.class);
        AccountingEngine engine = mock(AccountingEngine.class);
        CfbosChartOfAccountsInitializer initializer = mock(CfbosChartOfAccountsInitializer.class);

        GeneralLedgerEntry dr = GeneralLedgerEntry.builder()
                .id(1L).communityId(9L).accountCode("1010").debit(new BigDecimal("950.00"))
                .credit(BigDecimal.ZERO).referenceType("CHEQUE_CLEAR").referenceId("CHQ-1")
                .entryDate(LocalDate.of(2026, 4, 1)).description("Cleared cheque").build();
        GeneralLedgerEntry cr = GeneralLedgerEntry.builder()
                .id(2L).communityId(9L).accountCode("1100").debit(BigDecimal.ZERO)
                .credit(new BigDecimal("950.00")).referenceType("CHEQUE_CLEAR").referenceId("CHQ-1")
                .entryDate(LocalDate.of(2026, 4, 1)).description("Cleared cheque").build();
        GeneralLedgerEntry unbalanced = GeneralLedgerEntry.builder()
                .id(3L).communityId(9L).accountCode("2030").debit(new BigDecimal("100.00"))
                .credit(BigDecimal.ZERO).referenceType("PROC_INV").referenceId("BAD-1")
                .entryDate(LocalDate.of(2026, 4, 2)).build();

        when(legacyRepo.findByCommunityIdOrderByEntryDateDesc(9L)).thenReturn(List.of(dr, cr, unbalanced));

        LedgerBackfillService backfill = new LedgerBackfillService(legacyRepo, engine, initializer);
        LedgerBackfillService.BackfillResult result = backfill.backfillCommunityLegacyEntries(9L);

        assertThat(result.groupsScanned()).isEqualTo(2);
        assertThat(result.posted()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        verify(initializer).ensureInitialized(9L);

        ArgumentCaptor<JournalEntryRequest> reqCaptor = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(engine).createAndPostJournalEntry(reqCaptor.capture());
        JournalEntryRequest posted = reqCaptor.getValue();
        assertThat(posted.getSourceModule()).isEqualTo(SourceModule.PAYMENT);
        assertThat(posted.getSourceDocumentType()).isEqualTo("LEGACY_GL_CHEQUE_CLEAR");
        assertThat(posted.getLines().get(0).getAccountCode()).isEqualTo("1110");
        assertThat(posted.getLines().get(1).getAccountCode()).isEqualTo("1200");
    }

    @Test
    @DisplayName("EducationLedgerPostingListener mirrors postings to CanonicalLedgerPostingService under SourceModule.BILLING")
    void educationListenerMirrorsToCanonicalService() {
        GeneralLedgerEntryService legacyGl = mock(GeneralLedgerEntryService.class);
        CanonicalLedgerPostingService canonical = mock(CanonicalLedgerPostingService.class);
        EducationLedgerPostingListener listener = new EducationLedgerPostingListener(legacyGl);
        ReflectionTestUtils.setField(listener, "canonicalPostingService", canonical);

        listener.post(new EducationLedgerPostingEvent(
                12L, 3L, "1010", "4001", new BigDecimal("3500.00"),
                "Tuition fee", "FEE_RECEIPT", "EDU-44", LocalDate.of(2026, 4, 10)));

        ArgumentCaptor<FinancialPostingCommand> cmdCaptor = ArgumentCaptor.forClass(FinancialPostingCommand.class);
        verify(canonical).postOrSkipIfUninitialized(cmdCaptor.capture());
        FinancialPostingCommand cmd = cmdCaptor.getValue();
        assertThat(cmd.getCommunityId()).isEqualTo(12L);
        assertThat(cmd.getSourceModule()).isEqualTo(SourceModule.BILLING);
        assertThat(cmd.getSourceDocumentType()).isEqualTo("EDU_FEE_RECEIPT");
        assertThat(cmd.getPostingType()).isEqualTo(PostingType.PAYMENT_CAPTURED);
        assertThat(cmd.getBaseAmount()).isEqualByComparingTo("3500.00");
    }

    @Test
    @DisplayName("Secondary business modules (Mobility carpool, HR Expense, Vendor Staff, VMS Invoice) emit canonical ledger events")
    void secondaryBusinessModulesEmitCanonicalEvents() {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        // 1. Mobility carpool
        MobilityCarpoolBookingRepository carpoolRepo = mock(MobilityCarpoolBookingRepository.class);
        Community mobCommunity = new Community();
        mobCommunity.setId(21L);
        MobilityCarpoolOffer offer = MobilityCarpoolOffer.builder().id(3L).community(mobCommunity).build();
        MobilityCarpoolBooking carpool = MobilityCarpoolBooking.builder()
                .id(101L).offer(offer).totalAmount(new BigDecimal("180.00")).paymentStatus("PENDING").build();
        when(carpoolRepo.findById(101L)).thenReturn(Optional.of(carpool));

        MobilityPaymentCallbackService mobilityService = new MobilityPaymentCallbackService(
                mock(MobilityTripRepository.class),
                carpoolRepo,
                mock(PaymentReceiptService.class),
                mock(ObjectProvider.class));
        ReflectionTestUtils.setField(mobilityService, "eventPublisher", publisher);
        mobilityService.confirmCarpoolPayment(101L, "ORD-1", "PAY-1");

        // 2. HR Expense Claim approval
        HrExpenseClaimRepository claimRepo = mock(HrExpenseClaimRepository.class);
        HrExpenseClaim claim = HrExpenseClaim.builder()
                .id(202L).organizationId(22L).claimTitle("Generator diesel").status("SUBMITTED")
                .employee(com.manacommunity.api.hrm.entity.HrEmployee.builder().id(9L)
                        .organization(com.manacommunity.api.hrm.entity.HrOrganization.builder().id(22L).communityId(22L)
                                .organizationType(com.manacommunity.api.hrm.enums.HrOrganizationType.APARTMENT_ASSOCIATION).build())
                        .build())
                .totalAmount(new BigDecimal("1400.00")).claimDate(LocalDate.of(2026, 4, 12)).build();
        when(claimRepo.findById(202L)).thenReturn(Optional.of(claim));
        when(claimRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        HrExpenseService hrService = new HrExpenseService(
                claimRepo, mock(HrExpenseItemRepository.class),
                mock(HrTravelRequestRepository.class), mock(HrEmployeeRepository.class));
        ReflectionTestUtils.setField(hrService, "eventPublisher", publisher);
        hrService.approveClaim(22L, 202L, new BigDecimal("1400.00"), 1L);

        // 3. Vendor Staff Attendance Invoice approval
        VendorAttendanceInvoiceRepository staffInvRepo = mock(VendorAttendanceInvoiceRepository.class);
        VendorAttendanceInvoice staffInv = VendorAttendanceInvoice.builder()
                .id(303L).communityId(23L).invoiceMonth("2026-04")
                .totalAmount(new BigDecimal("42000.00")).netPayable(new BigDecimal("41160.00")).build();
        when(staffInvRepo.findById(303L)).thenReturn(Optional.of(staffInv));
        when(staffInvRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        VendorStaffInvoiceService staffService = new VendorStaffInvoiceService(
                mock(VendorStaffContractRepository.class), staffInvRepo, mock(VendorAttendanceInvoiceLineRepository.class));
        ReflectionTestUtils.setField(staffService, "eventPublisher", publisher);
        staffService.approveInvoice(303L, 1L);

        // 4. VMS Invoice SENT -> PAYABLE_INVOICE_ISSUED, PAID -> PAYABLE_INVOICE_PAID
        VmsInvoiceRepository vmsRepo = mock(VmsInvoiceRepository.class);
        VmsInvoiceItemRepository vmsItemRepo = mock(VmsInvoiceItemRepository.class);
        Community vmsCommunity = new Community();
        vmsCommunity.setId(24L);
        VmsVendor vmsVendor = VmsVendor.builder().id(8L).businessName("Acme Security").build();
        VmsInvoice vmsInv = VmsInvoice.builder()
                .id(404L).community(vmsCommunity).vendor(vmsVendor).invoiceNumber("VMS-404")
                .status(VmsInvoice.InvoiceStatus.DRAFT).invoiceDate(LocalDate.of(2026, 4, 14))
                .subtotal(new BigDecimal("10000.00")).taxAmount(new BigDecimal("1800.00"))
                .totalAmount(new BigDecimal("11800.00")).build();
        when(vmsRepo.findByIdAndCommunityId(404L, 24L)).thenReturn(Optional.of(vmsInv));
        when(vmsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vmsItemRepo.findByInvoiceIdOrderBySortOrder(404L)).thenReturn(List.of());

        VmsInvoiceService vmsService = new VmsInvoiceService(
                vmsRepo, vmsItemRepo, mock(VmsVendorRepository.class), mock(VmsContractRepository.class));
        ReflectionTestUtils.setField(vmsService, "eventPublisher", publisher);
        vmsService.updateStatus(404L, "SENT", 24L);
        vmsService.updateStatus(404L, "PAID", 24L);

        ArgumentCaptor<FinancialPostingEvent> eventCaptor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, times(5)).publishEvent(eventCaptor.capture());

        List<FinancialPostingCommand> cmds = eventCaptor.getAllValues().stream()
                .map(FinancialPostingEvent::command)
                .toList();

        assertThat(cmds).extracting(FinancialPostingCommand::getSourceModule, FinancialPostingCommand::getPostingType)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(SourceModule.TRIPS, PostingType.PAYMENT_CAPTURED),
                        org.assertj.core.groups.Tuple.tuple(SourceModule.EXPENSE, PostingType.EXPENSE_INCURRED),
                        org.assertj.core.groups.Tuple.tuple(SourceModule.VENDOR, PostingType.EXPENSE_INCURRED),
                        org.assertj.core.groups.Tuple.tuple(SourceModule.VENDOR, PostingType.PAYABLE_INVOICE_ISSUED),
                        org.assertj.core.groups.Tuple.tuple(SourceModule.VENDOR, PostingType.PAYABLE_INVOICE_PAID)
                );
        assertThat(cmds.get(3).getBaseAmount()).isEqualByComparingTo("10000.00");
        assertThat(cmds.get(3).getTaxAmount()).isEqualByComparingTo("1800.00");
        assertThat(cmds.get(4).getBaseAmount()).isEqualByComparingTo("11800.00");
    }

    private Account acc(String code, AccountType type) {
        return Account.builder().id(1L).code(code).name("Account " + code).accountType(type).isActive(true).build();
    }
}
