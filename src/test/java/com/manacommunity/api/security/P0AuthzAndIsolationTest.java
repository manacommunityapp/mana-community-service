package com.manacommunity.api.security;

import com.manacommunity.api.clubhouse.dto.ClubhouseDtos.PosOrderRequest;
import com.manacommunity.api.clubhouse.entity.FlatTabAccountEntity;
import com.manacommunity.api.clubhouse.repository.FlatTabAccountRepository;
import com.manacommunity.api.clubhouse.repository.PosDailyBatchRepository;
import com.manacommunity.api.clubhouse.repository.PosOrderRepository;
import com.manacommunity.api.clubhouse.repository.PosTabChallengeRepository;
import com.manacommunity.api.clubhouse.service.ClubhousePosService;
import com.manacommunity.api.events.controller.EventVenueController;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.gate.controller.GateHardwareController;
import com.manacommunity.api.gate.repository.GateEventRepository;
import com.manacommunity.api.gate.repository.RfidTagMappingRepository;
import com.manacommunity.api.gate.service.GateHardwareDispatcher;
import com.manacommunity.api.health.controller.HealthDirectoryApiController;
import com.manacommunity.api.health.service.HealthDomainService;
import com.manacommunity.api.hrm.controller.HrPayrollController;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.hrm.service.HrPayrollService;
import com.manacommunity.api.marketplace.controller.MarketOrderController;
import com.manacommunity.api.marketplace.dto.MarketOrderRequest;
import com.manacommunity.api.marketplace.dto.MarketOrderResponse;
import com.manacommunity.api.marketplace.entity.MarketListing;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.entity.MarketOrderItem;
import com.manacommunity.api.marketplace.repository.MarketListingRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderItemRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.marketplace.service.MarketHandoverSecurityService;
import com.manacommunity.api.marketplace.service.MarketOrderService;
import com.manacommunity.api.marketplace.service.MarketplaceSettlementService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.dto.CreatePaymentOrderRequest;
import com.manacommunity.api.payments.dto.UnifiedPaymentOrderResponse;
import com.manacommunity.api.payments.controller.UnifiedPaymentOrderController;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.service.RazorpayPaymentService;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.rbac.service.CrossSocietyTenantGuard;
import com.manacommunity.api.sports.controller.SportsVendorController;
import com.manacommunity.api.sports.controller.SportsVenueController;
import com.manacommunity.api.sports.dto.SportsVendorDtos.BookingResponse;
import com.manacommunity.api.sports.dto.SportsVendorDtos.CreateBookingRequest;
import com.manacommunity.api.sports.model.SportsCourt;
import com.manacommunity.api.sports.model.SportsCourtSlot;
import com.manacommunity.api.sports.model.SportsVenue;
import com.manacommunity.api.sports.model.SportsVendorBooking;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.service.SportsVendorService;
import com.manacommunity.api.sports.service.impl.SportsVendorServiceImpl;
import com.manacommunity.api.sportsops.entity.OpenPlayParticipant;
import com.manacommunity.api.sportsops.entity.OpenPlaySession;
import com.manacommunity.api.sportsops.entity.TournamentMerchandise;
import com.manacommunity.api.sportsops.repository.MerchandiseOrderRepository;
import com.manacommunity.api.sportsops.repository.OpenPlayParticipantRepository;
import com.manacommunity.api.sportsops.repository.OpenPlaySessionRepository;
import com.manacommunity.api.sportsops.repository.TournamentMerchandiseRepository;
import com.manacommunity.api.sportsops.service.MerchandiseService;
import com.manacommunity.api.sportsops.service.OpenPlayService;
import com.manacommunity.api.testautomation.controller.TestAutomationController;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.bind.annotation.RequestMapping;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class P0AuthzAndIsolationTest {

    @Mock private FlatTabAccountRepository accountRepo;
    @Mock private PosTabChallengeRepository challengeRepo;
    @Mock private PosOrderRepository posOrderRepo;
    @Mock private PosDailyBatchRepository batchRepo;

    @Mock private SportsVenueRepository sportsVenueRepo;
    @Mock private SportsCourtRepository sportsCourtRepo;
    @Mock private SportsCourtSlotRepository sportsSlotRepo;
    @Mock private SportsVendorBookingRepository sportsBookingRepo;
    @Mock private SportsCoachRepository sportsCoachRepo;
    @Mock private SportsBatchRepository sportsBatchRepo;
    @Mock private SportsOfficialRepository sportsOfficialRepo;

    @Mock private MarketOrderRepository marketOrderRepo;
    @Mock private MarketOrderItemRepository marketOrderItemRepo;
    @Mock private MarketListingRepository marketListingRepo;
    @Mock private AppUserRepository userRepo;
    @Mock private MarketHandoverSecurityService handoverSecurityService;
    @Mock private com.manacommunity.api.marketplace.service.MarketInventoryEngine inventoryEngine;
    @Mock private MarketplaceSettlementService settlementService;

    @Mock private OpenPlaySessionRepository openPlaySessionRepo;
    @Mock private OpenPlayParticipantRepository openPlayParticipantRepo;

    @Mock private TournamentMerchandiseRepository merchItemRepo;
    @Mock private MerchandiseOrderRepository merchOrderRepo;

    private UserPrincipal principal(long userId, long communityId, String role) {
        return new UserPrincipal(
                userId,
                "user" + userId + "@mana.test",
                "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role)),
                null,
                communityId
        );
    }

    private Community community(long id) {
        Community c = new Community();
        c.setId(id);
        c.setName("Community " + id);
        return c;
    }

    private AppUser appUser(long id, Community community) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setFullName("User " + id);
        u.setEmail("u" + id + "@mana.test");
        u.setCommunity(community);
        return u;
    }

    @Test
    void testAutomationController_isBlockedInProdAndRequiresSuperAdmin() {
        Profile profile = TestAutomationController.class.getAnnotation(Profile.class);
        assertNotNull(profile);
        assertTrue(Arrays.asList(profile.value()).contains("!prod"));

        PreAuthorize preAuth = TestAutomationController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(preAuth);
        assertEquals("hasRole('SUPER_ADMIN')", preAuth.value());
    }

    @Test
    void eventVenueAndSportsVenue_doNotCollideOnApiVenues() {
        RequestMapping eventMapping = EventVenueController.class.getAnnotation(RequestMapping.class);
        RequestMapping sportsMapping = SportsVenueController.class.getAnnotation(RequestMapping.class);
        assertNotNull(eventMapping);
        assertNotNull(sportsMapping);

        List<String> eventPaths = Arrays.asList(eventMapping.value());
        List<String> sportsPaths = Arrays.asList(sportsMapping.value());
        assertFalse(eventPaths.contains("/api/venues"));
        assertFalse(eventPaths.contains("/venues"));
        assertTrue(sportsPaths.contains("/api/venues"));
    }

    @Test
    void clubhousePosService_rejectsExpiredOfflineTotpQr() {
        ClubhousePosService service = new ClubhousePosService(accountRepo, challengeRepo, posOrderRepo, batchRepo,
                mock(com.manacommunity.api.resident.repository.CommunityFlatRepository.class));
        FlatTabAccountEntity account = new FlatTabAccountEntity();
        account.setAccountId(UUID.randomUUID());
        account.setSocietyId(10L);
        account.setFlatId(42L);
        account.setCreditLimitPaise(1_000_000L);
        account.setActiveHoldsPaise(0L);
        account.setUnbilledTabPaise(0L);

        when(posOrderRepo.findBySocietyIdAndClientTxUuid(eq(10L), anyString())).thenReturn(Optional.empty());
        when(accountRepo.findBySocietyIdAndFlatId(10L, 42L)).thenReturn(Optional.of(account));

        PosOrderRequest req = new PosOrderRequest(
                10L, 42L, "A-101", "TERM-1", "Club Cafe",
                UUID.randomUUID().toString(), "Coffee", 10000L, 500L,
                "MONTHLY_MAINTENANCE", "OFFLINE_QR", null,
                "MANA-POS-QR:42:1000000001:deadbeefcafe"
        );

        assertThrows(UnauthorizedActionException.class, () -> service.authorizeOrder(req));
    }

    @Test
    void sportsVendorService_locksSlot_usesServerPrice_setsPending_andChecksQrToken() {
        SportsVendorServiceImpl service = new SportsVendorServiceImpl(
                sportsVenueRepo, sportsCourtRepo, sportsSlotRepo, sportsBookingRepo,
                sportsCoachRepo, sportsBatchRepo, sportsOfficialRepo);

        SportsVenue venue = SportsVenue.builder().id(5L).name("Arena").build();
        SportsCourt court = SportsCourt.builder().id(9L).venue(venue).baseHourlyPrice(new BigDecimal("1000.00")).build();
        SportsCourtSlot availableSlot = SportsCourtSlot.builder()
                .id(10L).court(court).slotDate(LocalDate.now().plusDays(1))
                .startTime("18:00").endTime("19:00").status("AVAILABLE")
                .price(new BigDecimal("1000.00")).residentPrice(new BigDecimal("850.00")).build();

        when(sportsCourtRepo.findById(9L)).thenReturn(Optional.of(court));
        when(sportsSlotRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(availableSlot));
        when(sportsSlotRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(sportsBookingRepo.save(any())).thenAnswer(inv -> {
            SportsVendorBooking b = inv.getArgument(0);
            b.setId(99L);
            return b;
        });

        CreateBookingRequest req = new CreateBookingRequest();
        req.setCourtId(9L);
        req.setSlotId(10L);
        req.setBookingDate(LocalDate.now().plusDays(1));
        req.setStartTime("18:00");
        req.setEndTime("19:00");
        req.setTotalAmount(new BigDecimal("1.00")); // client tries to tamper price to Rs 1

        BookingResponse resp = service.reserveSlot(50L, req);

        verify(sportsSlotRepo).findByIdForUpdate(10L);
        assertEquals(new BigDecimal("850.00"), resp.getTotalAmount());
        assertEquals("PENDING", resp.getPaymentStatus());
        assertEquals("PENDING_PAYMENT", resp.getBookingStatus());
        assertThrows(IllegalArgumentException.class, () -> service.reserveSlot(null, req));

        // Double-booking an already BOOKED slot fails
        availableSlot.setStatus("BOOKED");
        assertThrows(IllegalStateException.class, () -> service.reserveSlot(51L, req));

        // Check-in rejects forged QR token
        SportsVendorBooking savedBooking = SportsVendorBooking.builder()
                .id(99L).bookingStatus("CONFIRMED").qrCodeToken("QR-REAL1234").build();
        when(sportsBookingRepo.findById(99L)).thenReturn(Optional.of(savedBooking));
        assertThrows(IllegalArgumentException.class, () -> service.checkInResident(99L, "QR-WRONG", 1L));
    }

    @Test
    void sportsVendorAndHealthControllers_rejectAnonymousInsteadOfFallingBackToUser1() {
        SportsVendorController sportsCtrl = new SportsVendorController(
                mock(SportsVendorService.class), mock(LoggedInUserService.class));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> sportsCtrl.reserveSlot(new CreateBookingRequest(), null));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> sportsCtrl.checkInResident(1L, "QR-123", null));

        HealthDirectoryApiController healthCtrl = new HealthDirectoryApiController(mock(HealthDomainService.class));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> healthCtrl.getUpcomingCamps(null, 2L));
    }

    @Test
    void marketOrderService_overridesClientUnitPriceWithListingPriceAndStartsPending() {
        MarketOrder orderEntity = MarketOrder.builder().build();
        assertEquals(MarketOrder.PaymentStatus.PENDING, orderEntity.getPaymentStatus());

        MarketOrderService service = new MarketOrderService(
                marketOrderRepo, marketOrderItemRepo, marketListingRepo, userRepo,
                handoverSecurityService, inventoryEngine, settlementService,
                mock(com.manacommunity.api.marketplace.service.MarketCouponService.class));

        Community c1 = community(1L);
        AppUser buyer = appUser(10L, c1);
        AppUser seller = appUser(20L, c1);
        MarketListing listing = MarketListing.builder()
                .id(100L).title("Bicycle").category("SPORT").price(new BigDecimal("2500.00"))
                .seller(seller).community(c1).availableQuantity(3).build();

        when(userRepo.findById(20L)).thenReturn(Optional.of(seller));
        when(marketListingRepo.findById(100L)).thenReturn(Optional.of(listing));
        when(marketOrderRepo.save(any())).thenAnswer(inv -> {
            MarketOrder o = inv.getArgument(0);
            if (o.getId() == null) o.setId(500L);
            return o;
        });
        when(marketOrderItemRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        MarketOrderRequest req = MarketOrderRequest.builder()
                .sellerId(20L)
                .totalAmount(new BigDecimal("1.00"))
                .paymentMethod(MarketOrder.PaymentMethod.UPI)
                .items(List.of(MarketOrderRequest.OrderItemRequest.builder()
                        .listingId(100L).quantity(2).unitPrice(new BigDecimal("1.00")).build()))
                .build();

        MarketOrderResponse resp = service.createOrder(req, buyer, c1);

        assertEquals(new BigDecimal("5000.00"), resp.getTotalAmount());
        assertEquals(MarketOrder.PaymentStatus.PENDING, resp.getPaymentStatus());
        assertEquals(MarketOrder.OrderStatus.PENDING, resp.getStatus());
    }

    @Test
    void marketOrderController_blocksThirdPartyFromViewingOtherUsersOrder() {
        MarketOrderService orderService = mock(MarketOrderService.class);
        MarketHandoverSecurityService handover = mock(MarketHandoverSecurityService.class);
        LoggedInUserService loggedInUser = mock(LoggedInUserService.class);
        MarketOrderController controller = new MarketOrderController(orderService, handover, loggedInUser);

        UserPrincipal intruder = principal(999L, 2L, "USER");
        AppUser intruderUser = appUser(999L, community(2L));
        when(loggedInUser.resolve(intruder)).thenReturn(intruderUser);
        when(orderService.getById(500L)).thenReturn(
                MarketOrderResponse.builder().id(500L).buyerId(10L).sellerId(20L).communityId(1L).build());

        assertThrows(AccessDeniedException.class, () -> controller.getById(500L, intruder));
    }

    @Test
    @SuppressWarnings("unchecked")
    void unifiedPaymentOrderController_replacesClientAmountWithAuthoritativeServerAmount() {
        UnifiedPaymentOrderService orderService = mock(UnifiedPaymentOrderService.class);
        PaymentOrderRepository repo = mock(PaymentOrderRepository.class);
        com.manacommunity.api.payments.service.PayablePricing pricing =
                mock(com.manacommunity.api.payments.service.PayablePricing.class);
        ObjectProvider<CashfreePaymentService> cfProvider = mock(ObjectProvider.class);
        ObjectProvider<RazorpayPaymentService> rpProvider = mock(ObjectProvider.class);
        when(pricing.supports(PaymentReferenceType.FOOD_ORDER)).thenReturn(true);
        when(pricing.priceForPayer(PaymentReferenceType.FOOD_ORDER, 77L, 1L, 10L)).thenReturn(new BigDecimal("1999.00"));

        when(orderService.createOrder(any())).thenAnswer(inv -> {
            CreatePaymentOrderRequest r = inv.getArgument(0);
            PaymentOrder po = new PaymentOrder();
            po.setId(88L);
            po.setCommunityId(r.getCommunityId());
            po.setAmount(r.getAmount());
            po.setCurrency("INR");
            po.setGateway(PaymentGateway.MANA_PAY);
            po.setStatus(PaymentOrderStatus.INITIATED);
            return po;
        });

        UnifiedPaymentOrderController controller = new UnifiedPaymentOrderController(
                orderService, repo, cfProvider, rpProvider, pricing,
                mock(com.manacommunity.api.user.repository.AppUserRepository.class));

        CreatePaymentOrderRequest req = CreatePaymentOrderRequest.builder()
                .communityId(1L)
                .idempotencyKey("idem-1")
                .gateway(PaymentGateway.MANA_PAY)
                .referenceType(PaymentReferenceType.FOOD_ORDER)
                .referenceId(77L)
                .amount(new BigDecimal("1.00"))
                .build();

        var response = controller.createOrder(req, principal(10L, 1L, "USER"));
        assertEquals(new BigDecimal("1999.00"), response.getBody().getAmount());

        ArgumentCaptor<CreatePaymentOrderRequest> captor = ArgumentCaptor.forClass(CreatePaymentOrderRequest.class);
        verify(orderService).createOrder(captor.capture());
        assertEquals(new BigDecimal("1999.00"), captor.getValue().getAmount());
    }

    @Test
    void hrPayrollController_enforcesManagerAccessForPayrollOperations() {
        HrPayrollService payrollService = mock(HrPayrollService.class);
        HrEmployeeService employeeService = mock(HrEmployeeService.class);
        LoggedInUserService loggedInUser = mock(LoggedInUserService.class);
        HrPayrollController controller = new HrPayrollController(payrollService, employeeService, loggedInUser,
                mock(com.manacommunity.api.hrm.service.HrPayrollDocumentService.class),
                mock(com.manacommunity.api.hrm.service.HrStatutoryProfileService.class));

        UserPrincipal p = principal(10L, 1L, "USER");
        AppUser caller = appUser(10L, community(1L));
        when(loggedInUser.resolve(p)).thenReturn(caller);
        doThrow(new AccessDeniedException("HR access required"))
                .when(employeeService).verifyHrAccess(5L, 10L);

        assertThrows(AccessDeniedException.class, () -> controller.processRun(5L, 1L, p));
    }

    @Test
    void gateHardwareAndOpenPlayAndMerchandise_enforceTenantLocksAndPositiveQuantities() {
        CrossSocietyTenantGuard guard = mock(CrossSocietyTenantGuard.class);
        doThrow(new AccessDeniedException("Cross-tenant access denied"))
                .when(guard).assertMatchesActiveTenant(99L);

        GateHardwareController gateCtrl = new GateHardwareController(
                mock(GateHardwareDispatcher.class), mock(GateEventRepository.class),
                mock(RfidTagMappingRepository.class), guard);
        assertThrows(AccessDeniedException.class, () -> gateCtrl.listRfidTags(99L));

        OpenPlayService openPlay = new OpenPlayService(openPlaySessionRepo, openPlayParticipantRepo);
        OpenPlaySession fullSession = new OpenPlaySession();
        fullSession.setId(5L);
        fullSession.setCommunityId(1L);
        fullSession.setStatus("OPEN");
        fullSession.setMaxPlayers(4);
        when(openPlaySessionRepo.findByIdForUpdate(5L)).thenReturn(Optional.of(fullSession));
        when(openPlayParticipantRepo.countBySessionIdAndStatus(5L, OpenPlayService.STATUS_JOINED)).thenReturn(4);
        assertThrows(IllegalStateException.class, () -> openPlay.join(1L, 5L, 77L));

        MerchandiseService merchService = new MerchandiseService(merchItemRepo, merchOrderRepo);
        assertThrows(IllegalArgumentException.class, () -> merchService.placeOrder(1L, 10L, 1L, -5));
    }
}
