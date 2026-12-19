package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PaymentChannel;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.commerce.core.dto.CommerceOrderDto;
import com.manacommunity.api.commerce.core.model.CommerceChannel;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.*;
import com.manacommunity.api.commerce.core.service.*;
import com.manacommunity.api.events.controller.EventRegistrationPaymentController;
import com.manacommunity.api.events.entity.EventBookingRegistration;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.cod.CodCollectionRecord;
import com.manacommunity.api.finance.cod.CodCollectionRepository;
import com.manacommunity.api.finance.cod.CodCollectionService;
import com.manacommunity.api.finance.office.OfflinePaymentClaim;
import com.manacommunity.api.finance.office.OfflinePaymentClaimRepository;
import com.manacommunity.api.finance.office.OfflinePaymentService;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.food.entity.FoodGroceryOrder;
import com.manacommunity.api.food.entity.FoodOrder;
import com.manacommunity.api.food.repository.*;
import com.manacommunity.api.food.service.FoodGroceryService;
import com.manacommunity.api.food.service.FoodOrderPricing;
import com.manacommunity.api.food.service.FoodOrderService;
import com.manacommunity.api.fresh.dispatch.dto.UpdateHandoverRequest;
import com.manacommunity.api.fresh.dispatch.model.FreshDeliveryBatch;
import com.manacommunity.api.fresh.dispatch.model.FreshDeliveryItem;
import com.manacommunity.api.fresh.dispatch.model.HandoverStatus;
import com.manacommunity.api.fresh.dispatch.repository.*;
import com.manacommunity.api.fresh.dispatch.service.FreshDispatchSettlementService;
import com.manacommunity.api.fresh.vendor.repository.FreshCommissionStructureRepository;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.repository.MarketListingRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderItemRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.marketplace.service.MarketHandoverSecurityService;
import com.manacommunity.api.marketplace.service.MarketInventoryEngine;
import com.manacommunity.api.marketplace.service.MarketOrderService;
import com.manacommunity.api.marketplace.service.MarketplaceSettlementService;
import com.manacommunity.api.mobility.model.MobilityDriver;
import com.manacommunity.api.mobility.model.MobilityServiceType;
import com.manacommunity.api.mobility.model.MobilityTrip;
import com.manacommunity.api.mobility.model.MobilityTripStatus;
import com.manacommunity.api.mobility.repository.*;
import com.manacommunity.api.mobility.service.impl.MobilityServiceImpl;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.storage.FileStorageService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("COD Delivery, Cash-vs-Bank Separation & Non-Custodial Cash Commission Tests")
class CodAndCashLedgerTest {

