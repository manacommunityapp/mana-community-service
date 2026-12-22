package com.manacommunity.api.vehiclecare;

import com.manacommunity.api.dto.CreateVehicleCareBookingRequest;
import com.manacommunity.api.dto.SubscribeVehiclePlanRequest;
import com.manacommunity.api.dto.VehicleCareBookingResponse;
import com.manacommunity.api.model.*;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.service.impl.VehicleCareLifecycle;
import com.manacommunity.api.service.impl.VehicleCareServiceImpl;
import com.manacommunity.api.serviceplatform.entity.ServiceProvider;
import com.manacommunity.api.serviceplatform.entity.enums.VerificationStatus;
import com.manacommunity.api.serviceplatform.repository.ServiceProviderRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Vehicle care (Washcaro): paying, plan washes, the open job queue and who may change a job. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VehicleCareFlowTest {

    private static final long SOCIETY = 10L;

    @Mock VehicleProfileRepository vehicles;
    @Mock VehicleServiceCatalogRepository catalog;
    @Mock VehicleServiceAddonRepository addons;
    @Mock VehicleServiceSlotRepository slots;
    @Mock VehicleCareBookingRepository bookings;
    @Mock VehicleBookingAddonRepository bookingAddons;
    @Mock VehicleCarePlanCatalogRepository planCatalog;
    @Mock VehicleCarePlanRepository plans;
    @Mock AppUserRepository users;
    @Mock ServiceProviderRepository providers;
    @Mock UnifiedPaymentOrderService paymentOrders;
    @Mock ObjectProvider<UnifiedPaymentOrderService> paymentOrdersProvider;

    private VehicleCareServiceImpl service;
    private VehicleCareLifecycle lifecycle;

    private final com.manacommunity.api.model.Community society = com.manacommunity.api.model.Community.builder().id(SOCIETY).build();
    private final AppUser resident = AppUser.builder().id(1L).role("RESIDENT").community(society).build();
    private final VehicleProfile car = VehicleProfile.builder().id(5L).owner(resident).vehicleType("CAR").make("Maruti").model("Swift").build();
    private final VehicleServiceCatalog exteriorWash = VehicleServiceCatalog.builder().id(20L).name("Express Exterior Wash").durationMinutes(30)
            .vehicleTypes("CAR,BIKE,SUV").communityPrice(new BigDecimal("249")).isActive(true).planEligible(true).build();
    private final VehicleServiceCatalog ceramic = VehicleServiceCatalog.builder().id(21L).name("Ceramic Coating").durationMinutes(240)
            .vehicleTypes("CAR,SUV").communityPrice(new BigDecimal("3499")).isActive(true).build();
    private final VehicleServiceAddon tyreShine = VehicleServiceAddon.builder().id(30L).service(exteriorWash)
            .name("Tyre shine").price(new BigDecimal("99")).isActive(true).build();
    private VehicleServiceSlot slot;

    @BeforeEach
    void setUp() {
        when(paymentOrdersProvider.getIfAvailable()).thenReturn(paymentOrders);
        lifecycle = new VehicleCareLifecycle(bookings, plans, slots, paymentOrdersProvider);
        service = new VehicleCareServiceImpl(vehicles, catalog, addons, slots, bookings, bookingAddons,
                planCatalog, plans, users, providers, lifecycle);
        slot = VehicleServiceSlot.builder().id(40L).communityId(SOCIETY).slotDate(LocalDate.now().plusDays(1))
                .startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(10, 0)).totalCapacity(3).bookedCount(0).build();
        when(vehicles.findByIdAndOwner(5L, resident)).thenReturn(Optional.of(car));
        when(catalog.findById(20L)).thenReturn(Optional.of(exteriorWash));
        when(catalog.findById(21L)).thenReturn(Optional.of(ceramic));
        when(slots.findByIdForUpdate(40L)).thenReturn(Optional.of(slot));
        when(addons.findById(30L)).thenReturn(Optional.of(tyreShine));
        when(bookings.save(any(VehicleCareBooking.class))).thenAnswer(inv -> inv.getArgument(0));
        when(plans.save(any(VehicleCarePlan.class))).thenAnswer(inv -> inv.getArgument(0));
        when(bookingAddons.findByBooking(any())).thenReturn(List.of());
    }

    private CreateVehicleCareBookingRequest request(Long serviceId, Long planId, List<Long> addonIds) {
        CreateVehicleCareBookingRequest req = new CreateVehicleCareBookingRequest();
        req.setVehicleId(5L);
        req.setServiceId(serviceId);
        req.setSlotId(40L);
        req.setPlanId(planId);
        req.setAddonIds(addonIds);
        return req;
    }

    private VehicleCarePlan activePlan(int used) {
        VehicleCarePlan plan = VehicleCarePlan.builder().id(60L).resident(resident).communityId(SOCIETY).vehicle(car)
                .status("ACTIVE").creditsTotal(8).creditsUsed(used)
                .startDate(LocalDate.now()).endDate(LocalDate.now().plusMonths(1)).build();
        when(plans.findByIdAndResident(60L, resident)).thenReturn(Optional.of(plan));
        return plan;
    }

    // ── Booking and paying ──────────────────────────────────────────────────

    @Test
    void aBookingWaitsForPaymentAndHoldsItsSlot() {
        VehicleCareBookingResponse res = service.createBooking(resident, request(20L, null, List.of(30L)));

        assertThat(res.getStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(res.getTotalAmount()).isEqualByComparingTo("348");
        assertThat(res.getAmountDue()).isEqualByComparingTo("348");
        assertThat(res.getPaidAmount()).isEqualByComparingTo("0");
        assertThat(slot.getBookedCount()).isEqualTo(1);
    }

    @Test
    void aPlanWashWithNoAddOnsIsConfirmedAtOnceAndUsesAWash() {
        VehicleCarePlan plan = activePlan(2);

        VehicleCareBookingResponse res = service.createBooking(resident, request(20L, 60L, null));

        assertThat(res.getStatus()).isEqualTo("CONFIRMED");
        assertThat(res.getAmountDue()).isEqualByComparingTo("0");
        assertThat(res.getPlanId()).isEqualTo(60L);
        assertThat(plan.getCreditsUsed()).isEqualTo(3);
    }

    @Test
    void aPlanWashStillChargesForAddOns() {
        activePlan(0);
        VehicleCareBookingResponse res = service.createBooking(resident, request(20L, 60L, List.of(30L)));
        assertThat(res.getStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(res.getTotalAmount()).isEqualByComparingTo("99");
    }

    @Test
    void planWashesAreLimitedToTheirVehicleServiceAndMonth() {
        VehicleCarePlan plan = activePlan(8);
        assertThatThrownBy(() -> service.createBooking(resident, request(20L, 60L, null)))
                .hasMessageContaining("No washes left");

        plan.setCreditsUsed(0);
        assertThatThrownBy(() -> service.createBooking(resident, request(21L, 60L, null)))
                .hasMessageContaining("not covered");

        plan.setVehicle(VehicleProfile.builder().id(6L).build());
        assertThatThrownBy(() -> service.createBooking(resident, request(20L, 60L, null)))
                .hasMessageContaining("different vehicle");
        assertThat(slot.getBookedCount()).isZero();
    }

    @Test
    void addOnsMustBelongToTheChosenService() {
        assertThatThrownBy(() -> service.createBooking(resident, request(21L, null, List.of(30L))))
                .hasMessageContaining("not available");
        assertThat(slot.getBookedCount()).isZero();
    }

    @Test
    void pastSlotsAndFullSlotsAreRefused() {
        slot.setSlotDate(LocalDate.now().minusDays(1));
        assertThatThrownBy(() -> service.createBooking(resident, request(20L, null, null))).hasMessageContaining("passed");
        slot.setSlotDate(LocalDate.now().plusDays(1));
        slot.setBookedCount(3);
        assertThatThrownBy(() -> service.createBooking(resident, request(20L, null, null))).hasMessageContaining("fully booked");
    }

    @Test
    void cancellingAPaidBookingRefundsItAndGivesBackSlotAndWash() {
        VehicleCarePlan plan = activePlan(3);
        slot.setBookedCount(1);
        VehicleCareBooking booking = VehicleCareBooking.builder().id(70L).bookingNumber("VC-1").resident(resident)
                .communityId(SOCIETY).slot(slot).plan(plan).status("CONFIRMED").paymentOrderId("900")
                .baseAmount(BigDecimal.ZERO).totalAmount(new BigDecimal("99")).build();
        when(bookings.findByIdAndResident(70L, resident)).thenReturn(Optional.of(booking));

        service.cancelBooking(resident, 70L);

        assertThat(booking.getStatus()).isEqualTo("CANCELLED");
        assertThat(slot.getBookedCount()).isZero();
        assertThat(plan.getCreditsUsed()).isEqualTo(2);
        verify(paymentOrders).initiateRefund(900L, new BigDecimal("99"));
    }

    // ── Payment arriving ────────────────────────────────────────────────────

    @Test
    void paymentConfirmsTheBooking() {
        VehicleCareBooking booking = VehicleCareBooking.builder().id(70L).bookingNumber("VC-1").slot(slot)
                .status("PENDING_PAYMENT").totalAmount(new BigDecimal("249")).build();
        when(bookings.findById(70L)).thenReturn(Optional.of(booking));

        lifecycle.bookingPaid(70L, 900L, "cf_pay_1");

        assertThat(booking.getStatus()).isEqualTo("CONFIRMED");
        assertThat(booking.getPaymentOrderId()).isEqualTo("900");
    }

    @Test
    void aLatePaymentRevivesTheBookingIfTheSlotIsFreeAndIsRefundedOtherwise() {
        VehicleCareBooking booking = VehicleCareBooking.builder().id(70L).bookingNumber("VC-1").slot(slot)
                .status("PAYMENT_FAILED").totalAmount(new BigDecimal("249")).build();
        when(bookings.findById(70L)).thenReturn(Optional.of(booking));

        lifecycle.bookingPaid(70L, 900L, "cf_pay_1");
        assertThat(booking.getStatus()).isEqualTo("CONFIRMED");
        assertThat(slot.getBookedCount()).isEqualTo(1);

        booking.setStatus("PAYMENT_FAILED");
        slot.setBookedCount(3);
        lifecycle.bookingPaid(70L, 901L, "cf_pay_2");
        assertThat(booking.getStatus()).isEqualTo("CANCELLED");
        verify(paymentOrders).initiateRefund(901L, new BigDecimal("249"));
    }

    @Test
    void unpaidBookingsLapseAndGiveTheirHoldsBack() {
        VehicleCarePlan plan = activePlan(1);
        slot.setBookedCount(1);
        VehicleCareBooking stale = VehicleCareBooking.builder().id(70L).slot(slot).plan(plan).status("PENDING_PAYMENT").build();
        when(bookings.findByStatusAndCreatedAtBefore(eq("PENDING_PAYMENT"), any(LocalDateTime.class))).thenReturn(List.of(stale));
        when(plans.findByStatusAndCreatedAtBefore(eq("PENDING_PAYMENT"), any(LocalDateTime.class))).thenReturn(List.of());

        lifecycle.expireUnpaid();

        assertThat(stale.getStatus()).isEqualTo("PAYMENT_FAILED");
        assertThat(slot.getBookedCount()).isZero();
        assertThat(plan.getCreditsUsed()).isZero();
    }

    // ── Plans ───────────────────────────────────────────────────────────────

    @Test
    void aPlanStartsOnlyWhenPaid() {
        VehicleCarePlanCatalog basic = VehicleCarePlanCatalog.builder().id(80L).name("Basic Plan").washesPerMonth(8)
                .price(new BigDecimal("999")).vehicleTypes("CAR,BIKE,SUV").isActive(true).build();
        when(planCatalog.findById(80L)).thenReturn(Optional.of(basic));
        when(plans.findByVehicleAndStatusIn(eq(car), any())).thenReturn(List.of());
        SubscribeVehiclePlanRequest req = new SubscribeVehiclePlanRequest(80L, 5L, "UPI");

        assertThat(service.subscribePlan(resident, req).getStatus()).isEqualTo("PENDING_PAYMENT");

        VehicleCarePlan pending = VehicleCarePlan.builder().id(61L).resident(resident).status("PENDING_PAYMENT").creditsTotal(8).build();
        when(plans.findByIdAndResident(61L, resident)).thenReturn(Optional.of(pending));
        assertThatThrownBy(() -> service.updatePlanStatus(resident, 61L, "ACTIVE")).isInstanceOf(IllegalArgumentException.class);

        when(plans.findById(61L)).thenReturn(Optional.of(pending));
        lifecycle.planPaid(61L, "cf_pay_3");
        assertThat(pending.getStatus()).isEqualTo("ACTIVE");
        assertThat(pending.getEndDate()).isEqualTo(LocalDate.now().plusMonths(1));
    }

    @Test
    void aVehicleCanHaveOnlyOnePlan() {
        VehicleCarePlanCatalog basic = VehicleCarePlanCatalog.builder().id(80L).name("Basic Plan").washesPerMonth(8)
                .price(new BigDecimal("999")).vehicleTypes("CAR").isActive(true).build();
        when(planCatalog.findById(80L)).thenReturn(Optional.of(basic));
        when(plans.findByVehicleAndStatusIn(eq(car), any())).thenReturn(List.of(VehicleCarePlan.builder().build()));
        assertThatThrownBy(() -> service.subscribePlan(resident, new SubscribeVehiclePlanRequest(80L, 5L, null)))
                .hasMessageContaining("already has");
    }

    // ── Washcaro technicians ────────────────────────────────────────────────

    private AppUser technician(long id, com.manacommunity.api.model.Community community) {
        return AppUser.builder().id(id).role("TECHNICIAN").community(community).build();
    }

    @Test
    void techniciansSeeOpenJobsOnlyInSocietiesTheyServe() {
        AppUser roaming = technician(90L, null);
        assertThat(service.getMyJobs(roaming, "open")).isEmpty();
        verify(bookings, never()).findOpenJobs(any());

        when(providers.findAllByUserId(90L)).thenReturn(List.of(
                ServiceProvider.builder().community(society).verificationStatus(VerificationStatus.VERIFIED).build(),
                ServiceProvider.builder().community(com.manacommunity.api.model.Community.builder().id(77L).build())
                        .verificationStatus(VerificationStatus.PENDING).build()));
        service.getMyJobs(roaming, "open");
        verify(bookings).findOpenJobs(java.util.Set.of(SOCIETY));
    }

    @Test
    void aTechnicianTakesAnOpenJobOnce() {
        AppUser tech = technician(90L, society);
        VehicleCareBooking booking = VehicleCareBooking.builder().id(70L).communityId(SOCIETY).status("CONFIRMED").build();
        when(bookings.findById(70L)).thenReturn(Optional.of(booking));

        when(bookings.claimOpenJob(70L, tech)).thenReturn(1);
        service.acceptJob(tech, 70L);

        when(bookings.claimOpenJob(70L, tech)).thenReturn(0);
        assertThatThrownBy(() -> service.acceptJob(tech, 70L)).isInstanceOf(IllegalStateException.class);

        booking.setCommunityId(77L);
        assertThatThrownBy(() -> service.acceptJob(tech, 70L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void onlyTheAssignedTechnicianMovesAJobAndOnlyForward() {
        AppUser tech = technician(90L, society);
        AppUser other = technician(91L, society);
        VehicleCareBooking booking = VehicleCareBooking.builder().id(70L).communityId(SOCIETY).technician(tech).status("ASSIGNED").build();
        when(bookings.findById(70L)).thenReturn(Optional.of(booking));

        assertThatThrownBy(() -> service.updateJobStatus(other, 70L, "EN_ROUTE")).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.updateJobStatus(tech, 70L, "COMPLETED")).isInstanceOf(IllegalArgumentException.class);

        service.updateJobStatus(tech, 70L, "EN_ROUTE");
        assertThat(booking.getStatus()).isEqualTo("EN_ROUTE");

        // Giving the job back puts it in the open queue again.
        service.updateJobStatus(tech, 70L, "CONFIRMED");
        assertThat(booking.getTechnician()).isNull();
        assertThat(booking.getStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    void anAdminAssignsOnlyPaidBookingsInTheirSocietyToTheirTechnicians() {
        AppUser admin = AppUser.builder().id(2L).role("ADMIN").community(society).build();
        AppUser tech = technician(90L, society);
        AppUser plainResident = AppUser.builder().id(3L).role("RESIDENT").community(society).build();
        VehicleCareBooking booking = VehicleCareBooking.builder().id(70L).communityId(SOCIETY).status("CONFIRMED").build();
        when(bookings.findById(70L)).thenReturn(Optional.of(booking));
        when(users.findById(90L)).thenReturn(Optional.of(tech));
        when(users.findById(3L)).thenReturn(Optional.of(plainResident));

        assertThatThrownBy(() -> service.assignTechnician(admin, 70L, 3L)).isInstanceOf(IllegalArgumentException.class);

        AppUser otherAdmin = AppUser.builder().id(4L).role("ADMIN")
                .community(com.manacommunity.api.model.Community.builder().id(77L).build()).build();
        assertThatThrownBy(() -> service.assignTechnician(otherAdmin, 70L, 90L)).isInstanceOf(AccessDeniedException.class);

        booking.setStatus("PENDING_PAYMENT");
        assertThatThrownBy(() -> service.assignTechnician(admin, 70L, 90L)).isInstanceOf(IllegalStateException.class);

        booking.setStatus("CONFIRMED");
        service.assignTechnician(admin, 70L, 90L);
        assertThat(booking.getTechnician()).isEqualTo(tech);
        assertThat(booking.getStatus()).isEqualTo("ASSIGNED");
    }
}
