package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.dashboard.dto.CommunityFinanceSummaryResponse;
import com.manacommunity.api.cfbos.dashboard.service.CommunityFinanceDashboardService;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.events.dto.EventDonationRequest;
import com.manacommunity.api.events.dto.EventSponsorRequest;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventDonation;
import com.manacommunity.api.events.entity.EventSponsor;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.events.repository.EventDonationRepository;
import com.manacommunity.api.events.repository.EventSponsorRepository;
import com.manacommunity.api.events.service.EventDonationService;
import com.manacommunity.api.events.service.EventSponsorService;
import com.manacommunity.api.finance.central.dto.CentralFinanceSummaryResponse;
import com.manacommunity.api.finance.central.service.CentralFinanceDashboardService;
import com.manacommunity.api.finance.repository.FinanceInvoiceRepository;
import com.manacommunity.api.finance.repository.SocietyExpenseRepository;
import com.manacommunity.api.fresh.dispatch.dto.ProcessSettlementRequest;
import com.manacommunity.api.fresh.dispatch.model.FreshVendorSettlement;
import com.manacommunity.api.fresh.dispatch.model.SettlementStatus;
import com.manacommunity.api.fresh.dispatch.repository.FreshDeliveryBatchRepository;
import com.manacommunity.api.fresh.dispatch.repository.FreshDeliveryItemRepository;
import com.manacommunity.api.fresh.dispatch.repository.FreshPurchaseOrderItemRepository;
import com.manacommunity.api.fresh.dispatch.repository.FreshPurchaseOrderRepository;
import com.manacommunity.api.fresh.dispatch.repository.FreshVendorSettlementRepository;
import com.manacommunity.api.fresh.dispatch.service.FreshDispatchSettlementService;
import com.manacommunity.api.fresh.vendor.repository.FreshCommissionStructureRepository;
import com.manacommunity.api.homeservices.entity.MultiTenderSettlement;
import com.manacommunity.api.homeservices.repository.MultiTenderSettlementRepository;
import com.manacommunity.api.homeservices.repository.SettlementLedgerEntryRepository;
import com.manacommunity.api.homeservices.service.SplitSettlementLedgerService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.controller.SportsTournamentPaymentController;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.model.SportsTournamentPlayerPayment;
import com.manacommunity.api.sports.repository.SportsTournamentPlayerPaymentRepository;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.transactioncore.enums.TransactionDomain;
import com.manacommunity.api.transactioncore.repository.TransactionIntentRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Phase 2-4 Module Ledger & Central Dashboard")
class Phase2To4ModuleLedgerAndDashboardTest {

