package com.manacommunity.api.homeservice.service;

import com.manacommunity.api.homeservice.dto.HomeServiceBookingRequest;
import com.manacommunity.api.homeservice.model.entity.HomeServiceBookingEntity;
import com.manacommunity.api.homeservice.model.entity.WorkerFlatAssignmentEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingStatus;
import com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.homeservice.repository.WorkerServiceSkillRepository;
import com.manacommunity.api.homeservice.model.entity.WorkerServiceSkillEntity;
import com.manacommunity.api.homeservice.model.entity.HomeServiceWorkerEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceVerificationStatus;
import com.manacommunity.api.config.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import com.manacommunity.api.homeservice.repository.WorkerFlatAssignmentRepository;
import com.manacommunity.api.homeservice.exception.SlotConflictException;
import com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service("homeServiceBookingService")
@RequiredArgsConstructor
public class HomeServiceBookingService {
    private final HomeServiceBookingRepository bookingRepository;
    private final WorkerFlatAssignmentRepository assignmentRepository;

    @Autowired
    private HomeServiceWorkerRepository workerRepository;

    @Autowired
    private WorkerServiceSkillRepository skillRepository;

    @Transactional
    public HomeServiceBookingEntity createBooking(HomeServiceBookingRequest request) {
        String activeCommunityId = requireActiveCommunityId();
        if (!activeCommunityId.equals(request.getCommunityId())) {
            throw new AccessDeniedException("Booking community does not match the active tenant.");
        }
        if (request.getWorkerId() == null || request.getWorkerId().isBlank()) throw new AccessDeniedException("A valid community worker must be selected.");
        HomeServiceWorkerEntity worker = workerRepository.findById(request.getWorkerId())
                .orElseThrow(() -> new AccessDeniedException("Selected worker is not available in this community."));
        if (!activeCommunityId.equals(worker.getCommunityId())
                || !Boolean.TRUE.equals(worker.getActive())
                || worker.getVerificationStatus() != HomeServiceVerificationStatus.VERIFIED) {
            throw new AccessDeniedException("Selected worker is not verified for this community.");
        }
        List<HomeServiceBookingEntity> conflicts = bookingRepository.findConflictingBookings(
                request.getWorkerId(),
                request.getStartTime(),
                request.getEndTime()
        );

        if (!conflicts.isEmpty()) {
            throw new SlotConflictException(
                    "Worker already has an active booking between " + request.getStartTime() + " and " + request.getEndTime()
            );
        }

        HomeServiceBookingEntity booking = HomeServiceBookingEntity.builder()
                .id(UUID.randomUUID().toString())
                .communityId(request.getCommunityId())
                .residentUserId(request.getResidentUserId())
                .flatNumber(request.getFlatNumber())
                .tower(request.getTower())
                .workerId(request.getWorkerId())
                .categoryId(request.getCategoryId())
                .bookingType(request.getBookingType())
                .pricingModel(request.getPricingModel())
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .recurringDays(request.getRecurringDays() != null ? String.join(",", request.getRecurringDays()) : null)
                .startTime(request.getStartTime())
                .endTime(request.getEndTime())
                .price(request.getPrice())
                .status(HomeServiceBookingStatus.REQUESTED)
                .notes(request.getNotes())
                .completionOtp(String.format("%06d", new java.security.SecureRandom().nextInt(1000000)))
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        return bookingRepository.save(booking);
    }

    @Transactional
    public HomeServiceBookingEntity updateBookingStatus(String bookingId, HomeServiceBookingStatus newStatus, String cancellationReason, String activeCommunityId, String actorUserId, boolean administrator) {
        HomeServiceBookingEntity booking = requireScopedBooking(bookingId, activeCommunityId);
        if (!administrator) {
            boolean assignedWorker = isAssignedWorker(booking, actorUserId);
            boolean residentCancel = actorUserId != null
                    && actorUserId.equals(booking.getResidentUserId())
                    && newStatus == HomeServiceBookingStatus.CANCELLED_BY_RESIDENT;
            boolean workerTransition = assignedWorker && (newStatus == HomeServiceBookingStatus.CONFIRMED
                    || newStatus == HomeServiceBookingStatus.IN_PROGRESS
                    || newStatus == HomeServiceBookingStatus.CANCELLED_BY_WORKER);
            if (!residentCancel && !workerTransition) {
                throw new AccessDeniedException("User is not allowed to make this booking status transition.");
            }
        }

        booking.setStatus(newStatus);
        if (cancellationReason != null) {
            booking.setCancellationReason(cancellationReason);
        }
        if (booking.getCompletionOtp() == null || booking.getCompletionOtp().isBlank()) {
            booking.setCompletionOtp(String.format("%06d", new java.security.SecureRandom().nextInt(1000000)));
        }
        booking.setUpdatedAt(LocalDateTime.now());

        if (newStatus == HomeServiceBookingStatus.CONFIRMED) {
            WorkerFlatAssignmentEntity assignment = WorkerFlatAssignmentEntity.builder()
                    .id(UUID.randomUUID().toString())
                    .workerId(booking.getWorkerId())
                    .communityId(booking.getCommunityId())
                    .flatNumber(booking.getFlatNumber())
                    .tower(booking.getTower())
                    .residentUserId(booking.getResidentUserId())
                    .serviceCategoryId(booking.getCategoryId())
                    .scheduleSummary(booking.getStartTime() + " - " + booking.getEndTime())
                    .startDate(booking.getStartDate())
                    .active(true)
                    .createdAt(LocalDateTime.now())
                    .build();
            assignmentRepository.save(assignment);
        }

        return bookingRepository.save(booking);
    }

