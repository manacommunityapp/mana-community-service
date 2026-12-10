package com.manacommunity.api.booking;

import com.manacommunity.api.amenity.controller.AmenityBookingController;
import com.manacommunity.api.amenity.entity.Facility;
import com.manacommunity.api.amenity.entity.FacilitySlot;
import com.manacommunity.api.amenity.entity.FacilitySlotReservation;
import com.manacommunity.api.amenity.entity.FlatBookingQuota;
import com.manacommunity.api.amenity.repository.BookingWaitlistRepository;
import com.manacommunity.api.amenity.repository.FacilityRepository;
import com.manacommunity.api.amenity.repository.FacilitySlotRepository;
import com.manacommunity.api.amenity.repository.FacilitySlotReservationRepository;
import com.manacommunity.api.amenity.repository.FlatBookingQuotaRepository;
import com.manacommunity.api.amenity.service.SlotBookingService;
import com.manacommunity.api.amenity.service.WaitlistPromotionService;
import com.manacommunity.api.booking.dto.MaintenanceRequest;
import com.manacommunity.api.booking.dto.ResourceBookingRequest;
import com.manacommunity.api.booking.dto.ResourceBookingResponse;
import com.manacommunity.api.booking.entity.BookingAuditLog;
import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.entity.ResourceMaintenance;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.booking.entity.enums.PaymentStatus;
import com.manacommunity.api.booking.entity.enums.ResourceStatus;
import com.manacommunity.api.booking.repository.*;
import com.manacommunity.api.booking.service.MaintenanceService;
import com.manacommunity.api.booking.service.ResourceBookingService;
import com.manacommunity.api.booking.service.WaitlistService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.dto.CreatePaymentOrderRequest;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.rbac.service.CrossSocietyTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingEngineHardeningTest {

    // Amenity mocks
    @Mock private FacilityRepository facilityRepo;
    @Mock private FacilitySlotRepository slotRepo;
    @Mock private FlatBookingQuotaRepository quotaRepo;
    @Mock private BookingWaitlistRepository amenityWaitlistRepo;
    @Mock private FacilitySlotReservationRepository slotResRepo;

    // Resource booking mocks
    @Mock private ResourceBookingRepository resourceBookingRepo;
    @Mock private ResourceRepository resourceRepo;
    @Mock private BookingEquipmentRepository equipmentRepo;
    @Mock private com.manacommunity.api.booking.repository.ResourceWaitlistRepository resourceWaitlistRepo;
    @Mock private BusinessRuleRepository ruleRepo;
    @Mock private PricingRuleRepository pricingRepo;
    @Mock private ApprovalWorkflowRepository workflowRepo;
    @Mock private BookingApprovalRepository approvalRepo;
    @Mock private CouponRepository couponRepo;
    @Mock private ResourceHolidayRepository holidayRepo;
    @Mock private ResourceScheduleRepository scheduleRepo;
    @Mock private UnifiedPaymentOrderService paymentOrderService;
    @Mock private ResourceMaintenanceRepository maintenanceRepo;
    @Mock private BookingAuditLogRepository auditLogRepo;
    @Mock private WaitlistService bookingWaitlistService;
    @Mock private CrossSocietyTenantGuard tenantGuard;

    private SlotBookingService slotBookingService;
    private WaitlistPromotionService waitlistPromotionService;
    private ResourceBookingService resourceBookingService;
    private MaintenanceService maintenanceService;
    private AmenityBookingController amenityController;

    private Community community;
    private AppUser resident;
    private AppUser admin;

    @BeforeEach
    void setUp() {
        slotBookingService = new SlotBookingService(facilityRepo, slotRepo, quotaRepo, amenityWaitlistRepo);
        slotBookingService.setReservationRepository(slotResRepo);
        slotBookingService.setMaintenanceRepository(maintenanceRepo);

        waitlistPromotionService = new WaitlistPromotionService(amenityWaitlistRepo, slotRepo, slotBookingService);

        resourceBookingService = new ResourceBookingService(
                resourceBookingRepo, resourceRepo, equipmentRepo, resourceWaitlistRepo,
                ruleRepo, pricingRepo, workflowRepo, approvalRepo, couponRepo,
                holidayRepo, scheduleRepo, paymentOrderService, maintenanceRepo
        );
        resourceBookingService.setBookingAuditLogRepo(auditLogRepo);
        resourceBookingService.setWaitlistService(bookingWaitlistService);

        maintenanceService = new MaintenanceService(maintenanceRepo, resourceRepo);
        amenityController = new AmenityBookingController(
                facilityRepo, slotBookingService, waitlistPromotionService, tenantGuard, slotRepo);

        community = Community.builder().id(101L).name("Palm Meadows").organizationId(1L).build();
        resident = AppUser.builder().id(42L).fullName("Ananya").email("a@test.com").role("USER").flatNo("A-101").community(community).build();
        admin = AppUser.builder().id(1L).fullName("Admin").email("admin@test.com").role("ADMIN").community(community).build();
    }

    @Test
    void testMultiCapacityFourCourtsSupportsFourBookingsBeforeFull() {
        Facility fourCourts = Facility.builder()
                .id(10L).communityId(101L).facilityCode("BADMINTON").name("Badminton Courts")
                .facilityType("SPORTS").capacity(4).slotDurationMinutes(60).openHour(6).closeHour(8)
                .maxBookingsPerFlatPerWeek(5).maxConcurrentPeakBookings(2).active(true).build();

        when(facilityRepo.findById(10L)).thenReturn(Optional.of(fourCourts));
        when(slotRepo.findByFacilityIdAndSlotDate(eq(10L), any())).thenReturn(List.of());
        when(slotRepo.saveAll(anyList())).thenAnswer(inv -> {
            List<FacilitySlot> list = inv.getArgument(0);
            long id = 100L;
            for (FacilitySlot s : list) s.setId(id++);
            return list;
        });

        List<FacilitySlot> generated = slotBookingService.generateSlotsForDate(10L, LocalDate.of(2026, 12, 10));
        assertFalse(generated.isEmpty());
        FacilitySlot slot = generated.get(0);
        assertEquals(4, slot.getCapacity());
        assertEquals(0, slot.getBookedCount());

        Map<String, FlatBookingQuota> quotas = new ConcurrentHashMap<>();
        when(slotRepo.findByIdWithPessimisticLock(slot.getId())).thenReturn(Optional.of(slot));
        when(quotaRepo.findForUpdate(eq(101L), anyString(), eq(10L), any()))
                .thenAnswer(inv -> Optional.ofNullable(quotas.get(inv.getArgument(1))));
        when(quotaRepo.save(any(FlatBookingQuota.class))).thenAnswer(inv -> {
            FlatBookingQuota q = inv.getArgument(0);
            quotas.put(q.getFlatNo(), q);
            return q;
        });
        Set<Long> bookedResidents = new HashSet<>();
        when(slotResRepo.existsBySlotIdAndResidentIdAndStatus(eq(slot.getId()), anyLong(), eq("BOOKED")))
                .thenAnswer(inv -> bookedResidents.contains(inv.getArgument(1)));
        when(slotResRepo.save(any(FacilitySlotReservation.class))).thenAnswer(inv -> {
            FacilitySlotReservation r = inv.getArgument(0);
            bookedResidents.add(r.getResidentId());
            return r;
        });

        // 4 different residents book the 4 courts
        for (long rId = 1; rId <= 4; rId++) {
            var res = slotBookingService.bookSlot(slot.getId(), rId, "A-" + rId);
            assertTrue(res.success(), "Booking " + rId + " of 4 should succeed");
        }
        assertEquals(4, slot.getBookedCount());
        assertEquals("BOOKED", slot.getStatus());

        // 5th contender fails because capacity 4/4 is reached
        var fifth = slotBookingService.bookSlot(slot.getId(), 5L, "A-5");
        assertFalse(fifth.success());
        verify(quotaRepo, atLeast(4)).findForUpdate(eq(101L), anyString(), eq(10L), any());
    }

    @Test
    void testMaintenanceWindowBlocksAmenitySlotAndLockedReleaseRunsOnCancel() {
        Facility linkedFacility = Facility.builder()
                .id(20L).communityId(101L).linkedResourceId(99L).name("Tennis Court 1")
                .maxBookingsPerFlatPerWeek(3).maxConcurrentPeakBookings(1)
                .cancellationCutoffHours(4).hourlyRate(new BigDecimal("400.00")).slotDurationMinutes(60).build();
        FacilitySlot slot = FacilitySlot.builder()
                .id(200L).facilityId(20L).communityId(101L)
                .slotDate(LocalDate.now().plusDays(1)).startTime(LocalTime.of(10, 0)).endTime(LocalTime.of(11, 0))
                .status("AVAILABLE").capacity(1).bookedCount(0).isPeakHour(false).build();

        when(slotRepo.findByIdWithPessimisticLock(200L)).thenReturn(Optional.of(slot));
        when(facilityRepo.findById(20L)).thenReturn(Optional.of(linkedFacility));
        when(maintenanceRepo.findOverlapping(eq(99L), any(), any()))
                .thenReturn(List.of(ResourceMaintenance.builder().id(1L).build()));

        var blocked = slotBookingService.bookSlot(200L, 42L, "A-101");
        assertFalse(blocked.success());
        assertTrue(blocked.message().toLowerCase().contains("maintenance"));

        // Now verify locked release + cutoff penalty on a soon-to-start booked slot
        FacilitySlot imminentBooked = FacilitySlot.builder()
                .id(201L).facilityId(20L).communityId(101L)
                .slotDate(LocalDate.now()).startTime(LocalTime.now().plusMinutes(30)).endTime(LocalTime.now().plusMinutes(90))
                .status("BOOKED").bookedCount(1).capacity(1).bookedByResidentId(42L).bookedByFlatNo("A-101")
                .bookingReference("BK-1234").isPeakHour(false).build();
        FlatBookingQuota quota = FlatBookingQuota.builder()
                .communityId(101L).flatNo("A-101").facilityId(20L).bookingsUsed(2).activePeakBookings(0).build();

        when(slotRepo.findByIdWithPessimisticLock(201L)).thenReturn(Optional.of(imminentBooked));
        when(quotaRepo.findForUpdate(eq(101L), eq("A-101"), eq(20L), any())).thenReturn(Optional.of(quota));
        when(amenityWaitlistRepo.findBySlotIdAndStatusOrderByPositionAsc(201L, "WAITING")).thenReturn(List.of());

        var cancelled = slotBookingService.cancelBooking(201L, 42L);
        assertTrue(cancelled.success());
        assertEquals(1, quota.getBookingsUsed());
        verify(quotaRepo).findForUpdate(eq(101L), eq("A-101"), eq(20L), any());
    }

    @Test
    void testResourceLockCleaningBufferAndRecurringSeriesExpansion() {
        Resource court = Resource.builder()
                .id(77L).name("Clubhouse Hall").status(ResourceStatus.ACTIVE)
                .capacity(100).maxCapacity(1).cleaningTimeMinutes(30)
                .recurringBookingAllowed(true).paymentRequired(true).community(community).build();

        when(resourceRepo.findById(77L)).thenReturn(Optional.of(court));
        when(resourceRepo.findByIdWithPessimisticLock(77L)).thenReturn(Optional.of(court));
        when(ruleRepo.findByResourceIdAndIsActiveTrue(77L)).thenReturn(List.of());
        when(bookingRepoConflictingStub()).thenReturn(List.of());
        when(holidayRepo.existsByResourceIdAndHolidayDate(eq(77L), any())).thenReturn(false);
        when(maintenanceRepo.findOverlapping(eq(77L), any(), any())).thenReturn(List.of());
        when(pricingRepo.findByResourceIdAndIsActiveTrueOrderByPricingTypeAsc(77L)).thenReturn(List.of());
        when(workflowRepo.findByResourceIdAndIsActiveTrueOrderByStepOrderAsc(77L)).thenReturn(List.of());
        when(equipmentRepo.findByBookingId(any())).thenReturn(List.of());

        AtomicLong idSeq = new AtomicLong(500L);
        when(resourceBookingRepo.save(any(ResourceBooking.class))).thenAnswer(inv -> {
            ResourceBooking b = inv.getArgument(0);
            if (b.getId() == null) b.setId(idSeq.getAndIncrement());
            return b;
        });

        ResourceBookingRequest recurringReq = new ResourceBookingRequest();
        recurringReq.setResourceId(77L);
        recurringReq.setBookingDate("2026-12-15");
        recurringReq.setStartTime("10:00");
        recurringReq.setEndTime("11:00");
        recurringReq.setNumberOfGuests(50);
        recurringReq.setIsRecurring(true);
        recurringReq.setRecurringPattern("WEEKLY");
        recurringReq.setRecurrenceCount(3);

        List<ResourceBookingResponse> series = resourceBookingService.createRecurringBookings(recurringReq, resident, community);
        assertEquals(3, series.size());
        assertEquals("2026-12-15", series.get(0).getBookingDate());
        assertEquals("2026-12-22", series.get(1).getBookingDate());
        assertEquals("2026-12-29", series.get(2).getBookingDate());
        assertEquals(series.get(0).getId(), series.get(1).getParentBookingId());
        assertEquals(series.get(0).getId(), series.get(2).getParentBookingId());
        assertNotNull(series.get(0).getHoldExpiresAt());

        // Verify resource was locked and cleaning time buffer (+30 mins -> 11:30) was applied in conflict lookup
        verify(resourceRepo).findByIdWithPessimisticLock(77L);
        verify(resourceBookingRepo).findConflicting(
                77L, LocalDate.of(2026, 12, 15), LocalTime.of(10, 0), LocalTime.of(11, 30));
    }

    private List<ResourceBooking> bookingRepoConflictingStub() {
        return resourceBookingRepo.findConflicting(anyLong(), any(), any(), any());
    }

    @Test
    void testRecurringMaintenanceExpansionCreatesFutureWindows() {
        Resource resource = Resource.builder().id(88L).name("Pool").community(community).build();
        when(resourceRepo.findById(88L)).thenReturn(Optional.of(resource));
        when(maintenanceRepo.findOverlapping(eq(88L), any(), any())).thenReturn(List.of());
        AtomicLong mSeq = new AtomicLong(1L);
        when(maintenanceRepo.save(any(ResourceMaintenance.class))).thenAnswer(inv -> {
            ResourceMaintenance m = inv.getArgument(0);
            if (m.getId() == null) m.setId(mSeq.getAndIncrement());
            return m;
        });

        MaintenanceRequest req = new MaintenanceRequest();
        req.setResourceId(88L);
        req.setStartDate("2026-12-01T06:00:00");
        req.setEndDate("2026-12-01T08:00:00");
        req.setReason("Weekly Chlorination");
        req.setMaintenanceType("CLEANING");
        req.setIsRecurring(true);
        req.setRecurringPattern("WEEKLY");

        maintenanceService.createMaintenance(req, admin, community);

        // 1 parent + 11 weekly children = 12 total saved maintenance blocks
        verify(maintenanceRepo, times(12)).save(any(ResourceMaintenance.class));
    }

    @Test
    void testStablePaymentIdempotencyHoldExpiryAndLateWebhookAutoRefund() {
        Resource resource = Resource.builder().id(77L).name("Hall").maxCapacity(1).community(community).build();
        ResourceBooking heldBooking = ResourceBooking.builder()
                .id(901L).bookingNumber("BK-901").resource(resource).bookedBy(resident).community(community)
                .bookingDate(LocalDate.of(2026, 12, 20)).startTime(LocalTime.of(18, 0)).endTime(LocalTime.of(20, 0))
                .status(BookingStatus.CONFIRMED).paymentStatus(PaymentStatus.PENDING)
                .totalAmount(new BigDecimal("1000.00")).holdExpiresAt(LocalDateTime.now().minusMinutes(5)).build();

        when(resourceBookingRepo.findById(901L)).thenReturn(Optional.of(heldBooking));
        when(resourceBookingRepo.save(any(ResourceBooking.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentOrderService.createOrder(any())).thenReturn(PaymentOrder.builder().id(5001L).status(PaymentOrderStatus.INITIATED).build());

        // 1. Payment initiation uses deterministic idempotency key (no timestamp churn)
        resourceBookingService.initiateBookingPayment(901L, new BigDecimal("1000.00"), 101L, 42L, PaymentGateway.RAZORPAY);
        ArgumentCaptor<CreatePaymentOrderRequest> orderCap = ArgumentCaptor.forClass(CreatePaymentOrderRequest.class);
        verify(paymentOrderService).createOrder(orderCap.capture());
        assertEquals("AMENITY-BOOKING-901", orderCap.getValue().getIdempotencyKey());

        // 2. Scheduled hold expiry sweeps abandoned checkout and logs audit
        when(resourceBookingRepo.findExpiredUnpaidHolds(any())).thenReturn(List.of(heldBooking));
        int expiredCount = resourceBookingService.expireUnpaidHolds();
        assertEquals(1, expiredCount);
        assertEquals(BookingStatus.CANCELLED, heldBooking.getStatus());
        assertEquals(PaymentStatus.FAILED, heldBooking.getPaymentStatus());
        assertEquals("PAYMENT_HOLD_EXPIRED", heldBooking.getCancellationReason());

        // 3. Late gateway capture arrives after slot was already taken -> triggers automatic refund!
        when(resourceRepo.findByIdWithPessimisticLock(77L)).thenReturn(Optional.of(resource));
        when(resourceBookingRepo.findConflicting(eq(77L), any(), any(), any()))
                .thenReturn(List.of(ResourceBooking.builder().id(999L).build())); // taken!
        when(paymentOrderService.initiateRefund(5001L, new BigDecimal("1000.00")))
                .thenReturn(PaymentOrder.builder().id(5001L).status(PaymentOrderStatus.REFUND_PENDING).build());

        ResourceBooking afterLateWebhook = resourceBookingService.confirmBookingOnPaymentSuccess(901L, "late-capture");
        assertEquals(PaymentStatus.REFUND_PENDING, afterLateWebhook.getPaymentStatus());
        assertEquals(new BigDecimal("1000.00"), afterLateWebhook.getRefundAmount());
        verify(paymentOrderService).initiateRefund(5001L, new BigDecimal("1000.00"));
        verify(auditLogRepo, atLeast(2)).save(any(BookingAuditLog.class));
    }

    @Test
    void testAdminOverrideRequiresReasonRefundsAndWritesImmutableAuditLog() {
        Resource resource = Resource.builder().id(77L).name("Clubhouse").cancellationHours(48).community(community).build();
        ResourceBooking paidBooking = ResourceBooking.builder()
                .id(800L).bookingNumber("BK-800").resource(resource).bookedBy(resident).community(community)
                .bookingDate(LocalDate.now().plusDays(1)).startTime(LocalTime.of(18, 0)).endTime(LocalTime.of(20, 0))
                .status(BookingStatus.CONFIRMED).paymentStatus(PaymentStatus.PAID)
                .paymentOrderId(7001L).totalAmount(new BigDecimal("2000.00")).build();

        assertThrows(IllegalArgumentException.class,
                () -> resourceBookingService.adminCancelBooking(800L, admin, "   "));

        when(resourceBookingRepo.findById(800L)).thenReturn(Optional.of(paidBooking));
        when(resourceBookingRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(equipmentRepo.findByBookingId(800L)).thenReturn(List.of());
        when(paymentOrderService.initiateRefund(7001L, new BigDecimal("2000.00")))
                .thenReturn(PaymentOrder.builder().id(7001L).status(PaymentOrderStatus.REFUND_PENDING).build());

        ResourceBookingResponse resp = resourceBookingService.adminCancelBooking(800L, admin, "Emergency pipe repair");
        assertEquals("CANCELLED", resp.getStatus());
        assertEquals(BigDecimal.ZERO, resp.getCancellationFee());
        assertEquals(new BigDecimal("2000.00"), resp.getRefundAmount());
        assertEquals("REFUND_PENDING", resp.getPaymentStatus());

        ArgumentCaptor<BookingAuditLog> auditCap = ArgumentCaptor.forClass(BookingAuditLog.class);
        verify(auditLogRepo).save(auditCap.capture());
        assertEquals("ADMIN_CANCEL_OVERRIDE", auditCap.getValue().getAction());
        assertEquals(1L, auditCap.getValue().getActorUserId());
        assertEquals("Emergency pipe repair", auditCap.getValue().getReason());
        assertEquals(7001L, auditCap.getValue().getRefundOrderId());
        assertTrue(auditCap.getValue().getPreviousStateJson().contains("\"status\":\"CONFIRMED\""));
        assertTrue(auditCap.getValue().getNewStateJson().contains("\"status\":\"CANCELLED\""));
    }

    @Test
    void testAmenityControllerBlocksResidentSpoofingAndDerivesPrincipalIdentity() {
        when(slotRepo.findById(55L)).thenReturn(Optional.of(FacilitySlot.builder().id(55L).communityId(101L).build()));
        UserPrincipal residentPrincipal = new UserPrincipal(
                42L, "a@test.com", "pw", List.of(new SimpleGrantedAuthority("ROLE_USER")),
                resident, 101L, 1L, 1001L);

        // Resident tries to book under residentId=999L -> blocked!
        assertThrows(AccessDeniedException.class, () ->
                amenityController.bookSlot(55L, new AmenityBookingController.BookRequest(999L, "A-101"), residentPrincipal));

        // Resident tries to book under another flat "B-999" -> blocked!
        assertThrows(AccessDeniedException.class, () ->
                amenityController.bookSlot(55L, new AmenityBookingController.BookRequest(null, "B-999"), residentPrincipal));
    }
}
