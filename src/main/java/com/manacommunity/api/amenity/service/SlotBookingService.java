package com.manacommunity.api.amenity.service;

import com.manacommunity.api.amenity.entity.*;
import com.manacommunity.api.amenity.repository.*;
import com.manacommunity.api.booking.entity.ResourceMaintenance;
import com.manacommunity.api.booking.repository.ResourceMaintenanceRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
public class SlotBookingService {

    private final FacilityRepository facilityRepository;
    private final FacilitySlotRepository slotRepository;
    private final FlatBookingQuotaRepository quotaRepository;
    private final BookingWaitlistRepository waitlistRepository;

    @Autowired(required = false)
    private FacilitySlotReservationRepository reservationRepository;

    @Autowired(required = false)
    private ResourceMaintenanceRepository maintenanceRepository;

    public SlotBookingService(
            FacilityRepository facilityRepository,
            FacilitySlotRepository slotRepository,
            FlatBookingQuotaRepository quotaRepository,
            BookingWaitlistRepository waitlistRepository
    ) {
        this.facilityRepository = facilityRepository;
        this.slotRepository = slotRepository;
        this.quotaRepository = quotaRepository;
        this.waitlistRepository = waitlistRepository;
    }

    public void setReservationRepository(FacilitySlotReservationRepository reservationRepository) {
        this.reservationRepository = reservationRepository;
    }

    public void setMaintenanceRepository(ResourceMaintenanceRepository maintenanceRepository) {
        this.maintenanceRepository = maintenanceRepository;
    }

    @Transactional
    public BookingResult bookSlot(Long slotId, Long residentId, String flatNo) {
        FacilitySlot slot = slotRepository.findByIdWithPessimisticLock(slotId)
                .orElseThrow(() -> new IllegalArgumentException("Slot not found: " + slotId));

        if (!slot.hasAvailableCapacity()) {
            return new BookingResult(false, "Slot is no longer available (status: " + slot.getStatus() + ")", null, slot.getId());
        }

        if (reservationRepository != null
                && reservationRepository.existsBySlotIdAndResidentIdAndStatus(slotId, residentId, "BOOKED")) {
            return new BookingResult(false, "Resident already holds a reservation for this slot", null, slot.getId());
        }

        Facility facility = facilityRepository.findById(slot.getFacilityId())
                .orElseThrow(() -> new IllegalStateException("Facility not found"));

        // Maintenance & cleaning window protection when linked to a canonical resource
        if (facility.getLinkedResourceId() != null && maintenanceRepository != null) {
            LocalDateTime slotStartDt = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());
            LocalDateTime slotEndDt = LocalDateTime.of(slot.getSlotDate(), slot.getEndTime());
            List<ResourceMaintenance> overlapping = maintenanceRepository.findOverlapping(
                    facility.getLinkedResourceId(), slotStartDt, slotEndDt);
            if (!overlapping.isEmpty()) {
                return new BookingResult(false, "Facility is blocked for scheduled maintenance/cleaning during this slot",
                        null, slot.getId());
            }
        }

        QuotaCheckResult quotaCheck = checkAndReserveQuota(facility, slot, flatNo);
        if (!quotaCheck.allowed()) {
            return new BookingResult(false, quotaCheck.reason(), null, slot.getId());
        }

        String bookingRef = "BK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        int nextBookedCount = slot.effectiveBookedCount() + 1;
        int capacity = slot.effectiveCapacity();

        slot.setBookedCount(nextBookedCount);
        if (nextBookedCount >= capacity) {
            slot.setStatus("BOOKED");
        } else {
            slot.setStatus("AVAILABLE");
        }

        // Preserve direct fields for single-capacity / primary holder queries
        if (slot.getBookedByResidentId() == null || capacity == 1) {
            slot.setBookedByResidentId(residentId);
            slot.setBookedByFlatNo(flatNo);
            slot.setBookingReference(bookingRef);
        }
        slotRepository.save(slot);