    @Transactional
    public HomeServiceBookingEntity completeWithOtp(String bookingId, String otp, String actorUserId, String activeCommunityId) {
        HomeServiceBookingEntity booking = requireScopedBooking(bookingId, activeCommunityId);
        requireAssignedWorker(booking, actorUserId);

        if (booking.getCompletionOtp() == null || booking.getCompletionOtp().isBlank()
                || otp == null || !booking.getCompletionOtp().trim().equals(otp.trim())) {
            throw new IllegalArgumentException("Invalid completion OTP. Verification failed.");
        }

        booking.setStatus(HomeServiceBookingStatus.COMPLETED);
        booking.setUpdatedAt(LocalDateTime.now());
        return bookingRepository.save(booking);
    }

    @Transactional
    public HomeServiceBookingEntity completeWithPhoto(String bookingId, String photoUrl, String actorUserId, String activeCommunityId) {
        HomeServiceBookingEntity booking = requireScopedBooking(bookingId, activeCommunityId);
        requireAssignedWorker(booking, actorUserId);

        if (photoUrl != null && !photoUrl.isBlank()) {
            String existingNotes = booking.getNotes() != null ? booking.getNotes() + " | " : "";
            booking.setNotes(existingNotes + "Photo proof: " + photoUrl.trim());
        }

        booking.setStatus(HomeServiceBookingStatus.COMPLETED);
        booking.setUpdatedAt(LocalDateTime.now());
        return bookingRepository.save(booking);
    }

    @Transactional
    public HomeServiceBookingEntity processPayment(String bookingId, java.math.BigDecimal amount, String paymentMethod, String actorUserId, String activeCommunityId) {
        HomeServiceBookingEntity booking = requireScopedBooking(bookingId, activeCommunityId);
        requireResident(booking, actorUserId);
        if (amount != null && booking.getPrice() != null && booking.getPrice().compareTo(amount) != 0) {
            throw new IllegalArgumentException("Payment amount must match the booking amount.");
        }
        booking.setUpdatedAt(LocalDateTime.now());
        return bookingRepository.save(booking);
    }

    private String requireActiveCommunityId() {
        Long id = TenantContext.getCommunityId();
        if (id == null) throw new AccessDeniedException("Active community context is required.");
        return String.valueOf(id);
    }

    private void requireCommunityMatch(String communityId) {
        String active = requireActiveCommunityId();
        if (communityId == null || !active.equals(communityId)) {
            throw new AccessDeniedException("Requested community does not match the active tenant.");
        }
    }

    private HomeServiceBookingEntity requireScopedBooking(String bookingId, String communityId) {
        requireCommunityMatch(communityId);
        HomeServiceBookingEntity booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new HomeServiceNotFoundException("Booking not found: " + bookingId));
        if (!communityId.equals(booking.getCommunityId())) {
            throw new AccessDeniedException("Booking is outside the active community.");
        }
        return booking;
    }

    private void requireAssignedWorker(HomeServiceBookingEntity booking, String actorUserId) {
        HomeServiceWorkerEntity worker = workerRepository.findById(booking.getWorkerId())
                .orElseThrow(() -> new AccessDeniedException("Assigned worker is unavailable."));
        if (actorUserId == null || !actorUserId.equals(worker.getUserId())
                || !booking.getCommunityId().equals(worker.getCommunityId())) {
            throw new AccessDeniedException("Only the assigned worker can complete this booking.");
        }
    }

    private boolean isAssignedWorker(HomeServiceBookingEntity booking, String actorUserId) {
        if (actorUserId == null) return false;
        HomeServiceWorkerEntity worker = workerRepository.findById(booking.getWorkerId()).orElse(null);
        return worker != null && actorUserId.equals(worker.getUserId())
                && booking.getCommunityId().equals(worker.getCommunityId());
    }
    private void requireResident(HomeServiceBookingEntity booking, String actorUserId) {
        if (actorUserId == null || !actorUserId.equals(booking.getResidentUserId())) {
            throw new AccessDeniedException("Only the resident who created this booking can pay for it.");
        }
    }
    public List<HomeServiceBookingEntity> getBookingsByResident(String residentUserId, String communityId) {
        requireCommunityMatch(communityId);
        return bookingRepository.findByResidentUserIdAndCommunityIdOrderByCreatedAtDesc(residentUserId, communityId);
    }

    public List<HomeServiceBookingEntity> getBookingsByWorker(String workerId, String communityId, String actorUserId, boolean administrator) {
        requireCommunityMatch(communityId);
        HomeServiceWorkerEntity worker = workerRepository.findById(workerId)
                .orElseThrow(() -> new AccessDeniedException("Worker is not available in this community."));
        if (!communityId.equals(worker.getCommunityId())) throw new AccessDeniedException("Worker is outside the active community.");
        if (!administrator && (actorUserId == null || !actorUserId.equals(worker.getUserId()))) {
            throw new AccessDeniedException("Only the assigned worker or a community administrator can view these bookings.");
        }
        return bookingRepository.findByWorkerIdAndCommunityIdOrderByCreatedAtDesc(workerId, communityId);
    }
}
