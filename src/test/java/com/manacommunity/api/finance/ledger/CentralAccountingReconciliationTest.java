package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.entity.JournalLine;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.accounting.service.CentralAccountingReconciliationService;
import com.manacommunity.api.cfbos.accounting.service.CfbosChartOfAccountsInitializer;
import com.manacommunity.api.cfbos.accounting.service.LedgerBackfillService;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.commerce.core.dto.CommerceSettlementMarkPaidRequest;
import com.manacommunity.api.commerce.core.dto.CommerceSettlementRunRequest;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceSettlement;
import com.manacommunity.api.commerce.core.repository.*;
import com.manacommunity.api.commerce.core.service.*;
import com.manacommunity.api.events.entity.EventInvoice;
import com.manacommunity.api.events.repository.EventExpenseRepository;
import com.manacommunity.api.events.repository.EventInvoiceRepository;
import com.manacommunity.api.finance.dto.PaySocietyVendorBillDto;
import com.manacommunity.api.finance.dto.RecordInvoicePaymentDto;
import com.manacommunity.api.finance.entity.FinanceInvoice;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.entity.SocietyVendorBill;
import com.manacommunity.api.finance.personal.service.PersonalFinanceService;
import com.manacommunity.api.finance.repository.*;
import com.manacommunity.api.finance.service.SocietyFinanceService;
import com.manacommunity.api.fresh.dispatch.model.FreshVendorSettlement;
import com.manacommunity.api.fresh.dispatch.model.SettlementStatus;
import com.manacommunity.api.fresh.dispatch.repository.*;
import com.manacommunity.api.fresh.dispatch.service.FreshDispatchSettlementService;
import com.manacommunity.api.fresh.vendor.repository.FreshCommissionStructureRepository;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.entity.MarketplaceSettlementRecord;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.marketplace.repository.MarketSellerRepository;
import com.manacommunity.api.marketplace.repository.MarketplaceSettlementRepository;
import com.manacommunity.api.marketplace.service.MarketplaceSettlementService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.model.LedgerAccount;
import com.manacommunity.api.model.LedgerEntry;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.repository.LedgerEntryRepository;
import com.manacommunity.api.repository.NotificationRepository;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.socialcircle.dto.KittyPartyLedgerDtos;
import com.manacommunity.api.socialcircle.entity.KittyPartyCircle;
import com.manacommunity.api.socialcircle.entity.KittyPartyContribution;
import com.manacommunity.api.socialcircle.entity.KittyPartyCycle;
import com.manacommunity.api.socialcircle.entity.KittyPartyRotation;
import com.manacommunity.api.socialcircle.repository.*;
import com.manacommunity.api.socialcircle.service.KittyPartyAuthorizationService;
import com.manacommunity.api.socialcircle.service.KittyPartyLedgerService;
import com.manacommunity.api.sports.dto.TrainerSlotBookingRequest;
import com.manacommunity.api.sports.model.SportsTournamentPlayerPayment;
import com.manacommunity.api.sports.model.SportsTrainer;
import com.manacommunity.api.sports.model.TrainerSlot;
import com.manacommunity.api.sports.model.TrainerSlotBooking;
import com.manacommunity.api.sports.repository.SportsTournamentPlayerPaymentRepository;
import com.manacommunity.api.sports.repository.SportsTrainerRepository;
import com.manacommunity.api.sports.repository.TrainerSlotBookingRepository;
import com.manacommunity.api.sports.repository.TrainerSlotRepository;
import com.manacommunity.api.sports.service.impl.SportsTrainerServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("Central Accounting Reconciliation & Legacy Path Unification Tests")
class CentralAccountingReconciliationTest {

    private static Account acc(String code, AccountType type) {
        return Account.builder().id(Long.valueOf(code)).code(code).name("Acct " + code).accountType(type).build();
    }

    private static Community community(Long id) {
        Community c = new Community();
        c.setId(id);
        c.setName("Mana Greens");
        return c;
    }

