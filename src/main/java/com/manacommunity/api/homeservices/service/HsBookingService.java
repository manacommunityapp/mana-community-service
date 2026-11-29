package com.manacommunity.api.homeservices.service;

import com.manacommunity.api.homeservices.entity.*;
import com.manacommunity.api.homeservices.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class HsBookingService {

    private final HsBookingRepository bookingRepo;
    private final HsWorkerAvailabilityRepository availRepo;

    @Autowired(required = false)
    private HsWorkerRepository workerRepo;

    @Autowired(required = false)
    private HsWorkerSkillRepository skillRepo;

    @Autowired(required = false)
    private SlotContentionPricingService slotPricingService;

    @Transactional
    public HsBooking create(HsBooking booking) {
        return bookingRepo.save(booking);
    }

    public List<HsBooking> myBookings(Long userId) {
        return bookingRepo.findByUserIdOrderByCreatedAtDesc(userId);
    }

    public List<HsBooking> communityPending(Long communityId) {
        return bookingRepo.findByCommunityIdAndStatus(communityId, "PENDING");
    }

    @Transactional
    public HsBooking assignWorker(Long bookingId, Long workerId) {
        HsBooking b = bookingRepo.findById(bookingId)
            .orElseThrow(() -> new IllegalArgumentException("Booking not found"));
        b.setWorkerId(workerId);
        b.setStatus("ASSIGNED");
        b.setUpdatedAt(Instant.now());
        return bookingRepo.save(b);
    }

    @Transactional
    public HsBooking updateStatus(Long bookingId, String status) {
        HsBooking b = bookingRepo.findById(bookingId)
            .orElseThrow(() -> new IllegalArgumentException("Booking not found"));
        b.setStatus(status);
        b.setUpdatedAt(Instant.now());
        return bookingRepo.save(b);
    }

    @Transactional
    public HsBooking cancel(Long bookingId, Long requestingUserId, Long communityId) {
        HsBooking b = bookingRepo.findById(bookingId)
            .orElseThrow(() -> new IllegalArgumentException("Booking not found"));
        if (!b.getCommunityId().equals(communityId)) throw new SecurityException("Community mismatch");
        if (!b.getUserId().equals(requestingUserId)) throw new SecurityException("Not your booking");
        if (List.of("WORK_DONE","COMPLETED").contains(b.getStatus()))
            throw new IllegalStateException("Cannot cancel completed booking");
        b.setStatus("CANCELLED");
        b.setUpdatedAt(Instant.now());
        return bookingRepo.save(b);
    }

    /**
     * Automatically allocates the best-ranked active technician in the community matching the booking category
     * and an open, non-conflicting availability slot.
     */
    @Transactional
    public HsBooking autoAllocateWorker(Long bookingId) {
        HsBooking booking = bookingRepo.findById(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found"));
        if (!"PENDING".equalsIgnoreCase(booking.getStatus())) {
            throw new IllegalStateException("Only PENDING bookings can be auto-allocated");
        }
        LocalDate targetDate = booking.getScheduledAt() != null
                ? booking.getScheduledAt().atZone(ZoneOffset.UTC).toLocalDate()
                : LocalDate.now(ZoneOffset.UTC);
        LocalTime preferredTime = booking.getScheduledAt() != null
                ? booking.getScheduledAt().atZone(ZoneOffset.UTC).toLocalTime()
                : null;
        return allocateBestWorkerAndSlot(booking, targetDate, preferredTime, null);
    }

    /**
     * Creates a home-services appointment and automatically dispatches the top skilled technician
     * whose slot falls within the optional requested window and passes travel-buffer validation.
     */
    @Transactional
    public HsBooking autoBookAppointment(
            Long communityId,
            Long userId,
            String category,
            LocalDate date,
            LocalTime preferredStart,
            LocalTime preferredEnd,
            String flatNumber,
            BigDecimal quotedPrice) {
        LocalDate targetDate = date != null ? date : LocalDate.now(ZoneOffset.UTC);
        Instant scheduledInstant = preferredStart != null
                ? targetDate.atTime(preferredStart).toInstant(ZoneOffset.UTC)
                : targetDate.atStartOfDay().toInstant(ZoneOffset.UTC);
        HsBooking booking = HsBooking.builder()
                .communityId(communityId)
                .userId(userId)
                .category(category)
                .bookingType("SCHEDULED")
                .scheduledAt(scheduledInstant)
                .flatNumber(flatNumber)
                .quotedPrice(quotedPrice)
                .status("PENDING")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        return allocateBestWorkerAndSlot(booking, targetDate, preferredStart, preferredEnd);
    }

    private HsBooking allocateBestWorkerAndSlot(
            HsBooking booking,
            LocalDate targetDate,
            LocalTime preferredStart,
            LocalTime preferredEnd) {
        if (workerRepo == null) {
            throw new IllegalStateException("Technician directory is unavailable for auto-allocation");
        }

        List<HsWorker> communityWorkers = workerRepo.findByCommunityIdAndIsActiveTrue(booking.getCommunityId());
        if (communityWorkers.isEmpty()) {
            throw new IllegalStateException("No active technicians available in community " + booking.getCommunityId());
        }

        Map<Long, Boolean> primarySkillByWorker = new java.util.HashMap<>();
        List<HsWorker> skilledWorkers;
        if (skillRepo != null && booking.getCategory() != null) {
            List<HsWorkerSkill> categorySkills = skillRepo.findByCategory(booking.getCategory());
            for (HsWorkerSkill skill : categorySkills) {
                primarySkillByWorker.merge(skill.getWorkerId(), Boolean.TRUE.equals(skill.getIsPrimary()), Boolean::logicalOr);
            }
            Set<Long> skilledWorkerIds = primarySkillByWorker.keySet();
            skilledWorkers = communityWorkers.stream()
                    .filter(w -> skilledWorkerIds.contains(w.getId()))
                    .collect(Collectors.toList());
        } else {
            skilledWorkers = communityWorkers;
        }

        if (skilledWorkers.isEmpty()) {
            throw new IllegalStateException("No technician skilled in " + booking.getCategory() + " is available in this community");
        }

        skilledWorkers.sort(
                Comparator.comparing((HsWorker w) -> primarySkillByWorker.getOrDefault(w.getId(), false)).reversed()
                        .thenComparing(w -> w.getRating() != null ? w.getRating() : BigDecimal.ZERO, Comparator.reverseOrder())
                        .thenComparing(w -> w.getTotalJobs() != null ? w.getTotalJobs() : 0, Comparator.reverseOrder())
                        .thenComparing(HsWorker::getId));

        Instant now = Instant.now();
        List<HsWorkerAvailability> openSlots = availRepo.findByCommunityIdAndAvailableDateAndIsBookedFalse(
                booking.getCommunityId(), targetDate);

        for (HsWorker candidate : skilledWorkers) {
            List<HsWorkerAvailability> candidateSlots = openSlots.stream()
                    .filter(s -> Objects.equals(s.getWorkerId(), candidate.getId()))
                    .filter(s -> s.getHoldToken() == null || s.getHoldExpiresAt() == null || !s.getHoldExpiresAt().isAfter(now))
                    .filter(s -> preferredStart == null || !s.getSlotStart().isBefore(preferredStart))
                    .filter(s -> preferredEnd == null || !s.getSlotEnd().isAfter(preferredEnd))
                    .filter(s -> slotPricingService == null || slotPricingService.isSlotClearWithTravelBuffer(
                            candidate.getId(), booking.getCommunityId(), s.getAvailableDate(), s.getSlotStart(), s.getSlotEnd()))
                    .sorted(Comparator.comparing(HsWorkerAvailability::getSlotStart))
                    .collect(Collectors.toList());

            if (!candidateSlots.isEmpty()) {
                HsWorkerAvailability chosen = candidateSlots.get(0);
                chosen.setIsBooked(true);
                chosen.setHoldToken(null);
                chosen.setHoldExpiresAt(null);
                availRepo.save(chosen);

                booking.setWorkerId(candidate.getId());
                booking.setStatus("ASSIGNED");
                booking.setScheduledAt(chosen.getAvailableDate().atTime(chosen.getSlotStart()).toInstant(ZoneOffset.UTC));
                booking.setUpdatedAt(Instant.now());
                return bookingRepo.save(booking);
            }
        }

        throw new IllegalStateException("No open technician availability slot found on " + targetDate + " for category " + booking.getCategory());
    }
}
