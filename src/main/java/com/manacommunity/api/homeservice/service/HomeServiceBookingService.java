package com.manacommunity.api.homeservice.service;

import com.manacommunity.api.homeservice.dto.HomeServiceBookingRequest;
import com.manacommunity.api.homeservice.dto.HomeServiceBookingView;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingType;
import com.manacommunity.api.visitor.service.GatePhotoStore;
import com.manacommunity.api.homeservice.model.entity.HomeServiceBookingEntity;
import com.manacommunity.api.homeservice.model.entity.WorkerFlatAssignmentEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingStatus;
import com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.homeservice.model.entity.HomeServiceWorkerEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceVerificationStatus;
import com.manacommunity.api.config.tenant.TenantContext;
import org.springframework.security.access.AccessDeniedException;
import com.manacommunity.api.homeservice.repository.WorkerFlatAssignmentRepository;
import com.manacommunity.api.homeservice.exception.SlotConflictException;
import com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service("homeServiceBookingService")
@RequiredArgsConstructor
public class HomeServiceBookingService {
    private final HomeServiceBookingRepository bookingRepository;
    private final WorkerFlatAssignmentRepository assignmentRepository;
    private final HomeServiceWorkerRepository workerRepository;
    private final GatePhotoStore photoStore;
    private final com.manacommunity.api.notification.AppPush push;

    /** After this many wrong PINs the resident has to issue a new one, so a PIN cannot be guessed. */
    static final int MAX_PIN_ATTEMPTS = 5;

    /** File names that only the technician and the office may open. */
    public static final String PHOTO_PREFIX = "home-service-";

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final Set<HomeServiceBookingStatus> OPEN =
            EnumSet.of(HomeServiceBookingStatus.CONFIRMED, HomeServiceBookingStatus.IN_PROGRESS);

    private static final Map<HomeServiceBookingStatus, Set<HomeServiceBookingStatus>> WORKER_MAY = Map.of(
            HomeServiceBookingStatus.REQUESTED, EnumSet.of(HomeServiceBookingStatus.CONFIRMED,
                    HomeServiceBookingStatus.REJECTED, HomeServiceBookingStatus.CANCELLED_BY_WORKER),
            HomeServiceBookingStatus.CONFIRMED, EnumSet.of(HomeServiceBookingStatus.IN_PROGRESS,
                    HomeServiceBookingStatus.CANCELLED_BY_WORKER),
            HomeServiceBookingStatus.IN_PROGRESS, EnumSet.of(HomeServiceBookingStatus.CANCELLED_BY_WORKER));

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
        if (request.getStartDate().isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Choose today or a later date.");
        }
        if (!request.getEndTime().isAfter(request.getStartTime())) {
            throw new IllegalArgumentException("The visit must end after it starts.");
        }
        List<HomeServiceBookingEntity> conflicts = bookingRepository.findConflictingBookings(
                request.getWorkerId(),
                request.getStartDate(),
                lastDate(request),
                request.getStartTime(),
                request.getEndTime()
        );