    @Test
    @DisplayName("CanonicalLedgerPostingService separates Bank (1110), Cash in Hand (1001), COD Riders (1020), and Partner Receivable (1210)")
    void separatesCashBankCodAndPartnerReceivable() {
        AccountingEngine engine = mock(AccountingEngine.class);
        AccountRepository accounts = mock(AccountRepository.class);
        for (String code : List.of("1001", "1020", "1110", "1210", "4001", "4002", "4400")) {
            when(accounts.findByCommunityIdAndCode(7L, code))
                    .thenReturn(Optional.of(Account.builder().id(1L).code(code).name("A-" + code)
                            .accountType(code.startsWith("4") ? AccountType.INCOME : AccountType.ASSET).build()));
        }
        when(engine.createAndPostJournalEntry(any())).thenReturn(JournalEntry.builder().id(1L).entryNumber("JE-1").build());

        CanonicalLedgerPostingService service = new CanonicalLedgerPostingService(engine, accounts);
        ReflectionTestUtils.setField(service, "configuredBankAccountCode", "1110");
        ReflectionTestUtils.setField(service, "configuredFeeIncomeAccountCode", "4002");

        // 1. Default BANK payment -> DR 1110
        service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L).sourceModule(SourceModule.MARKETPLACE).sourceDocumentType("ONLINE_ORD").sourceDocumentId(1L)
                .postingType(PostingType.PAYMENT_CAPTURED).baseAmount(new BigDecimal("500.00")).build());
        // 2. Office CASH payment -> DR 1001
        service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L).sourceModule(SourceModule.MARKETPLACE).sourceDocumentType("CASH_ORD").sourceDocumentId(2L)
                .postingType(PostingType.PAYMENT_CAPTURED).paymentChannel(PaymentChannel.CASH)
                .baseAmount(new BigDecimal("250.00")).build());
        // 3. COD collected by rider -> DR 1020 / CR 4400
        service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L).sourceModule(SourceModule.MARKETPLACE).sourceDocumentType("COD_DELIVERY").sourceDocumentId(3L)
                .postingType(PostingType.PAYMENT_CAPTURED).paymentChannel(PaymentChannel.COD_RIDER)
                .baseAmount(new BigDecimal("400.00")).build());
        // 4. Rider cash hand-in -> DR 1001 / CR 1020
        service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L).sourceModule(SourceModule.TREASURY).sourceDocumentType("COD_HANDIN").sourceDocumentId(4L)
                .postingType(PostingType.COD_REMITTED_TO_OFFICE).paymentChannel(PaymentChannel.CASH)
                .baseAmount(new BigDecimal("400.00")).build());
        // 5. Cash deposited to bank -> DR 1110 / CR 1001
        service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L).sourceModule(SourceModule.TREASURY).sourceDocumentType("COD_DEP").sourceDocumentId(5L)
                .postingType(PostingType.CASH_DEPOSITED_TO_BANK).paymentChannel(PaymentChannel.BANK)
                .baseAmount(new BigDecimal("400.00")).build());
        // 6. Cash cab/marketplace commission owed by driver/seller -> DR 1210 / CR 4002
        service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(7L).sourceModule(SourceModule.TRIPS).sourceDocumentType("CAB_COMM").sourceDocumentId(6L)
                .postingType(PostingType.PARTNER_COMMISSION_ACCRUED).paymentChannel(PaymentChannel.PARTNER_RECEIVABLE)
                .baseAmount(new BigDecimal("30.00")).build());

        ArgumentCaptor<JournalEntryRequest> captor = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(engine, times(6)).createAndPostJournalEntry(captor.capture());
        List<JournalEntryRequest> reqs = captor.getAllValues();

        assertThat(reqs.get(0).getLines().get(0).getAccountCode()).isEqualTo("1110");
        assertThat(reqs.get(1).getLines().get(0).getAccountCode()).isEqualTo("1001");
        assertThat(reqs.get(2).getLines().get(0).getAccountCode()).isEqualTo("1020");
        assertThat(reqs.get(2).getLines().get(1).getAccountCode()).isEqualTo("4400");
        assertThat(reqs.get(3).getLines().get(0).getAccountCode()).isEqualTo("1001");
        assertThat(reqs.get(3).getLines().get(1).getAccountCode()).isEqualTo("1020");
        assertThat(reqs.get(4).getLines().get(0).getAccountCode()).isEqualTo("1110");
        assertThat(reqs.get(4).getLines().get(1).getAccountCode()).isEqualTo("1001");
        assertThat(reqs.get(5).getLines().get(0).getAccountCode()).isEqualTo("1210");
        assertThat(reqs.get(5).getLines().get(1).getAccountCode()).isEqualTo("4002");
    }

    @Test
    @DisplayName("OfflinePaymentService & EventRegistrationPaymentController route verified CASH vs non-CASH claims to canonical ledger")
    void officeCashAndOfflineEventConfirmEmitChannelAwareEvents() {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        OfflinePaymentClaimRepository claims = mock(OfflinePaymentClaimRepository.class);
        InvoiceRepository invoices = mock(InvoiceRepository.class);
        InvoiceSettlementService settlement = mock(InvoiceSettlementService.class);

        Community c5 = Community.builder().id(5L).name("C5").type("APARTMENT").build();
        AppUser resident = mockUser(1L, "RESIDENT", c5);
        AppUser office = mockUser(2L, "TREASURER", c5);
        Invoice invoice = Invoice.builder().id(10L).community(c5).resident(resident)
                .totalAmount(new BigDecimal("5000")).status("UNPAID").dueDate(LocalDate.of(2026, 12, 1)).build();
        when(invoices.findByIdAndCommunityId(10L, 5L)).thenReturn(Optional.of(invoice));
        when(settlement.outstanding(invoice)).thenReturn(new BigDecimal("5000"));
        when(claims.save(any())).thenAnswer(i -> i.getArgument(0));

        OfflinePaymentClaim cashClaim = OfflinePaymentClaim.builder().id(71L).communityId(5L).invoiceId(10L)
                .residentId(1L).mode("CASH").amount(new BigDecimal("1200.00"))
                .paidOn(LocalDate.of(2026, 12, 7)).status(OfflinePaymentClaim.Status.PENDING).build();
        when(claims.findById(71L)).thenReturn(Optional.of(cashClaim));

        OfflinePaymentService offlineService = new OfflinePaymentService(claims, invoices, settlement);
        ReflectionTestUtils.setField(offlineService, "eventPublisher", publisher);
        offlineService.decide(office, 71L, true, "Received in cash box");

        // Event registration offline confirm
        EventBookingRegistrationRepository regRepo = mock(EventBookingRegistrationRepository.class);
        EventBookingRegistration reg = EventBookingRegistration.builder()
                .id(88L).community(c5).bookingFee(350.0).paymentStatus("PENDING").build();
        when(regRepo.findById(88L)).thenReturn(Optional.of(reg));
        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getCommunityId()).thenReturn(5L);

        EventRegistrationPaymentController eventCtrl = new EventRegistrationPaymentController(
                regRepo, mock(UnifiedPaymentOrderService.class));
        ReflectionTestUtils.setField(eventCtrl, "eventPublisher", publisher);
        eventCtrl.confirmOfflinePayment(88L, Map.of("paymentMethod", "CASH"), principal);

        ArgumentCaptor<FinancialPostingEvent> captor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, times(2)).publishEvent(captor.capture());

        FinancialPostingCommand maintenanceCmd = captor.getAllValues().get(0).command();
        assertThat(maintenanceCmd.getSourceModule()).isEqualTo(SourceModule.MAINTENANCE);
        assertThat(maintenanceCmd.getPaymentChannel()).isEqualTo(PaymentChannel.CASH);
        assertThat(maintenanceCmd.isClearReceivable()).isTrue();
        assertThat(maintenanceCmd.getBaseAmount()).isEqualByComparingTo("1200.00");

        FinancialPostingCommand eventCmd = captor.getAllValues().get(1).command();
        assertThat(eventCmd.getSourceModule()).isEqualTo(SourceModule.EVENTS);
        assertThat(eventCmd.getPaymentChannel()).isEqualTo(PaymentChannel.CASH);
        assertThat(eventCmd.getBaseAmount()).isEqualByComparingTo("350.00");
    }

    @Test
    @DisplayName("CodCollectionService tracks delivery -> short/exact rider hand-in reconciliation -> bank deposit")
    void codCollectionLifecycleAndVarianceFlagging() {
        CodCollectionRepository repo = mock(CodCollectionRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        AtomicLong seq = new AtomicLong(1);
        when(repo.findByOrderDomainAndOrderId(any(), any())).thenReturn(Optional.empty());
        when(repo.save(any())).thenAnswer(i -> {
            CodCollectionRecord r = i.getArgument(0);
            if (r.getId() == null) r.setId(seq.getAndIncrement());
            return r;
        });

        CodCollectionService codService = new CodCollectionService(repo);
        ReflectionTestUtils.setField(codService, "eventPublisher", publisher);

        CodCollectionRecord rec = codService.recordCodCollected(
                5L, "FRESH", 101L, "ORD-FR-101", 99L, "Raju Rider", 12L, new BigDecimal("500.00"));
        assertThat(rec.getStatus()).isEqualTo(CodCollectionRecord.Status.COLLECTED_BY_RIDER);
        assertThat(rec.getExpectedAmount()).isEqualByComparingTo("500.00");

        when(repo.findAllById(List.of(1L))).thenReturn(List.of(rec));

        // Short remittance without explanation note must be rejected
        assertThatThrownBy(() -> codService.remitRiderBatch(5L, List.of(1L), new BigDecimal("450.00"), "Asha", ""))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("short");

        // Short remittance with note succeeds and flags VERIFIED_SHORT with -50 variance
        CodCollectionService.RemitResult remit = codService.remitRiderBatch(
                5L, List.of(1L), new BigDecimal("450.00"), "Asha", "Customer paid 50 less");
        assertThat(remit.varianceAmount()).isEqualByComparingTo("-50.00");
        assertThat(rec.getStatus()).isEqualTo(CodCollectionRecord.Status.VERIFIED_SHORT);
        assertThat(rec.getVarianceAmount()).isEqualByComparingTo("-50.00");

        // Bank deposit moves 450 to DEPOSITED_TO_BANK
        CodCollectionService.DepositResult deposit = codService.depositToBank(5L, List.of(1L), "HDFC-SLIP-1", "Evening deposit");
        assertThat(deposit.depositedTotal()).isEqualByComparingTo("450.00");
        assertThat(rec.getStatus()).isEqualTo(CodCollectionRecord.Status.DEPOSITED_TO_BANK);

        ArgumentCaptor<FinancialPostingEvent> events = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, times(3)).publishEvent(events.capture());
        assertThat(events.getAllValues().get(0).command().getPaymentChannel()).isEqualTo(PaymentChannel.COD_RIDER);
        assertThat(events.getAllValues().get(1).command().getPostingType()).isEqualTo(PostingType.COD_REMITTED_TO_OFFICE);
        assertThat(events.getAllValues().get(1).command().getBaseAmount()).isEqualByComparingTo("450.00");
        assertThat(events.getAllValues().get(2).command().getPostingType()).isEqualTo(PostingType.CASH_DEPOSITED_TO_BANK);
        assertThat(events.getAllValues().get(2).command().getBaseAmount()).isEqualByComparingTo("450.00");
    }

    @Test
    @DisplayName("Fresh, Commerce, Food Order, and Food Grocery COD deliveries trigger CodCollectionService")
    void codDeliveryHooksAcrossDomains() {
        CodCollectionService codService = mock(CodCollectionService.class);
        Community c = Community.builder().id(5L).name("C5").type("APARTMENT").build();
        AppUser runner = AppUser.builder().id(77L).fullName("Vikram Runner").build();

        // 1. Fresh handover DELIVERED
        CommerceOrderRepository freshOrderRepo = mock(CommerceOrderRepository.class);
        FreshDeliveryItemRepository itemRepo = mock(FreshDeliveryItemRepository.class);
        FreshDeliveryBatch batch = FreshDeliveryBatch.builder().id(11L).community(c).assignedRunner(runner).build();
        FreshDeliveryItem deliveryItem = FreshDeliveryItem.builder().id(22L).commerceOrderId(33L).deliveryBatch(batch).build();
        CommerceOrder freshCodOrder = CommerceOrder.builder().id(33L).orderNumber("FR-33").community(c)
                .channel(CommerceChannel.MARKETPLACE).paymentMethod("COD").paymentStatus("PENDING")
                .totalAmount(new BigDecimal("320.00")).build();
        when(itemRepo.findById(22L)).thenReturn(Optional.of(deliveryItem));
        when(freshOrderRepo.findById(33L)).thenReturn(Optional.of(freshCodOrder));

        FreshDispatchSettlementService freshSvc = new FreshDispatchSettlementService(
                mock(FreshPurchaseOrderRepository.class), mock(FreshPurchaseOrderItemRepository.class),
                mock(FreshDeliveryBatchRepository.class), itemRepo,
                mock(FreshVendorSettlementRepository.class), mock(VmsVendorRepository.class),
                mock(VendorProductRepository.class), mock(CommunityRepository.class),
                mock(AppUserRepository.class), mock(AuditService.class), mock(FreshCommissionStructureRepository.class));
        ReflectionTestUtils.setField(freshSvc, "commerceOrderRepository", freshOrderRepo);
        ReflectionTestUtils.setField(freshSvc, "codCollectionService", codService);

        UpdateHandoverRequest handoverReq = UpdateHandoverRequest.builder().handoverStatus(HandoverStatus.DELIVERED).build();
        freshSvc.updateHandover(22L, handoverReq);
        assertThat(freshCodOrder.getPaymentStatus()).isEqualTo("PAID");
        verify(codService).recordCodCollected(5L, "FRESH", 33L, "FR-33", 77L, "Vikram Runner", 11L, new BigDecimal("320.00"));

        // 2. Commerce markDelivered
        CommerceOrderRepository commRepo = mock(CommerceOrderRepository.class);
        CommerceNotificationService notifSvc = mock(CommerceNotificationService.class);
        AppUser admin = mockUser(1L, "ADMIN", c);
        CommerceOrder commOrder = CommerceOrder.builder().id(44L).orderNumber("CM-44").community(c)
                .channel(CommerceChannel.MARKETPLACE).status(CommerceOrderStatus.OUT_FOR_DELIVERY)
                .paymentMethod("COD").paymentStatus("INITIATED").totalAmount(new BigDecimal("610.00")).build();
        when(commRepo.findByOrderNumber("CM-44")).thenReturn(Optional.of(commOrder));
        when(commRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        CommerceCoreServiceImpl commerceSvc = new CommerceCoreServiceImpl(
                commRepo, mock(CommercePaymentRepository.class), mock(CommerceHandoverPassRepository.class),
                mock(CommerceReviewRepository.class), mock(CommerceDisputeRepository.class),
                mock(CommerceSettlementRepository.class), mock(CommerceProductRepository.class),
                mock(CommerceRefundRepository.class), mock(CommerceRiskEngine.class), null,
                mock(CommerceInvoiceService.class), mock(CommerceInventoryService.class),
                mock(CommerceLoyaltyService.class), notifSvc, mock(AppUserRepository.class),
                mock(CommerceCommissionService.class));
        ReflectionTestUtils.setField(commerceSvc, "codCollectionService", codService);
        CommerceOrderDto deliveredDto = commerceSvc.markDelivered(admin, "CM-44");
        assertThat(deliveredDto.getStatus()).isEqualTo(CommerceOrderStatus.DELIVERED);
        assertThat(commOrder.getPaymentStatus()).isEqualTo("PAID");
        verify(codService).recordCodCollected(5L, "COMMERCE", 44L, "CM-44", null, null, null, new BigDecimal("610.00"));

        // 3. FoodOrder updateStatus DELIVERED
        FoodOrderRepository foodOrderRepo = mock(FoodOrderRepository.class);
        FoodOrder foodOrder = FoodOrder.builder().id(55L).orderNumber("FD-55").community(c)
                .user(runner).status(FoodOrder.OrderStatus.OUT_FOR_DELIVERY).paymentMethod("COD")
                .paymentStatus(FoodOrder.PaymentStatus.PENDING).totalAmount(new BigDecimal("215.00")).build();
        when(foodOrderRepo.findByIdAndCommunityId(55L, 5L)).thenReturn(Optional.of(foodOrder));
        when(foodOrderRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        FoodOrderService foodOrderSvc = new FoodOrderService(
                foodOrderRepo, mock(FoodOrderItemRepository.class), mock(FoodOrderTrackingRepository.class),
                mock(FoodOrderRatingRepository.class), mock(FoodGroupOrderRepository.class),
                mock(FoodGroupOrderParticipantRepository.class), mock(FoodOrderRefundRepository.class),
                mock(FoodOrderPricing.class));
        ReflectionTestUtils.setField(foodOrderSvc, "codCollectionService", codService);
        foodOrderSvc.updateStatus(5L, 77L, 55L, "DELIVERED");
        assertThat(foodOrder.getPaymentStatus()).isEqualTo(FoodOrder.PaymentStatus.PAID);
        verify(codService).recordCodCollected(5L, "FOOD_ORDER", 55L, "FD-55", null, null, null, new BigDecimal("215.00"));

        // 4. FoodGroceryService updateStatus DELIVERED
        FoodGroceryOrderRepository groceryRepo = mock(FoodGroceryOrderRepository.class);
        FoodGroceryOrder gOrder = FoodGroceryOrder.builder().id(66L).orderNumber("FG-66").community(c)
                .user(runner).status(FoodGroceryOrder.GroceryOrderStatus.OUT_FOR_DELIVERY).paymentMethod("COD")
                .paymentStatus(FoodGroceryOrder.PaymentStatus.PENDING).totalAmount(new BigDecimal("180.00")).build();
        when(groceryRepo.findByIdAndCommunityId(66L, 5L)).thenReturn(Optional.of(gOrder));
        when(groceryRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        FoodGroceryService grocerySvc = new FoodGroceryService(
                mock(FoodGroceryStoreRepository.class), mock(FoodGroceryCategoryRepository.class),
                mock(FoodGroceryProductRepository.class), groceryRepo, mock(FoodGroceryOrderItemRepository.class),
                mock(FoodGroceryDeliverySlotRepository.class), mock(FoodGroceryWishlistRepository.class));
        ReflectionTestUtils.setField(grocerySvc, "codCollectionService", codService);
        grocerySvc.updateStatus(5L, 66L, "DELIVERED");
        assertThat(gOrder.getPaymentStatus()).isEqualTo(FoodGroceryOrder.PaymentStatus.PAID);
        verify(codService).recordCodCollected(5L, "FOOD_GROCERY", 66L, "FG-66", null, null, null, new BigDecimal("180.00"));
    }

    @Test
    @DisplayName("Cash Cab Trips & Marketplace CASH_ON_HANDOVER accrue only platform commission (1210/4002) and never double-pay driver/seller")
    void cashCabAndMarketplaceCodBookCommissionOnly() {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        Community c = Community.builder().id(5L).name("C5").type("APARTMENT").build();

        // 1. Cash Cab trip completion
        AppUser driverUser = AppUser.builder().id(9L).fullName("Driver Raj").build();
        MobilityDriver driver = MobilityDriver.builder().id(19L).user(driverUser)
                .currentLat(17.44).currentLng(78.35).totalTrips(0).build();
        MobilityTrip cashTrip = MobilityTrip.builder()
                .id(70L).tripRef("MOB-70").community(c).driver(driver)
                .serviceType(MobilityServiceType.CAB)
                .status(MobilityTripStatus.PICKED_UP).paymentMethod("CASH").paymentStatus("PENDING")
                .quotedTotal(new BigDecimal("200.00")).build();
        MobilityTripRepository tripRepo = mock(MobilityTripRepository.class);
        MobilityDriverRepository driverRepo = mock(MobilityDriverRepository.class);
        when(driverRepo.findByUserId(9L)).thenReturn(Optional.of(driver));
        when(tripRepo.findById(70L)).thenReturn(Optional.of(cashTrip));
        when(tripRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        MobilityServiceImpl mobSvc = new MobilityServiceImpl(
                tripRepo, driverRepo, mock(MobilityDriverDocumentRepository.class), mock(MobilityVehicleRepository.class),
                mock(MobilityDriverOfferRepository.class), mock(MobilityCarpoolOfferRepository.class),
                mock(MobilityCarpoolBookingRepository.class), mock(MobilityJourneySlotRepository.class),
                mock(MobilityJourneyMatchRepository.class), mock(MobilityAirportRideRequestRepository.class),
                mock(MobilityServiceZoneRepository.class), mock(CommunityRepository.class),
                mock(com.manacommunity.api.trip.engine.CommuteMatchingEngine.class),
                mock(ExpoPushService.class), mock(FileStorageService.class));
        ReflectionTestUtils.setField(mobSvc, "eventPublisher", publisher);
        mobSvc.updateTripStatus(driverUser, 70L, "COMPLETED");

        assertThat(cashTrip.getPlatformFee()).isEqualByComparingTo("20.00");
        assertThat(cashTrip.getDriverPayout()).isEqualByComparingTo("180.00");
        assertThat(cashTrip.isSettled()).isTrue();

        // 2. Marketplace CASH_ON_HANDOVER delivered
        AppUser buyer = AppUser.builder().id(8L).fullName("Buyer Anita").build();
        MarketOrderRepository mOrderRepo = mock(MarketOrderRepository.class);
        MarketplaceSettlementService settlementSvc = mock(MarketplaceSettlementService.class);
        MarketOrder codMarketOrder = MarketOrder.builder()
                .id(80L).orderNumber("MK-80").community(c)
                .buyer(buyer).seller(driverUser)
                .status(MarketOrder.OrderStatus.CONFIRMED)
                .paymentMethod(MarketOrder.PaymentMethod.CASH_ON_HANDOVER)
                .paymentStatus(MarketOrder.PaymentStatus.PENDING)
                .subtotalAmount(new BigDecimal("1000.00"))
                .totalAmount(new BigDecimal("1000.00")).build();
        when(mOrderRepo.findById(80L)).thenReturn(Optional.of(codMarketOrder));
        when(mOrderRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        MarketOrderService marketSvc = new MarketOrderService(
                mOrderRepo, mock(MarketOrderItemRepository.class), mock(MarketListingRepository.class),
                mock(AppUserRepository.class), mock(MarketHandoverSecurityService.class),
                mock(MarketInventoryEngine.class), settlementSvc,
                mock(com.manacommunity.api.marketplace.service.MarketCouponService.class));
        ReflectionTestUtils.setField(marketSvc, "eventPublisher", publisher);
        marketSvc.updateStatus(80L, "DELIVERED");

        verify(settlementSvc, never()).releaseSettlementToSeller(any());
        assertThat(codMarketOrder.getPaymentStatus()).isEqualTo(MarketOrder.PaymentStatus.PAID);

        ArgumentCaptor<FinancialPostingEvent> captor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, times(2)).publishEvent(captor.capture());

        FinancialPostingCommand cabCmd = captor.getAllValues().get(0).command();
        assertThat(cabCmd.getSourceModule()).isEqualTo(SourceModule.TRIPS);
        assertThat(cabCmd.getPostingType()).isEqualTo(PostingType.PARTNER_COMMISSION_ACCRUED);
        assertThat(cabCmd.getPaymentChannel()).isEqualTo(PaymentChannel.PARTNER_RECEIVABLE);
        assertThat(cabCmd.getBaseAmount()).isEqualByComparingTo("20.00");

        FinancialPostingCommand marketCmd = captor.getAllValues().get(1).command();
        assertThat(marketCmd.getSourceModule()).isEqualTo(SourceModule.MARKETPLACE);
        assertThat(marketCmd.getPostingType()).isEqualTo(PostingType.PARTNER_COMMISSION_ACCRUED);
        assertThat(marketCmd.getPaymentChannel()).isEqualTo(PaymentChannel.PARTNER_RECEIVABLE);
        assertThat(marketCmd.getBaseAmount()).isEqualByComparingTo("20.00");
    }

    private static AppUser mockUser(Long id, String role, Community community) {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(id);
        when(user.getCommunity()).thenReturn(community);
        when(user.getFullName()).thenReturn(role.toLowerCase() + id);
        when(user.getRole()).thenReturn(role);
        when(user.hasRole(role)).thenReturn(true);
        return user;
    }
}