    @Test
    @DisplayName("CanonicalLedgerPostingService balances VENDOR_SETTLEMENT_ACCRUED and KITTY_CONTRIBUTION/PAYOUT entries")
    void canonicalPostingBalancesVendorSettlementAndKittyEntries() {
        AccountingEngine engine = mock(AccountingEngine.class);
        AccountRepository accounts = mock(AccountRepository.class);
        CfbosChartOfAccountsInitializer init = mock(CfbosChartOfAccountsInitializer.class);

        when(accounts.findByCommunityIdAndCode(eq(7L), any())).thenReturn(Optional.empty());
        for (String code : List.of("5000", "2000", "4002", "2110", "2130", "1220", "2520")) {
            AccountType type = code.startsWith("5") ? AccountType.EXPENSE
                    : code.startsWith("4") ? AccountType.INCOME
                    : code.startsWith("2") ? AccountType.LIABILITY : AccountType.ASSET;
            when(accounts.findByCommunityIdAndCode(7L, code)).thenReturn(Optional.of(acc(code, type)));
        }
        when(engine.createAndPostJournalEntry(any())).thenAnswer(inv -> {
            JournalEntryRequest req = inv.getArgument(0);
            BigDecimal dr = req.getLines().stream().map(JournalEntryRequest.LineRequest::getDebitAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cr = req.getLines().stream().map(JournalEntryRequest.LineRequest::getCreditAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return JournalEntry.builder().id(1L).entryNumber("JE-1").totalDebit(dr).totalCredit(cr).build();
        });

        CanonicalLedgerPostingService svc = new CanonicalLedgerPostingService(engine, accounts);
        ReflectionTestUtils.setField(svc, "chartOfAccountsInitializer", init);

        // 1. Fresh vendor settlement: net 8720 + comm 1000 + gst 180 + tds 100 = gross 10000
        svc.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L)
                .sourceModule(SourceModule.MANA_FRESH)
                .sourceDocumentType("FRESH_VENDOR_SETTLEMENT_FULL")
                .sourceDocumentId(101L)
                .postingType(PostingType.VENDOR_SETTLEMENT_ACCRUED)
                .baseAmount(new BigDecimal("8720.00"))
                .feeAmount(new BigDecimal("1000.00"))
                .taxAmount(new BigDecimal("180.00"))
                .withholdingTaxAmount(new BigDecimal("100.00"))
                .build());

        // 2. Kitty contribution (DR 1220 / CR 2520) and payout (DR 2520 / CR 1220)
        svc.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L).sourceModule(SourceModule.SOCIAL_CIRCLES)
                .sourceDocumentType("KITTY_CONTRIBUTION").sourceDocumentId(201L)
                .postingType(PostingType.KITTY_CONTRIBUTION_RECORDED)
                .baseAmount(new BigDecimal("5000.00")).build());
        svc.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L).sourceModule(SourceModule.SOCIAL_CIRCLES)
                .sourceDocumentType("KITTY_PAYOUT").sourceDocumentId(301L)
                .postingType(PostingType.KITTY_PAYOUT_RECORDED)
                .baseAmount(new BigDecimal("25000.00")).build());

        ArgumentCaptor<JournalEntryRequest> cap = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(engine, times(3)).createAndPostJournalEntry(cap.capture());

        JournalEntryRequest freshReq = cap.getAllValues().get(0);
        assertThat(freshReq.getLines()).hasSize(5);
        assertThat(freshReq.getLines().get(0).getAccountCode()).isEqualTo("5000");
        assertThat(freshReq.getLines().get(0).getDebitAmount()).isEqualByComparingTo("10000.00");
        assertThat(freshReq.getLines().get(1).getCreditAmount()).isEqualByComparingTo("8720.00");
        assertThat(freshReq.getLines().get(2).getAccountCode()).isEqualTo("4002");
        assertThat(freshReq.getLines().get(2).getCreditAmount()).isEqualByComparingTo("1000.00");
        assertThat(freshReq.getLines().get(3).getAccountCode()).isEqualTo("2110");
        assertThat(freshReq.getLines().get(3).getCreditAmount()).isEqualByComparingTo("180.00");
        assertThat(freshReq.getLines().get(4).getAccountCode()).isEqualTo("2130");
        assertThat(freshReq.getLines().get(4).getCreditAmount()).isEqualByComparingTo("100.00");

        JournalEntryRequest kittyContrib = cap.getAllValues().get(1);
        assertThat(kittyContrib.getLines().get(0).getAccountCode()).isEqualTo("1220");
        assertThat(kittyContrib.getLines().get(0).getDebitAmount()).isEqualByComparingTo("5000.00");
        assertThat(kittyContrib.getLines().get(1).getAccountCode()).isEqualTo("2520");
        assertThat(kittyContrib.getLines().get(1).getCreditAmount()).isEqualByComparingTo("5000.00");

        JournalEntryRequest kittyPayout = cap.getAllValues().get(2);
        assertThat(kittyPayout.getLines().get(0).getAccountCode()).isEqualTo("2520");
        assertThat(kittyPayout.getLines().get(0).getDebitAmount()).isEqualByComparingTo("25000.00");
        assertThat(kittyPayout.getLines().get(1).getAccountCode()).isEqualTo("1220");
        assertThat(kittyPayout.getLines().get(1).getCreditAmount()).isEqualByComparingTo("25000.00");
    }

    @Test
    @DisplayName("LedgerBackfillService deduplicates legacy GL groups already represented in CFBOS")
    void backfillSkipsGroupsAlreadyPostedCanonically() {
        GeneralLedgerEntryRepository legacyRepo = mock(GeneralLedgerEntryRepository.class);
        AccountingEngine engine = mock(AccountingEngine.class);
        CfbosChartOfAccountsInitializer init = mock(CfbosChartOfAccountsInitializer.class);
        JournalEntryRepository jeRepo = mock(JournalEntryRepository.class);

        GeneralLedgerEntry chqDr = GeneralLedgerEntry.builder()
                .id(1L).communityId(9L).accountCode("1010").debit(new BigDecimal("1200.00"))
                .credit(BigDecimal.ZERO).referenceType("CHEQUE_CLEAR").referenceId("CHQ-55").build();
        GeneralLedgerEntry chqCr = GeneralLedgerEntry.builder()
                .id(2L).communityId(9L).accountCode("1100").debit(BigDecimal.ZERO)
                .credit(new BigDecimal("1200.00")).referenceType("CHEQUE_CLEAR").referenceId("CHQ-55").build();

        GeneralLedgerEntry unpostedDr = GeneralLedgerEntry.builder()
                .id(3L).communityId(9L).accountCode("1010").debit(new BigDecimal("400.00"))
                .credit(BigDecimal.ZERO).referenceType("MISC_LEGACY").referenceId("L-9").build();
        GeneralLedgerEntry unpostedCr = GeneralLedgerEntry.builder()
                .id(4L).communityId(9L).accountCode("3010").debit(BigDecimal.ZERO)
                .credit(new BigDecimal("400.00")).referenceType("MISC_LEGACY").referenceId("L-9").build();

        when(legacyRepo.findByCommunityIdOrderByEntryDateDesc(9L)).thenReturn(List.of(chqDr, chqCr, unpostedDr, unpostedCr));
        when(jeRepo.findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(
                SourceModule.MAINTENANCE, "CHEQUE_CLEAR", 55L))
                .thenReturn(Optional.of(JournalEntry.builder().id(99L).build()));

        LedgerBackfillService backfill = new LedgerBackfillService(legacyRepo, engine, init);
        ReflectionTestUtils.setField(backfill, "journalEntryRepository", jeRepo);

        LedgerBackfillService.BackfillResult res = backfill.backfillCommunityLegacyEntries(9L);
        assertThat(res.groupsScanned()).isEqualTo(2);
        assertThat(res.posted()).isEqualTo(1);
        assertThat(res.skipped()).isEqualTo(1);

        ArgumentCaptor<JournalEntryRequest> cap = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(engine, times(1)).createAndPostJournalEntry(cap.capture());
        assertThat(cap.getValue().getSourceDocumentType()).isEqualTo("LEGACY_GL_MISC_LEGACY");
        assertThat(cap.getValue().getLines().get(1).getAccountCode()).isEqualTo("4100");
    }

    @Test
    @DisplayName("Fresh, Marketplace, Commerce, Sports, SocietyFinance, and Kitty Party emit canonical ledger postings")
    void allModulePathsEmitCanonicalPostingEvents() {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        Community comm = community(5L);

        // 1. Fresh commission + tax posting alongside net payable
        FreshVendorSettlementRepository freshRepo = mock(FreshVendorSettlementRepository.class);
        FreshDispatchSettlementService freshSvc = new FreshDispatchSettlementService(
                mock(FreshPurchaseOrderRepository.class), mock(FreshPurchaseOrderItemRepository.class),
                mock(FreshDeliveryBatchRepository.class), mock(FreshDeliveryItemRepository.class),
                freshRepo, mock(VmsVendorRepository.class), mock(VendorProductRepository.class),
                mock(CommunityRepository.class), mock(AppUserRepository.class),
                mock(AuditService.class), mock(FreshCommissionStructureRepository.class));
        ReflectionTestUtils.setField(freshSvc, "eventPublisher", publisher);
        VmsVendor vendor = VmsVendor.builder().id(1L).businessName("Fresh Co").community(comm).build();
        FreshVendorSettlement freshSettlement = FreshVendorSettlement.builder()
                .id(12L).settlementReference("SET-12").vendor(vendor)
                .netPayableAmount(new BigDecimal("8720.00"))
                .manaCommissionAmount(new BigDecimal("1000.00"))
                .gstOnCommissionAmount(new BigDecimal("180.00"))
                .tdsDeductedAmount(new BigDecimal("100.00"))
                .status(SettlementStatus.PENDING).build();
        when(freshRepo.findById(12L)).thenReturn(Optional.of(freshSettlement));
        when(freshRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        freshSvc.approveSettlement(12L);

        // 2. Marketplace settlement + commission
        MarketplaceSettlementRepository mktRepo = mock(MarketplaceSettlementRepository.class);
        MarketOrderRepository mktOrderRepo = mock(MarketOrderRepository.class);
        MarketplaceSettlementService mktSvc = new MarketplaceSettlementService(
                mktRepo, mock(MarketSellerRepository.class), mock(WalletEngine.class));
        ReflectionTestUtils.setField(mktSvc, "eventPublisher", publisher);
        ReflectionTestUtils.setField(mktSvc, "marketOrderRepository", mktOrderRepo);
        MarketplaceSettlementRecord mktRec = MarketplaceSettlementRecord.builder()
                .id(22L).settlementReference("STL-22").orderId(300L).orderNumber("ORD-300")
                .sellerId(8L).grossAmount(new BigDecimal("1000.00"))
                .platformFee(new BigDecimal("20.00")).taxDeduction(BigDecimal.ZERO)
                .netPayoutAmount(new BigDecimal("980.00"))
                .status(MarketplaceSettlementRecord.SettlementStatus.PENDING_CLEARANCE).build();
        when(mktRepo.findByOrderNumber("ORD-300")).thenReturn(Optional.of(mktRec));
        when(mktRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(mktOrderRepo.findById(300L)).thenReturn(Optional.of(MarketOrder.builder().id(300L).community(comm).build()));
        mktSvc.releaseSettlementToSeller("ORD-300");

        // 3. Sports trainer slot booking + cancel
        TrainerSlotRepository slotRepo = mock(TrainerSlotRepository.class);
        TrainerSlotBookingRepository bookingRepo = mock(TrainerSlotBookingRepository.class);
        SportsTrainerServiceImpl trainerSvc = new SportsTrainerServiceImpl(
                mock(SportsTrainerRepository.class), slotRepo, bookingRepo, mock(CommunityRepository.class));
        ReflectionTestUtils.setField(trainerSvc, "eventPublisher", publisher);
        TrainerSlot slot = TrainerSlot.builder().id(50L).communityId(5L).sport("TENNIS")
                .trainer(SportsTrainer.builder().id(4L).fullName("Coach").build())
                .status("OPEN").bookedCount(0).maxCapacity(2).price(new BigDecimal("600.00")).build();
        when(slotRepo.findById(50L)).thenReturn(Optional.of(slot));
        when(bookingRepo.save(any())).thenAnswer(inv -> {
            TrainerSlotBooking b = inv.getArgument(0);
            b.setId(501L);
            return b;
        });
        when(bookingRepo.findById(501L)).thenReturn(Optional.of(TrainerSlotBooking.builder()
                .id(501L).slot(slot).userId(19L).communityId(5L)
                .amountPaid(new BigDecimal("600.00")).status("CONFIRMED").build()));
        TrainerSlotBookingRequest bookingReq = new TrainerSlotBookingRequest();
        bookingReq.setUserName("Player");
        trainerSvc.bookSlot(50L, 19L, bookingReq);
        trainerSvc.cancelBooking(501L, 19L);

        // 4. SocietyFinanceService vendor bill payment & invoice payment
        SocietyVendorBillRepository billRepo = mock(SocietyVendorBillRepository.class);
        FinanceInvoiceRepository fiRepo = mock(FinanceInvoiceRepository.class);
        GeneralLedgerEntryRepository glRepo = mock(GeneralLedgerEntryRepository.class);
        SocietyFinanceService socSvc = new SocietyFinanceService(
                mock(SocietyExpenseRepository.class), billRepo, fiRepo,
                mock(ChartOfAccountRepository.class), glRepo);
        ReflectionTestUtils.setField(socSvc, "eventPublisher", publisher);
        when(billRepo.findById(71L)).thenReturn(Optional.of(SocietyVendorBill.builder()
                .id(71L).communityId(5L).billNumber("VB-71").netPayable(new BigDecimal("2500.00"))
                .paidAmount(BigDecimal.ZERO).balanceDue(new BigDecimal("2500.00"))
                .status(SocietyVendorBill.BillStatus.APPROVED).build()));
        when(billRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        PaySocietyVendorBillDto payBillDto = new PaySocietyVendorBillDto();
        payBillDto.setAmount(new BigDecimal("2500.00"));
        payBillDto.setPaymentMethod("NEFT");
        socSvc.payVendorBill(71L, payBillDto, 5L);

        when(fiRepo.findByIdAndCommunityId(81L, 5L)).thenReturn(Optional.of(FinanceInvoice.builder()
                .id(81L).communityId(5L).code("INV/081").grandTotal(new BigDecimal("1500.00")).status("Sent").build()));
        when(fiRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        RecordInvoicePaymentDto invPayDto = new RecordInvoicePaymentDto();
        invPayDto.setInvoiceId(81L);
        invPayDto.setAmount(new BigDecimal("1500.00"));
        socSvc.recordInvoicePayment(5L, invPayDto);

        // 5. Kitty Party contribution + payout
        KittyPartyCycleRepository cycleRepo = mock(KittyPartyCycleRepository.class);
        KittyPartyContributionRepository contribRepo = mock(KittyPartyContributionRepository.class);
        KittyPartyRotationRepository rotRepo = mock(KittyPartyRotationRepository.class);
        KittyPartyLedgerService kittySvc = new KittyPartyLedgerService(
                cycleRepo, contribRepo, rotRepo, mock(KittyPartyCircleRepository.class),
                mock(KittyPartyMemberRepository.class), mock(KittyPartyAuditLogRepository.class),
                mock(KittyPartyDisputeRepository.class), mock(AppUserRepository.class),
                mock(NotificationRepository.class), mock(KittyPartyAuthorizationService.class));
        ReflectionTestUtils.setField(kittySvc, "eventPublisher", publisher);
        AppUser member = new AppUser();
        member.setId(9L);
        member.setFullName("Member");
        KittyPartyCircle circle = KittyPartyCircle.builder().id(3L).community(comm).circleName("Ladies Club").build();
        KittyPartyCycle cycle = KittyPartyCycle.builder().id(33L).circle(circle).cycleName("Q2")
                .contributionAmount(new BigDecimal("2000.00")).memberCount(4)
                .startDate(LocalDate.now()).endDate(LocalDate.now().plusMonths(4)).build();
        KittyPartyContribution contrib = KittyPartyContribution.builder()
                .id(301L).cycle(cycle).memberUser(member).periodNumber(1)
                .expectedAmount(new BigDecimal("2000.00")).recordedAmount(new BigDecimal("2000.00"))
                .paymentStatus("PAID").build();
        KittyPartyRotation rot = KittyPartyRotation.builder()
                .id(401L).cycle(cycle).beneficiaryUser(member).periodNumber(1).rotationStatus("PLANNED").build();
        when(contribRepo.findById(301L)).thenReturn(Optional.of(contrib));
        when(contribRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(cycleRepo.findById(33L)).thenReturn(Optional.of(cycle));
        when(rotRepo.findByCycleIdAndPeriodNumber(33L, 1)).thenReturn(Optional.of(rot));
        when(rotRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(contribRepo.findByCycleIdAndPeriodNumber(33L, 1)).thenReturn(List.of(contrib));
        kittySvc.verifyContribution(301L, member, new KittyPartyLedgerDtos.VerifyContributionRequest(), null);
        kittySvc.recordPayoutDisbursement(33L, member, KittyPartyLedgerDtos.DisbursePayoutRequest.builder().periodNumber(1).build(), null);

        ArgumentCaptor<FinancialPostingEvent> cap = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, times(10)).publishEvent(cap.capture());
        List<String> docTypes = cap.getAllValues().stream().map(e -> e.command().getSourceDocumentType()).toList();
        assertThat(docTypes).containsExactlyInAnyOrder(
                "FRESH_VENDOR_SETTLEMENT_APPROVED",
                "FRESH_VENDOR_SETTLEMENT_COMMISSION",
                "MARKET_SETTLEMENT_ACCRUED",
                "MARKET_SETTLEMENT_PAID",
                "TRAINER_SLOT_BOOKING",
                "TRAINER_SLOT_BOOKING_CANCELLED",
                "SOCIETY_VENDOR_BILL_PAID",
                "FINANCE_INVOICE_PAID",
                "KITTY_CONTRIBUTION",
                "KITTY_PAYOUT"
        );
    }

    @Test
    @DisplayName("CentralAccountingReconciliationService detects unposted items/discrepancies and reconciles idempotently into CFBOS")
    void centralReconciliationDetectsAndBackfillsAllSourcesIdempotently() {
        Long communityId = 15L;
        Community comm = community(communityId);

        List<JournalEntry> storedEntries = new ArrayList<>();
        AtomicLong jeSeq = new AtomicLong(1);
        JournalEntryRepository jeRepo = mock(JournalEntryRepository.class);
        when(jeRepo.findByFiscalYearCommunityIdOrderByEntryDateDesc(communityId)).thenAnswer(inv -> new ArrayList<>(storedEntries));
        when(jeRepo.findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(any(), any(), any()))
                .thenAnswer(inv -> {
                    SourceModule m = inv.getArgument(0);
                    String t = inv.getArgument(1);
                    Long id = inv.getArgument(2);
                    return storedEntries.stream()
                            .filter(j -> j.getSourceModule() == m && Objects.equals(t, j.getSourceDocumentType())
                                    && Objects.equals(id, j.getSourceDocumentId()))
                            .findFirst();
                });

        AccountingEngine engine = mock(AccountingEngine.class);
        when(engine.createAndPostJournalEntry(any())).thenAnswer(inv -> {
            JournalEntryRequest req = inv.getArgument(0);
            Optional<JournalEntry> existing = storedEntries.stream()
                    .filter(j -> j.getSourceModule() == req.getSourceModule()
                            && Objects.equals(req.getSourceDocumentType(), j.getSourceDocumentType())
                            && Objects.equals(req.getSourceDocumentId(), j.getSourceDocumentId()))
                    .findFirst();
            if (existing.isPresent()) return existing.get();
            BigDecimal dr = req.getLines().stream().map(JournalEntryRequest.LineRequest::getDebitAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cr = req.getLines().stream().map(JournalEntryRequest.LineRequest::getCreditAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            JournalEntry created = JournalEntry.builder()
                    .id(jeSeq.getAndIncrement())
                    .entryNumber("JE-" + jeSeq.get())
                    .entryDate(req.getEntryDate())
                    .sourceModule(req.getSourceModule())
                    .sourceDocumentType(req.getSourceDocumentType())
                    .sourceDocumentId(req.getSourceDocumentId())
                    .totalDebit(dr)
                    .totalCredit(cr)
                    .status(JournalEntryStatus.POSTED)
                    .lines(req.getLines().stream().map(l -> JournalLine.builder()
                            .debitAmount(l.getDebitAmount()).creditAmount(l.getCreditAmount()).build()).toList())
                    .build();
            storedEntries.add(created);
            return created;
        });

        AccountRepository accRepo = mock(AccountRepository.class);
        when(accRepo.findByCommunityIdAndCode(eq(communityId), any())).thenAnswer(inv -> {
            String c = inv.getArgument(1);
            AccountType t = c.startsWith("5") ? AccountType.EXPENSE
                    : c.startsWith("4") ? AccountType.INCOME
                    : c.startsWith("2") ? AccountType.LIABILITY : AccountType.ASSET;
            return Optional.of(acc(c, t));
        });
        CfbosChartOfAccountsInitializer init = mock(CfbosChartOfAccountsInitializer.class);
        CanonicalLedgerPostingService canonical = new CanonicalLedgerPostingService(engine, accRepo);
        ReflectionTestUtils.setField(canonical, "chartOfAccountsInitializer", init);

        GeneralLedgerEntryRepository glRepo = mock(GeneralLedgerEntryRepository.class);
        when(glRepo.findByCommunityIdOrderByEntryDateDesc(communityId)).thenReturn(List.of(
                GeneralLedgerEntry.builder().id(1L).communityId(communityId).accountCode("1010")
                        .debit(new BigDecimal("500.00")).credit(BigDecimal.ZERO)
                        .referenceType("LEGACY_CASH").referenceId("C1").entryDate(LocalDate.now()).build(),
                GeneralLedgerEntry.builder().id(2L).communityId(communityId).accountCode("3010")
                        .debit(BigDecimal.ZERO).credit(new BigDecimal("500.00"))
                        .referenceType("LEGACY_CASH").referenceId("C1").entryDate(LocalDate.now()).build()
        ));

        LedgerBackfillService backfill = new LedgerBackfillService(glRepo, engine, init);
        ReflectionTestUtils.setField(backfill, "journalEntryRepository", jeRepo);

        CentralAccountingReconciliationService service = new CentralAccountingReconciliationService(
                jeRepo, glRepo, canonical, backfill, engine, init);

        // Mock legacy & module repositories with unposted entries across all 5 categories
        LedgerEntryRepository erpRepo = mock(LedgerEntryRepository.class);
        when(erpRepo.findByCommunityIdOrderByPostedAtDesc(communityId, Pageable.unpaged())).thenReturn(new PageImpl<>(List.of(
                LedgerEntry.builder().id(10L).journalId("J-10").entryType("DEBIT").amount(new BigDecimal("300.00"))
                        .account(LedgerAccount.builder().accountCode("1000").build()).isReversed(false).postedAt(LocalDateTime.now()).build(),
                LedgerEntry.builder().id(11L).journalId("J-10").entryType("CREDIT").amount(new BigDecimal("300.00"))
                        .account(LedgerAccount.builder().accountCode("4000").build()).isReversed(false).postedAt(LocalDateTime.now()).build()
        )));
        ReflectionTestUtils.setField(service, "legacyErpLedgerRepo", erpRepo);

        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        when(invRepo.findByCommunityId(communityId)).thenReturn(List.of(
                Invoice.builder().id(21L).invoiceNumber("INV-21").community(comm)
                        .taxableAmount(new BigDecimal("1000.00")).cgst(BigDecimal.ZERO).sgst(BigDecimal.ZERO)
                        .totalAmount(new BigDecimal("1000.00")).status("UNPAID").dueDate(LocalDate.now()).build()
        ));
        ReflectionTestUtils.setField(service, "invoiceRepository", invRepo);

        FinanceInvoiceRepository fiRepo = mock(FinanceInvoiceRepository.class);
        when(fiRepo.findByCommunityIdOrderByDocDateDesc(communityId)).thenReturn(List.of(
                FinanceInvoice.builder().id(31L).communityId(communityId).code("FIN/031")
                        .grandTotal(new BigDecimal("750.00")).status("Paid").build()
        ));
        ReflectionTestUtils.setField(service, "financeInvoiceRepository", fiRepo);

        PaymentOrderRepository poRepo = mock(PaymentOrderRepository.class);
        when(poRepo.findByCommunityId(communityId, Pageable.unpaged())).thenReturn(new PageImpl<>(List.of(
                PaymentOrder.builder().id(41L).communityId(communityId).gateway(PaymentGateway.CASHFREE)
                        .referenceType(PaymentReferenceType.AMENITY_BOOKING).referenceId(9L)
                        .amount(new BigDecimal("400.00")).refundedAmount(BigDecimal.ZERO)
                        .status(PaymentOrderStatus.SUCCESS).build()
        )));
        ReflectionTestUtils.setField(service, "paymentOrderRepository", poRepo);

        EventInvoiceRepository evInvRepo = mock(EventInvoiceRepository.class);
        when(evInvRepo.findByCommunityIdOrderByCreatedAtDesc(communityId)).thenReturn(List.of(
                EventInvoice.builder().id(51L).community(comm).invoiceNumber("EV-51")
                        .amount(new BigDecimal("900.00")).taxAmount(BigDecimal.ZERO)
                        .totalAmount(new BigDecimal("900.00")).status("PAID").build()
        ));
        ReflectionTestUtils.setField(service, "eventInvoiceRepository", evInvRepo);
        EventExpenseRepository evExpRepo = mock(EventExpenseRepository.class);
        when(evExpRepo.findByCommunityIdOrderByCreatedAtDesc(communityId)).thenReturn(List.of());
        ReflectionTestUtils.setField(service, "eventExpenseRepository", evExpRepo);

        SportsTournamentPlayerPaymentRepository spRepo = mock(SportsTournamentPlayerPaymentRepository.class);
        when(spRepo.findByCommunityId(communityId)).thenReturn(List.of(
                SportsTournamentPlayerPayment.builder().id(61L).playerName("Virat")
                        .amount(new BigDecimal("500.00"))
                        .paymentStatus(SportsTournamentPlayerPayment.PaymentStatus.PAID)
                        .paymentMode(SportsTournamentPlayerPayment.PaymentMode.CASH).build()
        ));
        ReflectionTestUtils.setField(service, "sportsPaymentRepository", spRepo);

        FreshVendorSettlementRepository freshRepo = mock(FreshVendorSettlementRepository.class);
        when(freshRepo.findByCommunityId(communityId)).thenReturn(List.of(
                FreshVendorSettlement.builder().id(71L).settlementReference("FS-71")
                        .netPayableAmount(new BigDecimal("2000.00"))
                        .manaCommissionAmount(new BigDecimal("200.00"))
                        .gstOnCommissionAmount(new BigDecimal("36.00"))
                        .tdsDeductedAmount(new BigDecimal("20.00"))
                        .status(SettlementStatus.PROCESSED).build()
        ));
        ReflectionTestUtils.setField(service, "freshSettlementRepository", freshRepo);

        CommerceSettlementRepository csRepo = mock(CommerceSettlementRepository.class);
        when(csRepo.findByCommunityIdOrderByCycleEndDateDesc(communityId)).thenReturn(List.of(
                CommerceSettlement.builder().id(81L).settlementNumber("CS-81").community(comm)
                        .platformFee(new BigDecimal("50.00")).netPayout(new BigDecimal("950.00"))
                        .status("PAID").build()
        ));
        ReflectionTestUtils.setField(service, "commerceSettlementRepository", csRepo);

        AppUser kittyUser = new AppUser();
        kittyUser.setId(9L);
        KittyPartyCycle cycle = KittyPartyCycle.builder().id(91L)
                .contributionAmount(new BigDecimal("1000.00")).memberCount(1).build();
        KittyPartyContributionRepository kcRepo = mock(KittyPartyContributionRepository.class);
        when(kcRepo.findByCommunityId(communityId)).thenReturn(List.of(
                KittyPartyContribution.builder().id(91L).cycle(cycle).periodNumber(1).memberUser(kittyUser)
                        .recordedAmount(new BigDecimal("1000.00")).paymentStatus("VERIFIED").build()
        ));
        KittyPartyRotationRepository krRepo = mock(KittyPartyRotationRepository.class);
        when(krRepo.findByCommunityId(communityId)).thenReturn(List.of(
                KittyPartyRotation.builder().id(92L).cycle(cycle).periodNumber(1).beneficiaryUser(kittyUser)
                        .rotationStatus("DISBURSED").externalPayoutRef("UPI-92").build()
        ));
        when(kcRepo.findByCycleIdAndPeriodNumber(91L, 1)).thenReturn(List.of(
                KittyPartyContribution.builder().id(91L).cycle(cycle).periodNumber(1).memberUser(kittyUser)
                        .recordedAmount(new BigDecimal("1000.00")).paymentStatus("VERIFIED").build()
        ));
        ReflectionTestUtils.setField(service, "kittyContributionRepository", kcRepo);
        ReflectionTestUtils.setField(service, "kittyRotationRepository", krRepo);

        // Before reconcile: report detects UNPOSTED_PENDING across modules
        CentralAccountingReconciliationService.ReconciliationReport before = service.generateReconciliationReport(communityId);
        assertThat(before.overallStatus()).isEqualTo("UNPOSTED_PENDING");
        assertThat(before.totalUnpostedRecords()).isEqualTo(16);

        // Reconcile posts every unposted item into CFBOS
        CentralAccountingReconciliationService.ReconcileActionResult firstRun = service.reconcileCommunity(communityId);
        assertThat(firstRun.entriesPosted()).isEqualTo(16);
        assertThat(firstRun.skippedOrFailed()).isZero();
        assertThat(firstRun.reportAfter().overallStatus()).isEqualTo("RECONCILED");
        assertThat(firstRun.reportAfter().totalUnpostedRecords()).isZero();
        assertThat(firstRun.reportAfter().ledgerIntegrity().balanced()).isTrue();
        assertThat(firstRun.reportAfter().ledgerIntegrity().totalPostedEntries()).isEqualTo(16);

        // Re-running reconcile is strictly idempotent (0 new postings)
        CentralAccountingReconciliationService.ReconcileActionResult secondRun = service.reconcileCommunity(communityId);
        assertThat(secondRun.entriesPosted()).isZero();
        assertThat(secondRun.reportAfter().ledgerIntegrity().totalPostedEntries()).isEqualTo(16);
    }
}