        if (reservationRepository != null) {
            reservationRepository.save(FacilitySlotReservation.builder()
                    .slotId(slot.getId())
                    .facilityId(slot.getFacilityId())
                    .communityId(slot.getCommunityId())
                    .residentId(residentId)
                    .flatNo(flatNo)
                    .bookingReference(bookingRef)
                    .status("BOOKED")
                    .build());
        }

        log.info("Slot {} booked by resident {} (flat {}) — ref {} ({}/{})",
                slotId, residentId, flatNo, bookingRef, nextBookedCount, capacity);
        return new BookingResult(true, "Booked successfully", bookingRef, slot.getId());
    }

    @Transactional
    public CancelResult cancelBooking(Long slotId, Long residentId) {
        FacilitySlot slot = slotRepository.findByIdWithPessimisticLock(slotId)
                .orElseThrow(() -> new IllegalArgumentException("Slot not found: " + slotId));

        FacilitySlotReservation multiHolder = reservationRepository != null
                ? reservationRepository.findFirstBySlotIdAndResidentIdAndStatus(slotId, residentId, "BOOKED").orElse(null)
                : null;

        boolean singleHolderMatches = residentId != null && residentId.equals(slot.getBookedByResidentId());
        if (multiHolder == null && !"BOOKED".equals(slot.getStatus())) {
            return new CancelResult(false, "Slot is not currently booked", null);
        }
        if (multiHolder == null && !singleHolderMatches) {
            return new CancelResult(false, "Only the booking holder can cancel", null);
        }

        Facility facility = facilityRepository.findById(slot.getFacilityId())
                .orElseThrow(() -> new IllegalStateException("Facility not found"));

        String cancelledFlatNo = multiHolder != null ? multiHolder.getFlatNo() : slot.getBookedByFlatNo();
        String oldRef = multiHolder != null ? multiHolder.getBookingReference() : slot.getBookingReference();

        // Enforce facility cancellation cutoff window & compute penalty fee if late
        BigDecimal penaltyFee = computeCancellationPenalty(facility, slot);

        releaseQuota(facility, slot, cancelledFlatNo);

        if (multiHolder != null) {
            multiHolder.setStatus("CANCELLED");
            multiHolder.setCancelledAt(Instant.now());
            reservationRepository.save(multiHolder);
        }

        int remainingCount = Math.max(0, slot.effectiveBookedCount() - 1);
        slot.setBookedCount(remainingCount);
        if (singleHolderMatches) {
            slot.setBookedByResidentId(null);
            slot.setBookedByFlatNo(null);
            slot.setBookingReference(null);
        }

        // Atomically hold cancelled slot for position #1 on waitlist so no third party snatches it
        List<BookingWaitlist> waiters = waitlistRepository.findBySlotIdAndStatusOrderByPositionAsc(slotId, "WAITING");
        if (!waiters.isEmpty() && remainingCount < slot.effectiveCapacity()) {
            BookingWaitlist next = waiters.get(0);
            Instant now = Instant.now();
            next.setStatus("OFFERED");
            next.setOfferedAt(now);
            next.setOfferExpiresAt(now.plus(Duration.ofMinutes(15)));
            waitlistRepository.save(next);

            if (slot.effectiveCapacity() == 1 || remainingCount == 0) {
                slot.setStatus("HELD");
            } else {
                slot.setStatus("AVAILABLE");
            }
            slotRepository.save(slot);
            log.info("Booking {} cancelled for slot {}; promoted waitlist resident {} (pos {}), penalty={}",
                    oldRef, slotId, next.getResidentId(), next.getPosition(), penaltyFee);
            return new CancelResult(true,
                    "Cancelled and offered slot to waitlist position " + next.getPosition(),
                    oldRef, next.getResidentId(), next.getPosition(), penaltyFee);
        }

        slot.setStatus("AVAILABLE");
        slotRepository.save(slot);

        log.info("Booking {} cancelled for slot {} (remaining={}/{}), penalty={}",
                oldRef, slotId, remainingCount, slot.effectiveCapacity(), penaltyFee);
        return new CancelResult(true, "Cancelled successfully", oldRef, null, null, penaltyFee);
    }

    public List<FacilitySlot> getAvailableSlots(Long facilityId, LocalDate date) {
        List<FacilitySlot> available = slotRepository.findAvailableSlots(facilityId, date);
        if (maintenanceRepository == null) {
            return available;
        }
        Facility facility = facilityRepository.findById(facilityId).orElse(null);
        if (facility == null || facility.getLinkedResourceId() == null) {
            return available;
        }
        List<ResourceMaintenance> maint = maintenanceRepository.findOverlapping(
                facility.getLinkedResourceId(),
                date.atStartOfDay(),
                date.plusDays(1).atStartOfDay());
        if (maint.isEmpty()) {
            return available;
        }
        return available.stream()
                .filter(slot -> {
                    LocalDateTime sStart = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());
                    LocalDateTime sEnd = LocalDateTime.of(slot.getSlotDate(), slot.getEndTime());
                    return maint.stream().noneMatch(m -> sStart.isBefore(m.getEndDate()) && sEnd.isAfter(m.getStartDate()));
                })
                .toList();
    }

    public List<FacilitySlot> getSlotsForDate(Long facilityId, LocalDate date) {
        return slotRepository.findByFacilityIdAndSlotDate(facilityId, date);
    }

    @Transactional
    public List<FacilitySlot> generateSlotsForDate(Long facilityId, LocalDate date) {
        Facility facility = facilityRepository.findById(facilityId)
                .orElseThrow(() -> new IllegalArgumentException("Facility not found"));

        List<FacilitySlot> existing = slotRepository.findByFacilityIdAndSlotDate(facilityId, date);
        if (!existing.isEmpty()) {
            return existing;
        }

        int slotCapacity = (facility.getCapacity() != null && facility.getCapacity() > 0)
                ? facility.getCapacity() : 1;

        List<FacilitySlot> slots = new ArrayList<>();
        LocalTime time = LocalTime.of(facility.getOpenHour(), 0);
        LocalTime close = LocalTime.of(facility.getCloseHour(), 0);

        while (time.plusMinutes(facility.getSlotDurationMinutes()).compareTo(close) <= 0) {
            LocalTime end = time.plusMinutes(facility.getSlotDurationMinutes());
            boolean isPeak = time.getHour() >= facility.getPeakStartHour()
                    && time.getHour() < facility.getPeakEndHour();

            FacilitySlot slot = FacilitySlot.builder()
                    .facilityId(facilityId)
                    .communityId(facility.getCommunityId())
                    .slotDate(date)
                    .startTime(time)
                    .endTime(end)
                    .status("AVAILABLE")
                    .capacity(slotCapacity)
                    .bookedCount(0)
                    .isPeakHour(isPeak)
                    .build();
            slots.add(slot);
            time = end;
        }

        return slotRepository.saveAll(slots);
    }

    private QuotaCheckResult checkAndReserveQuota(Facility facility, FacilitySlot slot, String flatNo) {
        LocalDate weekStart = slot.getSlotDate().with(DayOfWeek.MONDAY);

        // Atomically insert zeroed row if supported by Postgres, preventing first-insert race
        try {
            quotaRepository.insertIfAbsent(facility.getCommunityId(), flatNo, facility.getId(), weekStart);
        } catch (Exception ignored) {
            // H2/Mockito fallback handled below
        }

        FlatBookingQuota quota = quotaRepository.findForUpdate(
                facility.getCommunityId(), flatNo, facility.getId(), weekStart)
                .orElse(null);

        if (quota == null) {
            FlatBookingQuota newQuota = FlatBookingQuota.builder()
                    .communityId(facility.getCommunityId())
                    .flatNo(flatNo)
                    .facilityId(facility.getId())
                    .weekStart(weekStart)
                    .bookingsUsed(0)
                    .activePeakBookings(0)
                    .build();
            try {
                quota = quotaRepository.save(newQuota);
            } catch (DataIntegrityViolationException e) {
                quota = quotaRepository.findForUpdate(
                        facility.getCommunityId(), flatNo, facility.getId(), weekStart)
                        .orElseThrow(() -> e);
            }
        }

        if (quota.getBookingsUsed() >= facility.getMaxBookingsPerFlatPerWeek()) {
            return new QuotaCheckResult(false,
                    "Weekly booking limit reached (" + facility.getMaxBookingsPerFlatPerWeek() + " per week for " + facility.getName() + ")");
        }

        if (slot.getIsPeakHour() && quota.getActivePeakBookings() >= facility.getMaxConcurrentPeakBookings()) {
            return new QuotaCheckResult(false,
                    "Cannot hold more than " + facility.getMaxConcurrentPeakBookings() + " active peak-hour booking(s) for " + facility.getName());
        }

        quota.setBookingsUsed(quota.getBookingsUsed() + 1);
        if (slot.getIsPeakHour()) {
            quota.setActivePeakBookings(quota.getActivePeakBookings() + 1);
        }
        quotaRepository.save(quota);

        return new QuotaCheckResult(true, null);
    }

    private void releaseQuota(Facility facility, FacilitySlot slot, String flatNo) {
        if (flatNo == null || flatNo.isBlank()) {
            return;
        }
        LocalDate weekStart = slot.getSlotDate().with(DayOfWeek.MONDAY);
        // Locked lookup on release prevents concurrent decrement/increment lost updates
        Optional<FlatBookingQuota> lockedQuota = quotaRepository.findForUpdate(
                facility.getCommunityId(), flatNo, facility.getId(), weekStart);
        if (lockedQuota.isEmpty()) {
            lockedQuota = quotaRepository.findByCommunityIdAndFlatNoAndFacilityIdAndWeekStart(
                    facility.getCommunityId(), flatNo, facility.getId(), weekStart);
        }
        lockedQuota.ifPresent(quota -> {
            quota.setBookingsUsed(Math.max(0, quota.getBookingsUsed() - 1));
            if (slot.getIsPeakHour()) {
                quota.setActivePeakBookings(Math.max(0, quota.getActivePeakBookings() - 1));
            }
            quotaRepository.save(quota);
        });
    }

    private BigDecimal computeCancellationPenalty(Facility facility, FacilitySlot slot) {
        int cutoffHours = facility.getCancellationCutoffHours() != null ? facility.getCancellationCutoffHours() : 0;
        if (cutoffHours <= 0 || facility.getHourlyRate() == null || facility.getHourlyRate().compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        LocalDateTime slotStart = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());
        LocalDateTime cutoffDeadline = slotStart.minusHours(cutoffHours);
        if (LocalDateTime.now().isAfter(cutoffDeadline)) {
            int mins = facility.getSlotDurationMinutes() != null ? facility.getSlotDurationMinutes() : 60;
            BigDecimal slotFee = facility.getHourlyRate()
                    .multiply(BigDecimal.valueOf(mins))
                    .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
            return slotFee.multiply(new BigDecimal("0.25")).setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO;
    }

    public record BookingResult(boolean success, String message, String bookingReference, Long slotId) {}

    public record CancelResult(
            boolean success,
            String message,
            String cancelledReference,
            Long promotedWaitlistResidentId,
            Integer promotedWaitlistPosition,
            BigDecimal cancellationPenaltyFee
    ) {
        public CancelResult(boolean success, String message, String cancelledReference) {
            this(success, message, cancelledReference, null, null, BigDecimal.ZERO);
        }

        public CancelResult(boolean success, String message, String cancelledReference,
                            Long promotedWaitlistResidentId, Integer promotedWaitlistPosition) {
            this(success, message, cancelledReference, promotedWaitlistResidentId, promotedWaitlistPosition, BigDecimal.ZERO);
        }
    }

    private record QuotaCheckResult(boolean allowed, String reason) {}
}