        if (!conflicts.isEmpty()) {
            throw new SlotConflictException(
                    "Worker already has an active booking on " + request.getStartDate()
                            + " between " + request.getStartTime() + " and " + request.getEndTime()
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
                .completionOtp(newPin())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        HomeServiceBookingEntity saved = bookingRepository.save(booking);
        if (worker.getUserId() != null) {
            push.send(Long.valueOf(worker.getUserId()), "field", "New home service job",
                    describe(saved), Map.of("type", "HOME_SERVICE_JOB", "bookingId", saved.getId()));
        }
        return saved;
    }

    private static String describe(HomeServiceBookingEntity booking) {
        String what = booking.getCategoryId() == null ? "Visit" : booking.getCategoryId().charAt(0) + booking.getCategoryId().substring(1).toLowerCase().replace('_', ' ');
        return what + " on " + booking.getStartDate() + " at " + booking.getStartTime() + (booking.getFlatNumber() == null ? "" : ", flat " + booking.getFlatNumber());
    }

    /** Tells the other side what changed. */
    private void announce(HomeServiceBookingEntity booking) {
        String change = switch (booking.getStatus()) {
            case CONFIRMED -> "accepted";
            case IN_PROGRESS -> "started";
            case COMPLETED -> "completed";
            case CANCELLED_BY_WORKER, REJECTED -> "cancelled by the technician";
            default -> null;
        };
        if (change != null && booking.getResidentUserId() != null) {
            push.send(Long.valueOf(booking.getResidentUserId()), "community", "Home service " + change, describe(booking),
                    Map.of("type", "HOME_SERVICE_BOOKING", "bookingId", booking.getId()));
        }
        if (booking.getStatus() == HomeServiceBookingStatus.CANCELLED_BY_RESIDENT) {
            workerRepository.findById(booking.getWorkerId()).map(HomeServiceWorkerEntity::getUserId).ifPresent(user ->
                    push.send(Long.valueOf(user), "field", "Job cancelled by the resident", describe(booking),
                            Map.of("type", "HOME_SERVICE_JOB", "bookingId", booking.getId())));
        }
    }

    @Transactional
    public HomeServiceBookingEntity updateBookingStatus(String bookingId, HomeServiceBookingStatus newStatus, String cancellationReason, String activeCommunityId, String actorUserId, boolean administrator) {
        HomeServiceBookingEntity booking = requireScopedBooking(bookingId, activeCommunityId);
        if (!administrator) requireAllowedChange(booking, newStatus, actorUserId);

        booking.setStatus(newStatus);
        if (cancellationReason != null) {
            booking.setCancellationReason(cancellationReason);
        }
        if (booking.getCompletionOtp() == null || booking.getCompletionOtp().isBlank()) {
            booking.setCompletionOtp(newPin());
        }
        booking.setUpdatedAt(LocalDateTime.now());
        if (newStatus == HomeServiceBookingStatus.COMPLETED) booking.setCompletedAt(booking.getUpdatedAt());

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

        HomeServiceBookingEntity saved = bookingRepository.save(booking);
        announce(saved);
        return saved;
    }

    // The wrong attempt must be saved even though the call fails.
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public HomeServiceBookingEntity completeWithOtp(String bookingId, String otp, String actorUserId, String activeCommunityId) {
        HomeServiceBookingEntity booking = requireCompletable(bookingId, actorUserId, activeCommunityId);
        checkPin(booking, otp);
        return complete(booking);
    }

    /** Completes a job with the resident's PIN and photos of the work. */
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public HomeServiceBookingEntity completeWithPhoto(String bookingId, String otp, String beforePhoto, String afterPhoto,
                                                      String actorUserId, String activeCommunityId) {
        HomeServiceBookingEntity booking = requireCompletable(bookingId, actorUserId, activeCommunityId);
        if (!isPhoto(afterPhoto) || (beforePhoto != null && !beforePhoto.isBlank() && !isPhoto(beforePhoto))) {
            throw new IllegalArgumentException("Take a photo of the finished work to complete this job.");
        }
        checkPin(booking, otp);
        booking.setBeforePhotoUrl(keepPhoto(beforePhoto, actorUserId));
        booking.setAfterPhotoUrl(keepPhoto(afterPhoto, actorUserId));
        return complete(booking);
    }

    /** Gives the resident a new PIN, for when the old one was lost or entered wrongly too often. */
    @Transactional
    public HomeServiceBookingEntity issueNewPin(String bookingId, String actorUserId, String activeCommunityId) {
        HomeServiceBookingEntity booking = requireScopedBooking(bookingId, activeCommunityId);
        if (actorUserId == null || !actorUserId.equals(booking.getResidentUserId())) {
            throw new AccessDeniedException("Only the resident who made this booking can get a new PIN.");
        }
        if (!OPEN.contains(booking.getStatus())) throw new IllegalStateException("This job is not open.");
        booking.setCompletionOtp(newPin());
        booking.setCompletionAttempts(0);
        booking.setUpdatedAt(LocalDateTime.now());
        return bookingRepository.save(booking);
    }

    private HomeServiceBookingEntity requireCompletable(String bookingId, String actorUserId, String activeCommunityId) {
        HomeServiceBookingEntity booking = requireScopedBooking(bookingId, activeCommunityId);
        requireAssignedWorker(booking, actorUserId);
        if (!OPEN.contains(booking.getStatus())) {
            throw new IllegalStateException("Only an accepted job can be completed.");
        }
        return booking;
    }

    private void checkPin(HomeServiceBookingEntity booking, String pin) {
        if (booking.getCompletionAttempts() >= MAX_PIN_ATTEMPTS) {
            throw new IllegalArgumentException("Too many wrong PINs. Ask the resident to get a new PIN in their app.");
        }
        String expected = booking.getCompletionOtp();
        if (expected == null || expected.isBlank() || pin == null || !expected.trim().equals(pin.trim())) {
            booking.setCompletionAttempts(booking.getCompletionAttempts() + 1);
            bookingRepository.save(booking);
            throw new IllegalArgumentException("That PIN is not right. Check it with the resident.");
        }
    }

    private HomeServiceBookingEntity complete(HomeServiceBookingEntity booking) {
        booking.setStatus(HomeServiceBookingStatus.COMPLETED);
        booking.setUpdatedAt(LocalDateTime.now());
        booking.setCompletedAt(booking.getUpdatedAt());
        HomeServiceBookingEntity saved = bookingRepository.save(booking);
        announce(saved);
        return saved;
    }

    /** Only pictures sent with the request count as proof; a link could point to anything. */
    private static boolean isPhoto(String photo) {
        return photo != null && photo.startsWith("data:image/");
    }

    private String keepPhoto(String photo, String actorUserId) {
        return isPhoto(photo) ? photoStore.keepAs(photo, Long.valueOf(actorUserId), PHOTO_PREFIX, "home-service-photos") : null;
    }

    private static String newPin() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    private static LocalDate lastDate(HomeServiceBookingRequest request) {
        if (request.getEndDate() != null) return request.getEndDate();
        return request.getBookingType() == HomeServiceBookingType.ONE_TIME ? request.getStartDate() : LocalDate.of(9999, 12, 31);
    }

    private void requireAllowedChange(HomeServiceBookingEntity booking, HomeServiceBookingStatus newStatus, String actorUserId) {
        HomeServiceBookingStatus current = booking.getStatus();
        boolean resident = actorUserId != null && actorUserId.equals(booking.getResidentUserId());
        if (resident && newStatus == HomeServiceBookingStatus.CANCELLED_BY_RESIDENT) {
            if (current != HomeServiceBookingStatus.REQUESTED && current != HomeServiceBookingStatus.CONFIRMED) {
                throw new IllegalStateException("This booking can no longer be cancelled.");
            }
            return;
        }
        boolean workerStatus = WORKER_MAY.values().stream().anyMatch(allowed -> allowed.contains(newStatus));
        if (!workerStatus || !isAssignedWorker(booking, actorUserId)) {
            throw new AccessDeniedException("User is not allowed to make this booking status transition.");
        }
        if (!WORKER_MAY.getOrDefault(current, Set.of()).contains(newStatus)) {
            throw new IllegalStateException("A job that is " + current + " cannot become " + newStatus + ".");
        }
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

    /** Jobs given to the signed-in technician, soonest first. Empty for anyone who is not a worker here. */
    public List<HomeServiceBookingEntity> getAssignedJobs(String actorUserId, String communityId) {
        requireCommunityMatch(communityId);
        List<String> workerIds = workerRepository.findByUserIdAndCommunityId(actorUserId, communityId).stream()
                .map(HomeServiceWorkerEntity::getId).toList();
        return workerIds.isEmpty() ? List.of()
                : bookingRepository.findByWorkerIdInAndCommunityIdOrderByStartDateAscStartTimeAsc(workerIds, communityId);
    }

    public HomeServiceBookingView view(HomeServiceBookingEntity booking, String viewerUserId) {
        return views(List.of(booking), viewerUserId).get(0);
    }

    public List<HomeServiceBookingView> views(List<HomeServiceBookingEntity> bookings, String viewerUserId) {
        Map<String, HomeServiceWorkerEntity> workers = workerRepository.findAllById(
                        bookings.stream().map(HomeServiceBookingEntity::getWorkerId).distinct().toList()).stream()
                .collect(Collectors.toMap(HomeServiceWorkerEntity::getId, Function.identity()));
        return bookings.stream().map(booking -> {
            HomeServiceWorkerEntity worker = workers.get(booking.getWorkerId());
            boolean residentOfOpenJob = viewerUserId != null && viewerUserId.equals(booking.getResidentUserId())
                    && OPEN.contains(booking.getStatus());
            return new HomeServiceBookingView(
                    booking,
                    worker != null ? worker.getDisplayName() : null,
                    residentOfOpenJob && worker != null ? worker.getPrimaryPhone() : null,
                    residentOfOpenJob ? booking.getCompletionOtp() : null);
        }).toList();
    }
}
