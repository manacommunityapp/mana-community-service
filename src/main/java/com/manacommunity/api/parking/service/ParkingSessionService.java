package com.manacommunity.api.parking.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.parking.entity.ParkingSession;
import com.manacommunity.api.parking.entity.ParkingSlot;
import com.manacommunity.api.parking.entity.ParkingSlotBooking;
import com.manacommunity.api.parking.repository.ParkingSessionRepository;
import com.manacommunity.api.parking.repository.ParkingSlotBookingRepository;
import com.manacommunity.api.parking.repository.ParkingSlotRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional
public class ParkingSessionService {

    private final ParkingSessionRepository sessionRepo;
    private final ParkingSlotBookingRepository bookingRepo;
    private final ParkingSlotRepository slotRepo;
    private final EntityManager em;
    private final AuditService auditService;

    public ParkingSession checkIn(Long communityId, Long slotId, String vehicleNumber,
                                   ParkingSession.SessionType type, Long authorizedBy) {
        ParkingSlot slot = slotId != null
                ? slotRepo.findById(slotId)
                        .filter(candidate -> candidate.getCommunity() != null && communityId.equals(candidate.getCommunity().getId()))
                        .orElseThrow(() -> new ResourceNotFoundException("ParkingSlot", slotId))
                : null;
        String normalizedVehicle = vehicleNumber == null ? "" : vehicleNumber.toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        if (normalizedVehicle.isEmpty() || normalizedVehicle.length() > 30) {
            throw new InvalidInputException("A valid vehicle number is required");
        }
        // Serialize parking session changes per community so concurrent gate retries cannot create duplicates.
        Community community = lockCommunity(communityId);
        var existing = sessionRepo.findTopByCommunityIdAndVehicleNumberAndExitTimeIsNullOrderByEntryTimeDesc(
                communityId, normalizedVehicle);
        if (existing.isPresent()) {
            ParkingSession active = existing.get();
            Long activeSlot = active.getSlot() == null ? null : active.getSlot().getId();
            if (active.getSessionType() == type && Objects.equals(activeSlot, slotId)) {
                return active;
            }
            throw new InvalidInputException("This vehicle already has an active parking session");
        }
        ParkingSession session = ParkingSession.builder()
                .community(community)
                .slot(slot)
                .vehicleNumber(normalizedVehicle)
                .sessionType(type)
                .authorizedBy(authorizedBy)
                .build();
        ParkingSession saved = sessionRepo.save(session);
        auditService.recordRequired(AuditAction.PARKING_SESSION_CHECKED_IN, AuditModule.PARKING,
                "ParkingSession", String.valueOf(saved.getId()), null, "{\"communityId\":" + communityId + "}");
        return saved;
    }

    public ParkingSession checkOut(Long sessionId, Long communityId) {
        lockCommunity(communityId);
        ParkingSession session = sessionRepo.findById(sessionId)
                .filter(s -> s.getCommunity().getId().equals(communityId))
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        if (session.getExitTime() != null) throw new IllegalStateException("Session already checked out");
        session.setExitTime(Instant.now());
        ParkingSession saved = sessionRepo.save(session);
        auditService.recordRequired(AuditAction.PARKING_SESSION_CHECKED_OUT, AuditModule.PARKING,
                "ParkingSession", String.valueOf(saved.getId()), null, "{\"communityId\":" + communityId + "}");
        return saved;
    }

    private Community lockCommunity(Long communityId) {
        Community community = em.find(Community.class, communityId, LockModeType.PESSIMISTIC_WRITE);
        if (community == null) {
            throw new ResourceNotFoundException("Community", communityId);
        }
        return community;
    }

    public List<ParkingSession> getActiveSessions(Long communityId) {
        return sessionRepo.findByCommunityIdAndExitTimeIsNullOrderByEntryTimeDesc(communityId);
    }

    public long countActiveSessions(Long communityId) {
        return sessionRepo.countByCommunityIdAndExitTimeIsNull(communityId);
    }

    public List<ParkingSession> detectOverstays(Long communityId, int thresholdHours) {
        Instant threshold = Instant.now().minus(thresholdHours, ChronoUnit.HOURS);
        List<ParkingSession> candidates = sessionRepo.findPotentialOverstays(communityId, threshold);
        for (ParkingSession s : candidates) {
            if (!Boolean.TRUE.equals(s.getOverstayFlag())) {
                s.setOverstayFlag(true);
            }
        }
        return sessionRepo.saveAll(candidates);
    }

    public ParkingSlotBooking bookVisitorParking(Long communityId, Long residentId,
                                                  Long slotId, String guestName, String guestVehicle,
                                                  LocalDate date, java.time.LocalTime start, java.time.LocalTime end) {
        ParkingSlot slot = slotRepo.findById(slotId)
                .filter(s -> s.getCommunity().getId().equals(communityId))
                .orElseThrow(() -> new IllegalArgumentException("Slot not found in community"));
        if (slot.getAssignedTo() != null && !slot.getAssignedTo().getId().equals(residentId)) {
            throw new InvalidInputException("Slot " + slot.getSlotNumber() + " is assigned to another resident.");
        }
        Community community = em.getReference(Community.class, communityId);
        ParkingSlotBooking booking = ParkingSlotBooking.builder()
                .community(community)
                .slot(slot)
                .bookedBy(residentId)
                .guestName(guestName)
                .guestVehicle(guestVehicle)
                .bookingDate(date)
                .startTime(start)
                .endTime(end)
                .build();
        return bookingRepo.save(booking);
    }

    public void cancelBooking(Long bookingId, Long residentId) {
        ParkingSlotBooking booking = bookingRepo.findById(bookingId)
                .filter(b -> b.getBookedBy().equals(residentId))
                .orElseThrow(() -> new IllegalArgumentException("Booking not found"));
        booking.setStatus(ParkingSlotBooking.BookingStatus.CANCELLED);
    }

    public List<ParkingSlotBooking> getMyBookings(Long residentId) {
        return bookingRepo.findByBookedByOrderByBookingDateDescStartTimeDesc(residentId);
    }
}