    @Test
    @DisplayName("FreshDispatchSettlementService posts EXPENSE_INCURRED on approval and EXPENSE_PAID on payout")
    void freshSettlementPostsIncurredAndPaid() {
        FreshVendorSettlementRepository settlementRepo = mock(FreshVendorSettlementRepository.class);
        FreshDispatchSettlementService service = new FreshDispatchSettlementService(
                mock(FreshPurchaseOrderRepository.class),
                mock(FreshPurchaseOrderItemRepository.class),
                mock(FreshDeliveryBatchRepository.class),
                mock(FreshDeliveryItemRepository.class),
                settlementRepo,
                mock(VmsVendorRepository.class),
                mock(VendorProductRepository.class),
                mock(CommunityRepository.class),
                mock(AppUserRepository.class),
                mock(AuditService.class),
                mock(FreshCommissionStructureRepository.class)
        );
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ReflectionTestUtils.setField(service, "eventPublisher", publisher);

        Community community = Community.builder().id(11L).build();
        VmsVendor vendor = VmsVendor.builder().id(2L).businessName("Green Farms").community(community).build();
        FreshVendorSettlement settlement = FreshVendorSettlement.builder()
                .id(44L)
                .settlementReference("SET-44")
                .vendor(vendor)
                .netPayableAmount(new BigDecimal("1850.00"))
                .status(SettlementStatus.PENDING)
                .build();
        when(settlementRepo.findById(44L)).thenReturn(Optional.of(settlement));
        when(settlementRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        service.approveSettlement(44L);
        ArgumentCaptor<FinancialPostingEvent> approveCaptor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher).publishEvent(approveCaptor.capture());
        assertThat(approveCaptor.getValue().command().getSourceModule()).isEqualTo(SourceModule.MANA_FRESH);
        assertThat(approveCaptor.getValue().command().getPostingType()).isEqualTo(PostingType.EXPENSE_INCURRED);
        assertThat(approveCaptor.getValue().command().getBaseAmount()).isEqualByComparingTo("1850.00");

        ProcessSettlementRequest req = ProcessSettlementRequest.builder()
                .payoutUtrReference("UTR9988")
                .build();
        service.processSettlement(44L, req);
        ArgumentCaptor<FinancialPostingEvent> allCaptor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, org.mockito.Mockito.times(2)).publishEvent(allCaptor.capture());
        assertThat(allCaptor.getAllValues().get(1).command().getPostingType()).isEqualTo(PostingType.EXPENSE_PAID);
    }

    @Test
    @DisplayName("SplitSettlementLedgerService publishes HOME_SERVICES capture when job completes")
    void splitSettlementPublishesOnCompletion() {
        MultiTenderSettlementRepository settlementRepo = mock(MultiTenderSettlementRepository.class);
        SplitSettlementLedgerService service = new SplitSettlementLedgerService(
                settlementRepo, mock(SettlementLedgerEntryRepository.class));
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ReflectionTestUtils.setField(service, "eventPublisher", publisher);

        MultiTenderSettlement existing = MultiTenderSettlement.builder()
                .id(21L)
                .orderRef("HS-21")
                .communityId(9L)
                .grossAmount(new BigDecimal("1200.00"))
                .state("FUNDS_RESERVED")
                .build();
        when(settlementRepo.findByOrderRef("HS-21")).thenReturn(Optional.of(existing));
        when(settlementRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        service.markCapturedAndEligibleOnCompletion("HS-21", true);

        ArgumentCaptor<FinancialPostingEvent> captor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher).publishEvent(captor.capture());
        assertThat(captor.getValue().command().getSourceModule()).isEqualTo(SourceModule.HOME_SERVICES);
        assertThat(captor.getValue().command().getPostingType()).isEqualTo(PostingType.PAYMENT_CAPTURED);
        assertThat(captor.getValue().command().getBaseAmount()).isEqualByComparingTo("1200.00");
    }

    @Test
    @DisplayName("EventDonationService and EventSponsorService publish EVENTS inflows")
    void eventsDonationsAndSponsorsPublishLedgerInflows() {
        EventDonationRepository donationRepo = mock(EventDonationRepository.class);
        EventSponsorRepository sponsorRepo = mock(EventSponsorRepository.class);
        EventCommunityRepository eventRepo = mock(EventCommunityRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        Community community = Community.builder().id(5L).build();
        EventCommunity event = EventCommunity.builder().id(10L).title("Gala").community(community).build();
        when(eventRepo.findById(10L)).thenReturn(Optional.of(event));

        EventDonationService donationService = new EventDonationService(
                donationRepo, eventRepo, mock(PlatformTransactionManager.class));
        ReflectionTestUtils.setField(donationService, "eventPublisher", publisher);
        when(donationRepo.save(any(EventDonation.class))).thenAnswer(i -> {
            EventDonation d = i.getArgument(0);
            d.setId(301L);
            return d;
        });

        EventDonationRequest dReq = new EventDonationRequest();
        dReq.setEventId(10L);
        dReq.setDonorName("Asha");
        dReq.setAmount(750.0);
        donationService.create(dReq, new AppUser(), community);

        EventSponsorService sponsorService = new EventSponsorService(sponsorRepo, eventRepo);
        ReflectionTestUtils.setField(sponsorService, "eventPublisher", publisher);
        when(sponsorRepo.save(any(EventSponsor.class))).thenAnswer(i -> {
            EventSponsor s = i.getArgument(0);
            s.setId(401L);
            return s;
        });

        EventSponsorRequest sReq = new EventSponsorRequest();
        sReq.setEventId(10L);
        sReq.setName("Acme Corp");
        sReq.setAmountReceived(5000.0);
        sReq.setStatus("CONFIRMED");
        sponsorService.create(sReq, new AppUser(), community);

        ArgumentCaptor<FinancialPostingEvent> captor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, org.mockito.Mockito.times(2)).publishEvent(captor.capture());
        assertThat(captor.getAllValues().get(0).command().getSourceDocumentType()).isEqualTo("EVENT_DONATION");
        assertThat(captor.getAllValues().get(0).command().getBaseAmount()).isEqualByComparingTo("750.00");
        assertThat(captor.getAllValues().get(1).command().getSourceDocumentType()).isEqualTo("EVENT_SPONSOR_RECEIVED");
        assertThat(captor.getAllValues().get(1).command().getBaseAmount()).isEqualByComparingTo("5000.00");
    }

    @Test
    @DisplayName("SportsTournamentPaymentController markPaid publishes SPORTS payment capture")
    void sportsMarkPaidPublishesSportsCapture() {
        SportsTournamentPlayerPaymentRepository paymentRepo = mock(SportsTournamentPlayerPaymentRepository.class);
        SportsTournamentRepository tournamentRepo = mock(SportsTournamentRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        SportsTournamentPaymentController controller = new SportsTournamentPaymentController(
                paymentRepo, tournamentRepo, mock(AppUserRepository.class),
                mock(FamilyMemberRepository.class), mock(PermissionCheckService.class));
        ReflectionTestUtils.setField(controller, "eventPublisher", publisher);

        Community community = Community.builder().id(12L).build();
        SportsTournament tournament = SportsTournament.builder().id(99L).name("Cricket Cup").community(community).build();
        when(tournamentRepo.findByIdAndCommunityId(99L, 12L)).thenReturn(Optional.of(tournament));
        when(paymentRepo.findByTournamentIdAndPlayerKey(99L, "p1")).thenReturn(Optional.empty());
        when(paymentRepo.save(any(SportsTournamentPlayerPayment.class))).thenAnswer(i -> {
            SportsTournamentPlayerPayment p = i.getArgument(0);
            p.setId(555L);
            return p;
        });

        SportsTournamentPaymentController.SportsTournamentPlayerPaymentRequest req =
                new SportsTournamentPaymentController.SportsTournamentPlayerPaymentRequest();
        req.setPlayerKey("p1");
        req.setPlayerName("Rahul");
        req.setPaymentStatus("PAID");
        req.setPaymentMode("CASH");
        req.setCollectedByName("Admin Coach");
        req.setAmount(new BigDecimal("300.00"));

        UserPrincipal principal = new UserPrincipal(1L, "admin@test.com", "", List.of(), null, 12L);
        controller.markPaid(99L, req, principal);

        ArgumentCaptor<FinancialPostingEvent> captor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher).publishEvent(captor.capture());
        assertThat(captor.getValue().command().getSourceModule()).isEqualTo(SourceModule.SPORTS);
        assertThat(captor.getValue().command().getCommunityId()).isEqualTo(12L);
        assertThat(captor.getValue().command().getBaseAmount()).isEqualByComparingTo("300.00");
    }

    @Test
    @DisplayName("CentralFinanceDashboardService merges canonical ledger, PaymentOrder fallback, and module expenses without double counting")
    void centralFinanceDashboardUnifiesLedgerAndPaymentOrders() {
        CommunityFinanceDashboardService cfbos = mock(CommunityFinanceDashboardService.class);
        TransactionIntentRepository intentRepo = mock(TransactionIntentRepository.class);
        SocietyExpenseRepository societyExpenseRepo = mock(SocietyExpenseRepository.class);
        FinanceInvoiceRepository financeInvoiceRepo = mock(FinanceInvoiceRepository.class);
        JournalEntryRepository journalRepo = mock(JournalEntryRepository.class);
        PaymentOrderRepository paymentOrderRepo = mock(PaymentOrderRepository.class);

        CentralFinanceDashboardService dashboard = new CentralFinanceDashboardService(
                cfbos, intentRepo, societyExpenseRepo, financeInvoiceRepo);
        ReflectionTestUtils.setField(dashboard, "journalEntryRepository", journalRepo);
        ReflectionTestUtils.setField(dashboard, "paymentOrderRepository", paymentOrderRepo);

        when(cfbos.getSummary(7L)).thenReturn(CommunityFinanceSummaryResponse.builder()
                .totalBilled(new BigDecimal("10000.00"))
                .totalCollected(new BigDecimal("8000.00"))
                .totalOutstanding(new BigDecimal("2000.00"))
                .totalOverdue(BigDecimal.ZERO)
                .totalExpenses(new BigDecimal("1500.00"))
                .build());

        // Ledger has EVENTS=2500 and HOME_SERVICES=4000; PaymentOrders also has EVENTS=2000 (should NOT double count)
        // and SPORTS=600 (ledger empty for SPORTS, so PaymentOrder fallback supplies 600).
        when(journalRepo.sumPostedIncomeCreditsByCommunityGroupedByModule(7L)).thenReturn(List.of(
                new Object[]{SourceModule.EVENTS, new BigDecimal("2500.00")},
                new Object[]{SourceModule.HOME_SERVICES, new BigDecimal("4000.00")}
        ));
        when(journalRepo.sumPostedExpenseDebitsByCommunityGroupedByModule(7L)).thenReturn(List.of(
                new Object[]{SourceModule.EVENTS, new BigDecimal("900.00")},
                new Object[]{SourceModule.MANA_FRESH, new BigDecimal("500.00")}
        ));
        when(journalRepo.countByFiscalYearCommunityIdAndStatus(7L, JournalEntryStatus.POSTED)).thenReturn(6L);

        when(paymentOrderRepo.sumSuccessfulAmountByCommunityGroupedByReferenceType(7L)).thenReturn(List.of(
                new Object[]{PaymentReferenceType.EVENT_REGISTRATION, new BigDecimal("2000.00")},
                new Object[]{PaymentReferenceType.SPORTS_REGISTRATION, new BigDecimal("600.00")},
                new Object[]{PaymentReferenceType.FOOD_ORDER, new BigDecimal("1200.00")}
        ));
        when(intentRepo.sumAmountByCommunityIdAndDomainAndStatusIn(any(), any(TransactionDomain.class), any()))
                .thenReturn(BigDecimal.ZERO);

        CentralFinanceSummaryResponse summary = dashboard.getSummary(7L);

        assertThat(summary.getEventsTotalCollected()).isEqualByComparingTo("2500.00");
        assertThat(summary.getSportsTotalCollected()).isEqualByComparingTo("600.00");
        assertThat(summary.getManaFreshTotalCollected()).isEqualByComparingTo("1200.00");
        assertThat(summary.getHomeServicesTotalCollected()).isEqualByComparingTo("4000.00");
        assertThat(summary.getTotalCollected()).isEqualByComparingTo("16300.00"); // 8000 + 2500 + 600 + 1200 + 4000
        assertThat(summary.getModuleLedgerExpenses()).isEqualByComparingTo("1400.00"); // 900 + 500
        assertThat(summary.getTotalExpenses()).isEqualByComparingTo("2900.00"); // 1500 + 1400
        assertThat(summary.getLedgerPostedEntriesCount()).isEqualTo(6L);
    }
}
