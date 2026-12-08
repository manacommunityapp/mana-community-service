package com.manacommunity.api.socialcircle.service;

import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.service.CommerceInventoryService;
import com.manacommunity.api.events.dto.EventExpenseRequest;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventExpense;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.events.repository.EventExpenseRepository;
import com.manacommunity.api.events.service.EventExpenseService;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.food.repository.FoodGroceryOrderRepository;
import com.manacommunity.api.food.repository.FoodOrderRepository;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.health.repository.HealthDoctorRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.PayablePricing;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.socialcircle.dto.KittyPartyExpenseDtos.*;
import com.manacommunity.api.socialcircle.dto.KittyPartyLedgerDtos.*;
import com.manacommunity.api.socialcircle.dto.KittyPartyVendorPackageDtos.*;
import com.manacommunity.api.socialcircle.entity.*;
import com.manacommunity.api.socialcircle.repository.*;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import com.manacommunity.api.transactioncore.listener.ModulePaymentConfirmationListener;
import com.manacommunity.api.transactioncore.listener.PaymentLedgerPostingListener;
import com.manacommunity.api.trip.repository.TripBookingRepository;
import com.manacommunity.api.trip.repository.TripRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Social Circles Payment, CFBOS GL & Hardening Integration Tests")
class SocialCirclePaymentAndGlIntegrationTest {

    private Community community;
    private AppUser hostUser;
    private AppUser member2;
    private AppUser member3;
    private KittyPartyCircle circle;

    @BeforeEach
    void setUp() {
        community = new Community();
        community.setId(7L);
        community.setName("Lotus Enclave");

        hostUser = new AppUser();
        hostUser.setId(101L);
        hostUser.setFullName("Ananya Rao");
        hostUser.setPhone("9876543210");
        hostUser.setCommunity(community);

        member2 = new AppUser();
        member2.setId(102L);
        member2.setFullName("Meera Iyer");
        member2.setPhone("9876500002");
        member2.setCommunity(community);

        member3 = new AppUser();
        member3.setId(103L);
        member3.setFullName("Kavya Nair");
        member3.setPhone("9876500003");
        member3.setCommunity(community);

        circle = KittyPartyCircle.builder()
                .id(55L)
                .community(community)
                .circleName("Lotus Kitty Circle")
                .status("ACTIVE")
                .createdBy(hostUser)
                .build();
    }

