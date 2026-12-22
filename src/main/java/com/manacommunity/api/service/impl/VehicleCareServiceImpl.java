package com.manacommunity.api.service.impl;

import com.manacommunity.api.dto.*;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.service.VehicleCareService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class VehicleCareServiceImpl implements VehicleCareService {

    private final VehicleProfileRepository vehicleProfileRepo;
    private final VehicleServiceCatalogRepository catalogRepo;
    private final VehicleServiceAddonRepository addonRepo;
    private final VehicleServiceSlotRepository slotRepo;
    private final VehicleCareBookingRepository bookingRepo;
    private final VehicleBookingAddonRepository bookingAddonRepo;
    private final VehicleCarePlanCatalogRepository planCatalogRepo;
    private final VehicleCarePlanRepository planRepo;
    private final AppUserRepository appUserRepo;
    private final com.manacommunity.api.serviceplatform.repository.ServiceProviderRepository serviceProviderRepo;
    private final VehicleCareLifecycle lifecycle;

    // ── Vehicles ─────────────────────────────────────────────────

    @Override
    public List<VehicleProfileResponse> getVehicles(AppUser user) {
        return vehicleProfileRepo.findByOwnerOrderByIsDefaultDescCreatedAtAsc(user)
                .stream().map(this::toVehicleResponse).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public VehicleProfileResponse createVehicle(AppUser user, CreateVehicleProfileRequest req) {
        if (req.isSetAsDefault()) {
            vehicleProfileRepo.clearDefaultForOwner(user);
        }
        VehicleProfile vehicle = VehicleProfile.builder()
                .owner(user)
                .communityId(user.getCommunity().getId())
                .nickname(req.getNickname())
                .vehicleType(req.getVehicleType())
                .make(req.getMake())
                .model(req.getModel())
                .color(req.getColor())
                .plateNumber(req.getPlateNumber().toUpperCase())
                .isDefault(req.isSetAsDefault())
                .build();
        return toVehicleResponse(vehicleProfileRepo.save(vehicle));
    }

    @Override
    @Transactional
    public VehicleProfileResponse updateVehicle(AppUser user, Long vehicleId, CreateVehicleProfileRequest req) {
        VehicleProfile vehicle = vehicleProfileRepo.findByIdAndOwner(vehicleId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found"));
        if (req.isSetAsDefault()) {
            vehicleProfileRepo.clearDefaultForOwner(user);
            vehicle.setDefault(true);
        }
        vehicle.setNickname(req.getNickname());
        vehicle.setVehicleType(req.getVehicleType());
        vehicle.setMake(req.getMake());
        vehicle.setModel(req.getModel());
        vehicle.setColor(req.getColor());
        vehicle.setPlateNumber(req.getPlateNumber().toUpperCase());
        return toVehicleResponse(vehicleProfileRepo.save(vehicle));
    }

    @Override
    @Transactional
    public void deleteVehicle(AppUser user, Long vehicleId) {
        VehicleProfile vehicle = vehicleProfileRepo.findByIdAndOwner(vehicleId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found"));
        boolean hasBookings = bookingRepo.findByResidentOrderByCreatedAtDesc(user, PageRequest.of(0, 50))
                .getContent().stream().anyMatch(b -> b.getVehicle() != null && b.getVehicle().getId().equals(vehicleId));
        if (hasBookings) {
            throw new IllegalStateException("Cannot delete vehicle with linked service bookings.");
        }
        vehicleProfileRepo.delete(vehicle);
    }

    @Override
    @Transactional
    public VehicleProfileResponse setDefaultVehicle(AppUser user, Long vehicleId) {
        VehicleProfile vehicle = vehicleProfileRepo.findByIdAndOwner(vehicleId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found"));
        vehicleProfileRepo.clearDefaultForOwner(user);
        vehicle.setDefault(true);
        return toVehicleResponse(vehicleProfileRepo.save(vehicle));
    }

    // ── Catalog ──────────────────────────────────────────────────

    @Override
    public List<VehicleServiceCatalogResponse> getCatalog() {
        return catalogRepo.findByIsActiveTrueOrderBySortOrderAsc()
                .stream().map(svc -> {
                    List<VehicleServiceAddonResponse> addons = addonRepo
                            .findByServiceAndIsActiveTrueOrderByPriceAsc(svc)
                            .stream().map(this::toAddonResponse).collect(Collectors.toList());
                    return toCatalogResponse(svc, addons);
                }).collect(Collectors.toList());
    }

    @Override
    public List<VehicleServiceAddonResponse> getAddons(Long serviceId) {
        VehicleServiceCatalog svc = catalogRepo.findById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found"));
        return addonRepo.findByServiceAndIsActiveTrueOrderByPriceAsc(svc)
                .stream().map(this::toAddonResponse).collect(Collectors.toList());
    }

    // ── Slots ────────────────────────────────────────────────────

    @Override
    @Transactional
    public List<VehicleServiceSlotResponse> getAvailableSlots(AppUser user, LocalDate from, LocalDate to) {
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : 1L;
        LocalDate effectiveFrom = from != null ? from : LocalDate.now();
        LocalDate effectiveTo = to != null ? to : effectiveFrom.plusDays(7);
        if (effectiveTo.isBefore(effectiveFrom)) {
            effectiveTo = effectiveFrom.plusDays(7);
        }

        List<VehicleServiceSlot> slots = slotRepo.findByCommunityIdAndSlotDateBetweenOrderBySlotDateAscStartTimeAsc(
                communityId, effectiveFrom, effectiveTo);

        if (slots.isEmpty()) {
            // Auto-generate standard operational slots (8 AM to 6 PM) for the requested range if none exist
            LocalDate cur = effectiveFrom;
            java.time.LocalTime[] startTimes = {
                    java.time.LocalTime.of(8, 0), java.time.LocalTime.of(9, 0),
                    java.time.LocalTime.of(10, 0), java.time.LocalTime.of(11, 0),
                    java.time.LocalTime.of(14, 0), java.time.LocalTime.of(15, 0),
                    java.time.LocalTime.of(16, 0), java.time.LocalTime.of(17, 0)
            };
            while (!cur.isAfter(effectiveTo)) {
                for (java.time.LocalTime st : startTimes) {
                    VehicleServiceSlot s = VehicleServiceSlot.builder()
                            .communityId(communityId)
                            .slotDate(cur)
                            .startTime(st)
                            .endTime(st.plusHours(1))
                            .totalCapacity(3)
                            .bookedCount(0)
                            .build();
                    slotRepo.save(s);
                    slots.add(s);
                }
                cur = cur.plusDays(1);
            }
        }

        return slots.stream().map(this::toSlotResponse).collect(Collectors.toList());
    }

    // ── Bookings ─────────────────────────────────────────────────

    @Override
    @Transactional
    public VehicleCareBookingResponse createBooking(AppUser user, CreateVehicleCareBookingRequest req) {
        if (user.getCommunity() == null) {
            throw new IllegalArgumentException("Your account is not linked to a society");
        }
        Long communityId = user.getCommunity().getId();
        VehicleProfile vehicle = vehicleProfileRepo.findByIdAndOwner(req.getVehicleId(), user)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found"));
        VehicleServiceCatalog service = catalogRepo.findById(req.getServiceId())
                .filter(VehicleServiceCatalog::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found"));
        if (!servesVehicle(service.getVehicleTypes(), vehicle.getVehicleType())) {
            throw new IllegalArgumentException(service.getName() + " is not offered for this vehicle");
        }
        VehicleServiceSlot slot = slotRepo.findByIdForUpdate(req.getSlotId())
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found"));
        if (!communityId.equals(slot.getCommunityId())) {
            throw new IllegalArgumentException("Selected slot belongs to a different community");
        }
        if (slot.getSlotDate().isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("That slot has already passed");
        }
        if (slot.getBookedCount() >= slot.getTotalCapacity()) {
            throw new IllegalStateException("Slot is fully booked");
        }

        // A plan wash covers the service itself; add-ons are always paid for.
        VehicleCarePlan plan = null;
        if (req.getPlanId() != null) {
            plan = planRepo.findByIdAndResident(req.getPlanId(), user)
                    .orElseThrow(() -> new ResourceNotFoundException("Plan not found"));
            if (!"ACTIVE".equals(plan.getStatus())) {
                throw new IllegalStateException("That plan is not active");
            }
            if (plan.getVehicle() == null || !plan.getVehicle().getId().equals(vehicle.getId())) {
                throw new IllegalArgumentException("That plan is for a different vehicle");
            }
            if (plan.getEndDate() != null && slot.getSlotDate().isAfter(plan.getEndDate())) {
                throw new IllegalArgumentException("The plan ends before that day");
            }
            if (plan.getCreditsUsed() >= plan.getCreditsTotal()) {
                throw new IllegalStateException("No washes left on that plan this month");
            }
            if (!service.isPlanEligible()) {
                throw new IllegalArgumentException(service.getName() + " is not covered by a wash plan");
            }
            plan.setCreditsUsed(plan.getCreditsUsed() + 1);
            planRepo.save(plan);
        }

        List<VehicleServiceAddon> addons = new ArrayList<>();
        BigDecimal addonTotal = BigDecimal.ZERO;
        if (req.getAddonIds() != null) {
            for (Long addonId : new LinkedHashSet<>(req.getAddonIds())) {
                VehicleServiceAddon addon = addonRepo.findById(addonId)
                        .filter(a -> a.getService() != null && a.getService().getId().equals(service.getId()) && a.isActive())
                        .orElseThrow(() -> new IllegalArgumentException("That add-on is not available for " + service.getName()));
                addons.add(addon);
                addonTotal = addonTotal.add(addon.getPrice());
            }
        }

        slot.setBookedCount(slot.getBookedCount() + 1);
        slotRepo.save(slot);

        BigDecimal base = plan != null ? BigDecimal.ZERO : service.getCommunityPrice();
        BigDecimal total = base.add(addonTotal);
        VehicleCareBooking booking = VehicleCareBooking.builder()
                .bookingNumber(generateBookingNumber())
                .resident(user)
                .communityId(communityId)
                .vehicle(vehicle)
                .service(service)
                .slot(slot)
                .plan(plan)
                // Nothing to pay (a plan wash with no add-ons): confirmed straight away.
                .status(total.signum() > 0 ? "PENDING_PAYMENT" : "CONFIRMED")
                .baseAmount(base)
                .addonAmount(addonTotal)
                .totalAmount(total)
                .locationNotes(req.getLocationNotes())
                .build();
        booking = bookingRepo.save(booking);
        for (VehicleServiceAddon addon : addons) {
            bookingAddonRepo.save(VehicleBookingAddon.builder().booking(booking).addon(addon).price(addon.getPrice()).build());
        }
        return toBookingResponse(booking);
    }

    @Override
    public Page<VehicleCareBookingResponse> getMyBookings(AppUser user, String filter, int page, int size) {
        return bookingRepo.findByResidentOrderByCreatedAtDesc(user, PageRequest.of(page, size))
                .map(this::toBookingResponse);
    }

    @Override
    public VehicleCareBookingResponse getBooking(AppUser user, Long bookingId) {
        VehicleCareBooking booking = bookingRepo.findByIdAndResident(bookingId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        return toBookingResponse(booking);
    }

    @Override
    @Transactional
    public void cancelBooking(AppUser user, Long bookingId) {
        VehicleCareBooking booking = bookingRepo.findByIdAndResident(bookingId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        List<String> cancellable = Arrays.asList("PENDING_PAYMENT", "CONFIRMED", "ASSIGNED");
        if (!cancellable.contains(booking.getStatus())) {
            throw new IllegalStateException("Booking cannot be cancelled in status: " + booking.getStatus());
        }
        boolean paid = !"PENDING_PAYMENT".equals(booking.getStatus());
        booking.setStatus("CANCELLED");
        lifecycle.releaseHolds(booking);
        bookingRepo.save(booking);
        // Cancelled before the visit: the full amount goes back.
        if (paid) lifecycle.refund(booking);
    }

    @Override
    @Transactional
    public VehicleCareBookingResponse submitReview(AppUser user, Long bookingId, SubmitVehicleReviewRequest req) {
        VehicleCareBooking booking = bookingRepo.findByIdAndResident(bookingId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        if (!"COMPLETED".equals(booking.getStatus())) {
            throw new IllegalStateException("Can only review completed bookings");
        }
        booking.setRating(req.getRating());
        booking.setReviewText(req.getReviewText());
        return toBookingResponse(bookingRepo.save(booking));
    }

    // ── Plans ────────────────────────────────────────────────────

    @Override
    public List<VehicleCarePlanCatalogResponse> getPlanCatalog() {
        return planCatalogRepo.findByIsActiveTrueOrderBySortOrderAsc()
                .stream().map(this::toPlanCatalogResponse).collect(Collectors.toList());
    }

    @Override
    public List<VehicleCarePlanResponse> getMyPlans(AppUser user) {
        return planRepo.findByResidentOrderByCreatedAtDesc(user)
                .stream().map(this::toPlanResponse).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public VehicleCarePlanResponse subscribePlan(AppUser user, SubscribeVehiclePlanRequest req) {
        if (user.getCommunity() == null) {
            throw new IllegalArgumentException("Your account is not linked to a society");
        }
        VehicleCarePlanCatalog catalog = planCatalogRepo.findById(req.getPlanCatalogId())
                .filter(VehicleCarePlanCatalog::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found"));
        VehicleProfile vehicle = vehicleProfileRepo.findByIdAndOwner(req.getVehicleId(), user)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found"));
        if (!servesVehicle(catalog.getVehicleTypes(), vehicle.getVehicleType())) {
            throw new IllegalArgumentException(catalog.getName() + " is not offered for this vehicle");
        }
        if (!planRepo.findByVehicleAndStatusIn(vehicle, List.of("ACTIVE", "PAUSED", "PENDING_PAYMENT")).isEmpty()) {
            throw new IllegalStateException("This vehicle already has a wash plan");
        }
        // The plan starts when it is paid for (payments API, VEHICLE_CARE_PLAN).
        LocalDate today = LocalDate.now();
        VehicleCarePlan plan = VehicleCarePlan.builder()
                .resident(user)
                .communityId(user.getCommunity().getId())
                .planCatalog(catalog)
                .vehicle(vehicle)
                .status("PENDING_PAYMENT")
                .creditsTotal(catalog.getWashesPerMonth())
                .creditsUsed(0)
                .startDate(today)
                .endDate(today.plusMonths(1))
                .build();
        return toPlanResponse(planRepo.save(plan));
    }

    @Override
    @Transactional
    public VehicleCarePlanResponse updatePlanStatus(AppUser user, Long planId, String newStatus) {
        String target = newStatus == null ? "" : newStatus.toUpperCase();
        VehicleCarePlan plan = planRepo.findByIdAndResident(planId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found"));
        String current = plan.getStatus();
        boolean allowed = switch (target) {
            case "PAUSED" -> "ACTIVE".equals(current);
            case "ACTIVE" -> "PAUSED".equals(current);
            case "CANCELLED" -> List.of("ACTIVE", "PAUSED", "PENDING_PAYMENT").contains(current);
            default -> false;
        };
        if (!allowed) {
            throw new IllegalArgumentException("A " + current.toLowerCase() + " plan cannot be set to " + target.toLowerCase());
        }
        plan.setStatus(target);
        return toPlanResponse(planRepo.save(plan));
    }

    // ── Vendor jobs ──────────────────────────────────────────────

    @Override
    public List<VehicleCareBookingResponse> getMyJobs(AppUser technician, String filter) {
        if ("open".equalsIgnoreCase(filter)) {
            Set<Long> served = servedCommunities(technician);
            if (served.isEmpty()) return List.of();
            return bookingRepo.findOpenJobs(served).stream().map(this::toBookingResponse).collect(Collectors.toList());
        }
        List<String> statuses = "history".equalsIgnoreCase(filter)
                ? Arrays.asList("COMPLETED", "CANCELLED", "NO_SHOW")
                : Arrays.asList("ASSIGNED", "EN_ROUTE", "ARRIVED", "IN_PROGRESS");
        return bookingRepo.findJobsForTechnician(technician, statuses)
                .stream().map(this::toBookingResponse).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public VehicleCareBookingResponse acceptJob(AppUser technician, Long bookingId) {
        VehicleCareBooking booking = bookingRepo.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        if (!servedCommunities(technician).contains(booking.getCommunityId())) {
            throw new AccessDeniedException("You don't serve this society");
        }
        if (bookingRepo.claimOpenJob(bookingId, technician) == 0) {
            throw new IllegalStateException("Someone else has taken this job, or it is not ready yet");
        }
        return toBookingResponse(bookingRepo.findById(bookingId).orElseThrow());
    }

    /** Where a job can go next. CONFIRMED gives the job back to the open queue. */
    private static final Map<String, Set<String>> NEXT_STATUS = Map.of(
            "ASSIGNED", Set.of("EN_ROUTE", "ARRIVED", "IN_PROGRESS", "CONFIRMED"),
            "EN_ROUTE", Set.of("ARRIVED", "IN_PROGRESS", "CONFIRMED"),
            "ARRIVED", Set.of("IN_PROGRESS", "NO_SHOW"),
            "IN_PROGRESS", Set.of("COMPLETED"));

    @Override
    @Transactional
    public VehicleCareBookingResponse updateJobStatus(AppUser technician, Long bookingId, String newStatus) {
        String target = newStatus == null ? "" : newStatus.toUpperCase();
        VehicleCareBooking booking = bookingRepo.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        boolean assignedToMe = booking.getTechnician() != null && booking.getTechnician().getId().equals(technician.getId());
        boolean societyAdmin = isSocietyAdmin(technician) && technician.getCommunity() != null
                && booking.getCommunityId().equals(technician.getCommunity().getId());
        if (!assignedToMe && !societyAdmin) {
            throw new AccessDeniedException("Only the technician on this job can update it");
        }
        if (!NEXT_STATUS.getOrDefault(booking.getStatus(), Set.of()).contains(target)) {
            throw new IllegalArgumentException("A job that is " + booking.getStatus().toLowerCase().replace('_', ' ')
                    + " cannot move to " + target.toLowerCase().replace('_', ' '));
        }
        if ("CONFIRMED".equals(target)) {
            booking.setTechnician(null);
        }
        booking.setStatus(target);
        return toBookingResponse(bookingRepo.save(booking));
    }

    // ── Payment & Admin ──────────────────────────────────────────

    @Override
    @Transactional
    public VehicleCareBookingResponse assignTechnician(AppUser admin, Long bookingId, Long technicianId) {
        VehicleCareBooking booking = bookingRepo.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        boolean superAdmin = hasAnyRole(admin, Set.of("SUPER_ADMIN"));
        if (!superAdmin && (admin.getCommunity() == null || !booking.getCommunityId().equals(admin.getCommunity().getId()))) {
            throw new AccessDeniedException("That booking is in another society");
        }
        if (!List.of("CONFIRMED", "ASSIGNED").contains(booking.getStatus())) {
            throw new IllegalStateException("Only a paid booking that hasn't started can be assigned");
        }
        AppUser tech = appUserRepo.findById(technicianId)
                .orElseThrow(() -> new ResourceNotFoundException("Technician not found"));
        if (!hasAnyRole(tech, TECHNICIAN_ROLES) || !servedCommunities(tech).contains(booking.getCommunityId())) {
            throw new IllegalArgumentException("That person is not a vehicle-care technician for this society");
        }
        booking.setTechnician(tech);
        booking.setStatus("ASSIGNED");
        return toBookingResponse(bookingRepo.save(booking));
    }

    // ── Who serves where ─────────────────────────────────────────

    static final Set<String> TECHNICIAN_ROLES = Set.of("TECHNICIAN", "VENDOR");

    /**
     * The societies a vehicle-care technician works in: their own society, and every society
     * where they are a verified service provider. Empty for anyone else.
     */
    Set<Long> servedCommunities(AppUser user) {
        Set<Long> ids = new LinkedHashSet<>();
        if (user.getCommunity() != null && (hasAnyRole(user, TECHNICIAN_ROLES) || isSocietyAdmin(user))) {
            ids.add(user.getCommunity().getId());
        }
        if (user.getId() != null && hasAnyRole(user, TECHNICIAN_ROLES)) {
            serviceProviderRepo.findAllByUserId(user.getId()).stream()
                    .filter(sp -> sp.getVerificationStatus() == com.manacommunity.api.serviceplatform.entity.enums.VerificationStatus.VERIFIED)
                    .filter(sp -> sp.getCommunity() != null)
                    .forEach(sp -> ids.add(sp.getCommunity().getId()));
        }
        return ids;
    }

    private static boolean isSocietyAdmin(AppUser user) {
        return hasAnyRole(user, Set.of("ADMIN", "COMMUNITY_ADMIN", "SUPER_ADMIN", "FACILITY_MANAGER", "ESTATE_MANAGER"));
    }

    private static boolean hasAnyRole(AppUser user, Set<String> roles) {
        if (user == null) return false;
        if (roles.stream().anyMatch(user::hasRole)) return true;
        return user.effectiveUserRoles() != null && user.effectiveUserRoles().stream()
                .anyMatch(r -> r.getName() != null && roles.contains(r.getName().toUpperCase()));
    }

    private static boolean servesVehicle(String vehicleTypes, String vehicleType) {
        if (vehicleTypes == null || vehicleTypes.isBlank() || vehicleType == null) return true;
        return Arrays.stream(vehicleTypes.split(",")).map(String::trim).anyMatch(t -> t.equalsIgnoreCase(vehicleType));
    }

    @Override
    public Page<VehicleCareBookingResponse> getCommunityBookings(Long communityId, String status, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size);
        List<String> statuses;
        if (status != null && !status.trim().isEmpty() && !"ALL".equalsIgnoreCase(status)) {
            statuses = Collections.singletonList(status.toUpperCase());
        } else {
            statuses = Arrays.asList("PENDING_PAYMENT", "CONFIRMED", "ASSIGNED", "EN_ROUTE", "ARRIVED", "IN_PROGRESS", "COMPLETED", "CANCELLED", "NO_SHOW");
        }
        return bookingRepo.findByCommunityAndStatuses(communityId, statuses, pageable)
                .map(this::toBookingResponse);
    }

    // ── Mapping helpers ──────────────────────────────────────────

    private VehicleProfileResponse toVehicleResponse(VehicleProfile v) {
        return VehicleProfileResponse.builder()
                .id(v.getId())
                .nickname(v.getNickname())
                .vehicleType(v.getVehicleType())
                .make(v.getMake())
                .model(v.getModel())
                .color(v.getColor())
                .plateNumber(v.getPlateNumber())
                .isDefault(v.isDefault())
                .createdAt(v.getCreatedAt())
                .build();
    }

    private VehicleServiceCatalogResponse toCatalogResponse(VehicleServiceCatalog s, List<VehicleServiceAddonResponse> addons) {
        return VehicleServiceCatalogResponse.builder()
                .id(s.getId())
                .name(s.getName())
                .description(s.getDescription())
                .vehicleTypes(s.getVehicleTypes() != null
                        ? Arrays.asList(s.getVehicleTypes().split(",")) : Collections.emptyList())
                .durationMinutes(s.getDurationMinutes())
                .basePrice(s.getBasePrice())
                .communityPrice(s.getCommunityPrice())
                .isPopular(s.isPopular())
                .planEligible(s.isPlanEligible())
                .gradientStart(s.getGradientStart())
                .gradientEnd(s.getGradientEnd())
                .addons(addons)
                .build();
    }

    private VehicleServiceAddonResponse toAddonResponse(VehicleServiceAddon a) {
        return VehicleServiceAddonResponse.builder()
                .id(a.getId()).name(a.getName()).price(a.getPrice()).build();
    }

    private VehicleServiceSlotResponse toSlotResponse(VehicleServiceSlot s) {
        int remaining = s.getTotalCapacity() - s.getBookedCount();
        return VehicleServiceSlotResponse.builder()
                .id(s.getId())
                .slotDate(s.getSlotDate())
                .startTime(s.getStartTime())
                .endTime(s.getEndTime())
                .totalCapacity(s.getTotalCapacity())
                .bookedCount(s.getBookedCount())
                .remaining(remaining)
                .available(remaining > 0)
                .build();
    }

    private VehicleCareBookingResponse toBookingResponse(VehicleCareBooking b) {
        VehicleProfile v = b.getVehicle();
        VehicleServiceCatalog svc = b.getService();
        VehicleServiceSlot slot = b.getSlot();
        List<VehicleBookingAddon> bAddons = bookingAddonRepo.findByBooking(b);
        List<VehicleServiceAddonResponse> addonResp = bAddons.stream()
                .map(ba -> toAddonResponse(ba.getAddon())).collect(Collectors.toList());
        List<String> addonNames = addonResp.stream()
                .map(VehicleServiceAddonResponse::getName).collect(Collectors.toList());

        LocalDate slotDate = slot != null ? slot.getSlotDate() : null;
        LocalTime startTime = slot != null ? slot.getStartTime() : null;
        LocalTime endTime = slot != null ? slot.getEndTime() : null;

        boolean canCancel = Arrays.asList("PENDING_PAYMENT", "CONFIRMED", "ASSIGNED").contains(b.getStatus());
        boolean canRate = "COMPLETED".equals(b.getStatus()) && b.getRating() == null;

        return VehicleCareBookingResponse.builder()
                .id(b.getId())
                .bookingNumber(b.getBookingNumber())
                .status(b.getStatus())
                .vehicleId(v != null ? v.getId() : null)
                .vehicleNickname(v != null ? v.getNickname() : null)
                .vehicleType(v != null ? v.getVehicleType() : null)
                .vehiclePlate(v != null ? v.getPlateNumber() : null)
                .vehicleDisplay(v != null ? (v.getMake() + " " + v.getModel()) : null)
                .serviceId(svc != null ? svc.getId() : null)
                .serviceName(svc != null ? svc.getName() : null)
                .durationMinutes(svc != null && svc.getDurationMinutes() != null ? svc.getDurationMinutes() : 0)
                .slotId(slot != null ? slot.getId() : null)
                .scheduledDate(slotDate)
                .scheduledStart(startTime)
                .scheduledEnd(endTime)
                .technicianId(b.getTechnician() != null ? b.getTechnician().getId() : null)
                .technicianName(b.getTechnician() != null ? b.getTechnician().getFullName() : null)
                .baseAmount(b.getBaseAmount())
                .addonAmount(b.getAddonAmount())
                .totalAmount(b.getTotalAmount())
                .amountDue("PENDING_PAYMENT".equals(b.getStatus()) ? b.getTotalAmount() : BigDecimal.ZERO)
                .planId(b.getPlan() != null ? b.getPlan().getId() : null)
                .addons(addonResp)
                .locationNotes(b.getLocationNotes())
                .etaMinutes(b.getEtaMinutes())
                .rating(b.getRating())
                .reviewText(b.getReviewText())
                .createdAt(b.getCreatedAt())
                // Mobile UI compatibility helpers
                .date(slotDate != null ? slotDate.toString() : "")
                .startTime(startTime != null ? startTime.toString() : "")
                .endTime(endTime != null ? endTime.toString() : "")
                .location(b.getLocationNotes() != null ? b.getLocationNotes() : "")
                .quotedPrice(b.getTotalAmount())
                .paidAmount(b.getPaymentOrderId() != null ? b.getTotalAmount() : BigDecimal.ZERO)
                .addonNames(addonNames)
                .canCancel(canCancel)
                .canRate(canRate)
                .build();
    }

    private VehicleCarePlanCatalogResponse toPlanCatalogResponse(VehicleCarePlanCatalog p) {
        int savings = 0;
        if (p.getOriginalPrice() != null && p.getOriginalPrice().compareTo(BigDecimal.ZERO) > 0 && p.getPrice() != null) {
            savings = p.getOriginalPrice().subtract(p.getPrice())
                    .multiply(BigDecimal.valueOf(100))
                    .divide(p.getOriginalPrice(), 0, java.math.RoundingMode.HALF_UP).intValue();
        }
        return VehicleCarePlanCatalogResponse.builder()
                .id(p.getId())
                .name(p.getName())
                .description(p.getDescription())
                .frequencyLabel(p.getFrequencyLabel())
                .washesPerMonth(p.getWashesPerMonth())
                .price(p.getPrice())
                .originalPrice(p.getOriginalPrice())
                .vehicleTypes(p.getVehicleTypes() != null
                        ? Arrays.asList(p.getVehicleTypes().split(",")) : Collections.emptyList())
                .creditsPerCycle(p.getWashesPerMonth())
                .savingsPercent(Math.max(savings, 0))
                .frequency(p.getFrequencyLabel() != null ? p.getFrequencyLabel() : "Monthly")
                .emoji("🚗")
                .popular(p.getSortOrder() == 1)
                .build();
    }

    private VehicleCarePlanResponse toPlanResponse(VehicleCarePlan p) {
        String planName = p.getPlanCatalog() != null ? p.getPlanCatalog().getName() : "Wash Plan";
        String freq = p.getPlanCatalog() != null ? p.getPlanCatalog().getFrequencyLabel() : "Monthly";
        String vNick = p.getVehicle() != null ? p.getVehicle().getNickname() : "";
        String vPlate = p.getVehicle() != null ? p.getVehicle().getPlateNumber() : "";
        String vDisplay = p.getVehicle() != null ? (p.getVehicle().getMake() + " " + p.getVehicle().getModel()) : "";

        return VehicleCarePlanResponse.builder()
                .id(p.getId())
                .planName(planName)
                .vehicleId(p.getVehicle() != null ? p.getVehicle().getId() : null)
                .price(p.getPlanCatalog() != null ? p.getPlanCatalog().getPrice() : null)
                .frequencyLabel(freq)
                .vehicleNickname(vNick)
                .vehiclePlate(vPlate)
                .status(p.getStatus())
                .creditsTotal(p.getCreditsTotal())
                .creditsUsed(p.getCreditsUsed())
                .creditsRemaining(p.getCreditsTotal() - p.getCreditsUsed())
                .startDate(p.getStartDate())
                .endDate(p.getEndDate())
                .name(planName)
                .vehicleDisplay(vDisplay)
                .nextRenewalDate(p.getEndDate() != null ? p.getEndDate().toString() : "")
                .frequency(freq)
                .build();
    }

    private String generateBookingNumber() {
        return "VC-" + DateTimeFormatter.ofPattern("yyyyMMdd").format(LocalDate.now())
                + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }
}