    @Test
    @DisplayName("Vendor package booking prices PER_GUEST + GST + platform fee server-side")
    void vendorBookingCalculatesServerPrice() {
        KittyPartyVendorPackageRepository pkgRepo = mock(KittyPartyVendorPackageRepository.class);
        KittyPartyCircleRepository circleRepo = mock(KittyPartyCircleRepository.class);
        CommunityRepository commRepo = mock(CommunityRepository.class);
        KittyPartyVendorBookingRepository bookingRepo = mock(KittyPartyVendorBookingRepository.class);
        KittyPartyAuthorizationService authService = mock(KittyPartyAuthorizationService.class);

        KittyPartyVendorPackageService service = new KittyPartyVendorPackageService(pkgRepo, circleRepo, commRepo);
        ReflectionTestUtils.setField(service, "bookingRepository", bookingRepo);
        ReflectionTestUtils.setField(service, "authorizationService", authService);

        KittyPartyVendorPackage pkg = KittyPartyVendorPackage.builder()
                .id(301L)
                .community(community)
                .category("CATERING")
                .packageName("High Tea Spread")
                .unitPrice(new BigDecimal("550.00"))
                .pricingUnit("PER_GUEST")
                .gstRate(new BigDecimal("5.00"))
                .platformFeePercent(new BigDecimal("2.00"))
                .isActive(true)
                .build();

        when(circleRepo.findByIdAndDeletedAtIsNull(55L)).thenReturn(Optional.of(circle));
        when(pkgRepo.findById(301L)).thenReturn(Optional.of(pkg));
        when(bookingRepo.save(any())).thenAnswer(inv -> {
            KittyPartyVendorBooking b = inv.getArgument(0);
            b.setId(901L);
            return b;
        });

        VendorBookingResponse resp = service.createBooking(55L, 301L, hostUser,
                CreateVendorBookingRequest.builder().guestCount(10).eventDate(LocalDate.of(2026, 12, 20)).build());

        verify(authService).assertCircleMember(55L, 101L);
        assertThat(resp.getId()).isEqualTo(901L);
        assertThat(resp.getBaseAmount()).isEqualByComparingTo("5500.00");
        assertThat(resp.getTaxAmount()).isEqualByComparingTo("275.00");
        assertThat(resp.getPlatformFeeAmount()).isEqualByComparingTo("110.00");
        assertThat(resp.getTotalAmount()).isEqualByComparingTo("5885.00");
        assertThat(resp.getStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(resp.getPaymentStatus()).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("PayablePricing resolves KITTY_VENDOR_BOOKING and KITTY_EXPENSE_SHARE with ownership checks")
    void payablePricingResolvesSocialCircleOrders() {
        KittyPartyVendorBookingRepository bookingRepo = mock(KittyPartyVendorBookingRepository.class);
        KittyPartyExpenseShareRepository shareRepo = mock(KittyPartyExpenseShareRepository.class);
        PaymentOrderRepository orderRepo = mock(PaymentOrderRepository.class);

        PayablePricing pricing = new PayablePricing(
                mock(EventBookingRegistrationRepository.class),
                mock(ResourceBookingRepository.class),
                mock(HealthAppointmentRepository.class),
                mock(HealthDoctorRepository.class),
                mock(FoodOrderRepository.class),
                mock(FoodGroceryOrderRepository.class),
                mock(CommerceOrderRepository.class),
                mock(TripBookingRepository.class),
                mock(TripRepository.class),
                orderRepo);
        ReflectionTestUtils.setField(pricing, "kittyVendorBookings", bookingRepo);
        ReflectionTestUtils.setField(pricing, "kittyExpenseShares", shareRepo);

        KittyPartyVendorBooking booking = KittyPartyVendorBooking.builder()
                .id(901L).circle(circle).community(community).bookedBy(hostUser)
                .totalAmount(new BigDecimal("5885.00")).status("PENDING_PAYMENT").paymentStatus("PENDING").build();
        when(bookingRepo.findById(901L)).thenReturn(Optional.of(booking));

        assertThat(pricing.supports(PaymentReferenceType.KITTY_VENDOR_BOOKING)).isTrue();
        assertThat(pricing.priceForPayer(PaymentReferenceType.KITTY_VENDOR_BOOKING, 901L, 7L, 101L))
                .isEqualByComparingTo("5885.00");
        assertThatThrownBy(() -> pricing.priceForPayer(PaymentReferenceType.KITTY_VENDOR_BOOKING, 901L, 7L, 102L))
                .isInstanceOf(AccessDeniedException.class);

        KittyPartyExpenseShare share = KittyPartyExpenseShare.builder()
                .id(401L).communityId(7L).circleId(55L).user(member2)
                .shareAmount(new BigDecimal("333.33")).settlementStatus("PENDING").build();
        when(shareRepo.findById(401L)).thenReturn(Optional.of(share));

        assertThat(pricing.supports(PaymentReferenceType.KITTY_EXPENSE_SHARE)).isTrue();
        assertThat(pricing.priceForPayer(PaymentReferenceType.KITTY_EXPENSE_SHARE, 401L, 7L, 102L))
                .isEqualByComparingTo("333.33");

        share.setSettlementStatus("SETTLED");
        assertThatThrownBy(() -> pricing.priceForPayer(PaymentReferenceType.KITTY_EXPENSE_SHARE, 401L, 7L, 102L))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @DisplayName("Gateway capture confirms KITTY_VENDOR_BOOKING & KITTY_EXPENSE_SHARE and posts CFBOS SOCIAL_CIRCLES JE")
    void gatewayCaptureConfirmsAndPostsGl() {
        PaymentOrderRepository orderRepo = mock(PaymentOrderRepository.class);
        KittyPartyVendorBookingRepository bookingRepo = mock(KittyPartyVendorBookingRepository.class);
        KittyPartyExpenseShareRepository shareRepo = mock(KittyPartyExpenseShareRepository.class);

        PayablePricing pricing = new PayablePricing(
                mock(EventBookingRegistrationRepository.class),
                mock(ResourceBookingRepository.class),
                mock(HealthAppointmentRepository.class),
                mock(HealthDoctorRepository.class),
                mock(FoodOrderRepository.class),
                mock(FoodGroceryOrderRepository.class),
                mock(CommerceOrderRepository.class),
                mock(TripBookingRepository.class),
                mock(TripRepository.class),
                orderRepo);
        ReflectionTestUtils.setField(pricing, "kittyVendorBookings", bookingRepo);
        ReflectionTestUtils.setField(pricing, "kittyExpenseShares", shareRepo);

        ModulePaymentConfirmationListener confirmListener = new ModulePaymentConfirmationListener(
                orderRepo,
                mock(EventBookingRegistrationRepository.class),
                mock(ResourceBookingRepository.class),
                mock(HealthAppointmentRepository.class),
                mock(FoodOrderRepository.class),
                mock(FoodGroceryOrderRepository.class),
                mock(CommerceOrderRepository.class),
                mock(CommerceInventoryService.class),
                mock(TripBookingRepository.class),
                mock(HomeServiceBookingRepository.class),
                mock(SportsEventRegistrationRepository.class),
                mock(InvoiceSettlementService.class),
                pricing);
        ReflectionTestUtils.setField(confirmListener, "kittyVendorBookingRepo", bookingRepo);
        ReflectionTestUtils.setField(confirmListener, "kittyExpenseShareRepo", shareRepo);

        KittyPartyVendorBooking booking = KittyPartyVendorBooking.builder()
                .id(901L).circle(circle).community(community).bookedBy(hostUser)
                .totalAmount(new BigDecimal("5885.00")).status("PENDING_PAYMENT").paymentStatus("PENDING").build();
        PaymentOrder bookingOrder = PaymentOrder.builder()
                .id(77L).communityId(7L).payerUserId(101L).gateway(PaymentGateway.CASHFREE)
                .gatewayOrderId("CF-77").gatewayPaymentId("CF-PAY-77")
                .referenceType(PaymentReferenceType.KITTY_VENDOR_BOOKING).referenceId(901L)
                .amount(new BigDecimal("5885.00")).status(PaymentOrderStatus.SUCCESS).build();

        when(bookingRepo.findById(901L)).thenReturn(Optional.of(booking));
        when(orderRepo.findById(77L)).thenReturn(Optional.of(bookingOrder));
        when(orderRepo.findByReferenceTypeAndReferenceId(PaymentReferenceType.KITTY_VENDOR_BOOKING, 901L))
                .thenReturn(List.of(bookingOrder));

        GatewayPaymentCapturedEvent event = new GatewayPaymentCapturedEvent(
                GatewayPaymentCapturedEvent.Gateway.CASHFREE, "CF-77", "CF-PAY-77",
                new BigDecimal("5885.00"), "INR", "Vendor booking #901", 77L);

        confirmListener.onPaymentCaptured(event);

        assertThat(booking.getStatus()).isEqualTo("CONFIRMED");
        assertThat(booking.getPaymentStatus()).isEqualTo("PAID");
        assertThat(booking.getPaymentOrderId()).isEqualTo(77L);

        // Now verify GL posting + journalEntryId back-link
        CanonicalLedgerPostingService canonical = mock(CanonicalLedgerPostingService.class);
        PaymentLedgerPostingListener ledgerListener = new PaymentLedgerPostingListener(
                mock(AccountingEngine.class), mock(AccountRepository.class), orderRepo);
        ReflectionTestUtils.setField(ledgerListener, "canonicalPostingService", canonical);
        ReflectionTestUtils.setField(ledgerListener, "kittyVendorBookingRepo", bookingRepo);
        ReflectionTestUtils.setField(ledgerListener, "kittyExpenseShareRepo", shareRepo);

        when(canonical.postOrSkipIfUninitialized(any()))
                .thenReturn(Optional.of(JournalEntry.builder().id(888L).entryNumber("JE-888").build()));

        ledgerListener.onPaymentCaptured(event);

        ArgumentCaptor<FinancialPostingCommand> cmdCaptor = ArgumentCaptor.forClass(FinancialPostingCommand.class);
        verify(canonical).postOrSkipIfUninitialized(cmdCaptor.capture());
        assertThat(cmdCaptor.getValue().getSourceModule()).isEqualTo(SourceModule.SOCIAL_CIRCLES);
        assertThat(booking.getJournalEntryId()).isEqualTo(888L);
    }

    @Test
    @DisplayName("EventExpenseService skips society EVENTS GL postings when fundingSource is MEMBER_POOLED")
    void memberPooledExpenseSkipsSocietyGl() {
        EventExpenseRepository expenseRepo = mock(EventExpenseRepository.class);
        EventCommunityRepository eventRepo = mock(EventCommunityRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        EventExpenseService service = new EventExpenseService(expenseRepo, eventRepo);
        ReflectionTestUtils.setField(service, "eventPublisher", publisher);

        EventCommunity event = new EventCommunity();
        event.setId(12L);
        event.setTitle("Kitty Gathering");
        event.setCommunity(community);

        when(eventRepo.findById(12L)).thenReturn(Optional.of(event));
        when(expenseRepo.save(any())).thenAnswer(inv -> {
            EventExpense e = inv.getArgument(0);
            e.setId(501L);
            return e;
        });

        EventExpenseRequest req = new EventExpenseRequest();
        req.setEventId(12L);
        req.setDescription("Cake & Snacks");
        req.setAmount(1500.0);
        req.setStatus("PAID");
        req.setFundingSource("MEMBER_POOLED");
        req.setKittyEventId(77L);

        var resp = service.create(req, hostUser, community);
        assertThat(resp.getFundingSource()).isEqualTo("MEMBER_POOLED");
        assertThat(resp.getKittyEventId()).isEqualTo(77L);
        verifyNoInteractions(publisher);
    }

    @Test
    @DisplayName("Expense split distributes rounding remainder cleanly and enforces idempotency & circle auth")
    void expenseSplitIdempotencyAndRounding() {
        KittyPartyExpenseShareRepository shareRepo = mock(KittyPartyExpenseShareRepository.class);
        EventExpenseRepository expenseRepo = mock(EventExpenseRepository.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        KittyPartyAuthorizationService authService = mock(KittyPartyAuthorizationService.class);

        KittyPartyExpenseSplitService splitService = new KittyPartyExpenseSplitService(shareRepo, expenseRepo, userRepo);
        ReflectionTestUtils.setField(splitService, "authorizationService", authService);

        EventExpense expense = EventExpense.builder()
                .id(601L).description("Decor").amount(100.0).community(community).createdBy(hostUser).build();

        when(expenseRepo.findById(601L)).thenReturn(Optional.of(expense));
        when(userRepo.findById(101L)).thenReturn(Optional.of(hostUser));
        when(userRepo.findById(102L)).thenReturn(Optional.of(member2));
        when(userRepo.findById(103L)).thenReturn(Optional.of(member3));
        when(shareRepo.findByIdempotencyKey("idem-1")).thenReturn(Optional.empty());
        when(shareRepo.findByExpenseIdAndUserId(any(), any())).thenReturn(Optional.empty());
        when(shareRepo.save(any())).thenAnswer(inv -> {
            KittyPartyExpenseShare s = inv.getArgument(0);
            if (s.getId() == null) s.setId(s.getUser().getId());
            return s;
        });

        List<ExpenseShareResponse> shares = splitService.splitExpense(601L,
                SplitExpenseRequest.builder()
                        .expenseId(601L)
                        .circleId(55L)
                        .participantUserIds(List.of(101L, 102L, 103L))
                        .build(),
                hostUser,
                "idem-1");

        assertThat(shares).hasSize(3);
        BigDecimal sum = shares.stream().map(ExpenseShareResponse::getShareAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).isEqualByComparingTo("100.00");
        assertThat(shares.get(0).getShareAmount()).isEqualByComparingTo("33.34");
        assertThat(shares.get(1).getShareAmount()).isEqualByComparingTo("33.33");
        verify(authService, atLeastOnce()).assertCircleMember(55L, 101L);
        verify(authService).assertCircleMember(55L, 102L);
        verify(authService).assertCircleMember(55L, 103L);
    }

    @Test
    @DisplayName("KittyPartyLedgerService supports WEEKLY frequency, stored upiVpa, and CSV formula neutralization")
    void ledgerFrequencyUpiAndCsvHardening() {
        KittyPartyCycleRepository cycleRepo = mock(KittyPartyCycleRepository.class);
        KittyPartyContributionRepository contribRepo = mock(KittyPartyContributionRepository.class);
        KittyPartyRotationRepository rotRepo = mock(KittyPartyRotationRepository.class);
        KittyPartyCircleRepository circleRepo = mock(KittyPartyCircleRepository.class);
        KittyPartyMemberRepository memberRepo = mock(KittyPartyMemberRepository.class);
        KittyPartyAuditLogRepository auditRepo = mock(KittyPartyAuditLogRepository.class);
        KittyPartyDisputeRepository disputeRepo = mock(KittyPartyDisputeRepository.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        KittyPartyAuthorizationService authService = mock(KittyPartyAuthorizationService.class);

        KittyPartyLedgerService ledgerService = new KittyPartyLedgerService(
                cycleRepo, contribRepo, rotRepo, circleRepo, memberRepo,
                auditRepo, disputeRepo, userRepo, null, authService);

        KittyPartyCircle evilCircle = KittyPartyCircle.builder()
                .id(55L).community(community).circleName("=CMD|'/C calc'!A0").createdBy(hostUser).build();
        KittyPartyCycle weeklyCycle = KittyPartyCycle.builder()
                .id(200L).circle(evilCircle).cycleName("+SUM(A1:A2)")
                .contributionAmount(new BigDecimal("500.00"))
                .frequency("WEEKLY")
                .memberCount(4)
                .startDate(LocalDate.now().minusWeeks(2))
                .financialMode("RECORD_ONLY")
                .status("ACTIVE")
                .createdBy(hostUser)
                .build();

        KittyPartyMember memberWithVpa = KittyPartyMember.builder()
                .circle(evilCircle).user(member2).upiVpa("meera.iyer@okicici").membershipStatus("ACTIVE").build();
        KittyPartyRotation rot1 = KittyPartyRotation.builder()
                .cycle(weeklyCycle).beneficiaryUser(member2).periodNumber(1).rotationStatus("PLANNED").build();

        when(cycleRepo.findById(200L)).thenReturn(Optional.of(weeklyCycle));
        when(rotRepo.findByCycleIdOrderByPeriodNumberAsc(200L)).thenReturn(List.of(rot1));
        when(rotRepo.findByCycleIdAndPeriodNumber(200L, 1)).thenReturn(Optional.of(rot1));
        when(memberRepo.findByCircleIdAndUserId(55L, 102L)).thenReturn(Optional.of(memberWithVpa));
        when(contribRepo.findByCycleIdOrderByPeriodNumberAsc(200L)).thenReturn(List.of());
        when(contribRepo.findByCycleIdAndPeriodNumber(200L, 1)).thenReturn(List.of());

        assertThat(ledgerService.computeCurrentPeriod(weeklyCycle)).isEqualTo(3);
        assertThat(ledgerService.computePeriodDueDate(weeklyCycle.getStartDate(), 2, "WEEKLY"))
                .isEqualTo(weeklyCycle.getStartDate().plusWeeks(1).plusDays(10));

        MonthlyStatementResponse stmt = ledgerService.generateMonthlyStatement(200L, 1);
        assertThat(stmt.getBeneficiaryUpiId()).isEqualTo("meera.iyer@okicici");

        String csv = ledgerService.generateStatementCsv(200L, 1);
        assertThat(csv).contains("\"'=CMD|'/C calc'!A0\"");
        assertThat(csv).contains("\"'+SUM(A1:A2)\"");
    }
}
