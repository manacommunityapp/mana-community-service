package com.manacommunity.api.booking.service;

import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.booking.dto.EquipmentResponse;
import com.manacommunity.api.booking.dto.ResourceBookingRequest;
import com.manacommunity.api.booking.dto.ResourceBookingResponse;
import com.manacommunity.api.booking.dto.SlotResponse;
import com.manacommunity.api.booking.entity.*;
import com.manacommunity.api.booking.entity.enums.*;
import com.manacommunity.api.booking.repository.*;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.dto.CreatePaymentOrderRequest;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ResourceBookingService {

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher events;

    private static final int DEFAULT_PAYMENT_HOLD_MINUTES = 15;
    private static final int MAX_RECURRENCE_OCCURRENCES = 52;

    private final ResourceBookingRepository bookingRepo;
    private final ResourceRepository resourceRepo;
    private final BookingEquipmentRepository equipmentRepo;
    private final ResourceWaitlistRepository waitlistRepo;
    private final BusinessRuleRepository ruleRepo;
    private final PricingRuleRepository pricingRepo;
    private final ApprovalWorkflowRepository workflowRepo;
    private final BookingApprovalRepository approvalRepo;
    private final CouponRepository couponRepo;
    private final ResourceHolidayRepository holidayRepo;
    private final ResourceScheduleRepository scheduleRepo;
    private final UnifiedPaymentOrderService paymentOrderService;
    private final ResourceMaintenanceRepository maintenanceRepo;

    @Autowired(required = false)
    private BookingAuditLogRepository bookingAuditLogRepo;

    @Autowired(required = false)
    private WaitlistService waitlistService;

    public void setBookingAuditLogRepo(BookingAuditLogRepository bookingAuditLogRepo) {
        this.bookingAuditLogRepo = bookingAuditLogRepo;
    }

    public void setWaitlistService(WaitlistService waitlistService) {
        this.waitlistService = waitlistService;
    }

    private static final List<BookingStatus> ACTIVE_STATUSES = List.of(
            BookingStatus.PENDING, BookingStatus.CONFIRMED, BookingStatus.CHECKED_IN);

    // ── Create Booking ─────────────────────────────────────────────

    @Transactional
    public ResourceBookingResponse createBooking(ResourceBookingRequest req, AppUser user, Community community) {
        requireDuesInOrder(user, community);
        if (Boolean.TRUE.equals(req.getIsRecurring())) {
            List<ResourceBookingResponse> series = createRecurringBookings(req, user, community);
            return series.get(0);
        }
        Resource resource = lockResourceForBooking(req.getResourceId());
        return createSingleOccurrence(resource, req, user, community, false, null, null);
    }

    @Transactional
    public List<ResourceBookingResponse> createRecurringBookings(ResourceBookingRequest req, AppUser user, Community community) {
        requireDuesInOrder(user, community);
        Resource resource = lockResourceForBooking(req.getResourceId());
        if (!resource.isRecurringBookingAllowed()) {
            throw new IllegalStateException("Recurring bookings are not enabled for resource: " + resource.getName());
        }

        String pattern = req.getRecurringPattern() != null && !req.getRecurringPattern().isBlank()
                ? req.getRecurringPattern().trim().toUpperCase()
                : "WEEKLY";
        List<LocalDate> dates = expandRecurrenceDates(
                LocalDate.parse(req.getBookingDate()),
                pattern,
                req.getRecurrenceCount(),
                req.getRecurrenceEndDate()
        );

        // Enforce quota rules across full recurrence series size before persisting any occurrence
        validateBusinessRules(resource, user, dates.size());
        BookingRuleChecks.checkRepeat(ruleRepo.findByResourceIdAndIsActiveTrue(resource.getId()), dates.size(), dates.get(0));

        List<ResourceBookingResponse> responses = new ArrayList<>();
        Long parentBookingId = null;
        for (int i = 0; i < dates.size(); i++) {
            LocalDate occDate = dates.get(i);
            ResourceBookingRequest occReq = new ResourceBookingRequest();
            occReq.setResourceId(req.getResourceId());
            occReq.setBookingDate(occDate.toString());
            occReq.setStartTime(req.getStartTime());
            occReq.setEndTime(req.getEndTime());
            occReq.setPurpose(req.getPurpose());
            occReq.setNumberOfGuests(req.getNumberOfGuests());
            occReq.setEquipmentIds(req.getEquipmentIds());
            occReq.setCouponCode(req.getCouponCode());
            occReq.setAcceptedTerms(req.getAcceptedTerms());
            occReq.setPayLater(req.getPayLater());

            ResourceBookingResponse created = createSingleOccurrence(
                    resource, occReq, user, community, true, pattern, parentBookingId);
            if (i == 0) {
                parentBookingId = created.getId();
            }
            responses.add(created);
        }
        return responses;
    }

    private ResourceBookingResponse createSingleOccurrence(
            Resource resource,
            ResourceBookingRequest req,
            AppUser user,
            Community community,
            boolean isRecurring,
            String recurringPattern,
            Long parentBookingId
    ) {
        Long callerCommunityId = community != null ? community.getId() : null;
        Long resourceCommunityId = resource.getCommunity() != null ? resource.getCommunity().getId() : null;
        if (callerCommunityId == null || resourceCommunityId == null || !callerCommunityId.equals(resourceCommunityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Resource is outside the caller community");
        }
        if (resource.getStatus() != ResourceStatus.ACTIVE) {
            throw new IllegalStateException("Resource is not available for booking. Current status: " + resource.getStatus());
        }

        // Parse dates/times
        LocalDate bookingDate = LocalDate.parse(req.getBookingDate());
        LocalTime startTime = LocalTime.parse(req.getStartTime());
        LocalTime endTime = LocalTime.parse(req.getEndTime());
        LocalDate endDate = req.getEndDate() != null ? LocalDate.parse(req.getEndDate()) : null;
        List<Resource> bookingGroup = findBookingGroup(resource);
        if (amenityBlocks != null) {
            amenityBlocks.requireNotBlocked(user, resource, LocalDate.now());
        }
        requireTermsAccepted(resource, req);
        if (handSlots != null) {
            handSlots.requireDefinedSlot(resource, bookingDate, startTime, endTime);
        }
        requireCancellationAllowance(resource, user);
        if (flatLimits != null) {
            flatLimits.requireRoom(resource, user, bookingDate, bookingGroup.stream().map(Resource::getId).toList());
        }

        if (!endTime.isAfter(startTime) && endDate == null) {
            throw new IllegalArgumentException("End time must be after start time");
        }

        // Validate hall / room guest capacity if configured
        if (resource.getCapacity() != null && req.getNumberOfGuests() != null
                && req.getNumberOfGuests() > resource.getCapacity()) {
            throw new IllegalArgumentException("Requested guests (" + req.getNumberOfGuests()
                    + ") exceed resource capacity (" + resource.getCapacity() + ")");
        }

        // Validate business rules (for non-recurring single occurrence; series already checked aggregate count)
        if (!isRecurring) {
            validateBusinessRules(resource, user, 1);
        }
        List<BusinessRule> amenityRules = ruleRepo.findByResourceIdAndIsActiveTrue(resource.getId());
        BookingRuleChecks.check(amenityRules, user,
                startTime, endTime, req.getNumberOfGuests(), LocalDate.now(), bookingDate);

        // Check overlapping conflicts (including mandatory cleaning turnaround buffer & multi-unit capacity)
        int cleaningMinutes = resource.getCleaningTimeMinutes() != null && resource.getCleaningTimeMinutes() > 0
                ? resource.getCleaningTimeMinutes() : 0;
        LocalTime conflictCheckEnd = addMinutesClampedToDayEnd(endTime, cleaningMinutes);
        int maxConcurrentSlots = (resource.getMaxCapacity() != null && resource.getMaxCapacity() > 1)
                ? resource.getMaxCapacity() : 1;
        if (bookingGroup.size() > 1) maxConcurrentSlots = 1;
        // The cool-down between bookings: nothing may end within the buffer before this one starts. It applies where
        // one booking uses the whole amenity; a court with several places is not blocked by its neighbours.
        LocalTime conflictCheckStart = maxConcurrentSlots == 1
                ? subtractMinutesClampedToDayStart(startTime, bufferMinutes(resource)) : startTime;
        List<ResourceBooking> conflicts = bookingGroup.size() > 1
                ? bookingRepo.findConflictingForResources(bookingGroup.stream().map(Resource::getId).toList(),
                        bookingDate, conflictCheckStart, conflictCheckEnd)
                : bookingRepo.findConflicting(resource.getId(), bookingDate, conflictCheckStart, conflictCheckEnd);
        if (conflicts.size() >= maxConcurrentSlots) {
            throw new IllegalStateException("The requested time slot conflicts with an existing booking (capacity full)");
        }

        // Check for holidays
        if (holidayRepo.existsByResourceIdAndHolidayDate(resource.getId(), bookingDate)) {
            throw new IllegalStateException("The resource is not available on this date due to a holiday");
        }

        // Check for maintenance windows
        LocalDateTime startDateTime = LocalDateTime.of(bookingDate, startTime);
        LocalDateTime endDateTime = LocalDateTime.of(endDate != null ? endDate : bookingDate, conflictCheckEnd);
        List<ResourceMaintenance> maintenanceWindows = maintenanceRepo.findOverlapping(
                resource.getId(), startDateTime, endDateTime);
        if (!maintenanceWindows.isEmpty()) {
            throw new IllegalStateException("The resource is under maintenance/cleaning during the requested time");
        }

        // Generate booking number
        String bookingNumber = generateBookingNumber();

        // Calculate pricing
        BigDecimal totalAmount = calculateTotalAmount(resource, bookingDate, startTime, endTime, req.getCouponCode());
        BigDecimal discountAmount = BigDecimal.ZERO;
        BigDecimal taxAmount = BigDecimal.ZERO;

        List<PricingRule> pricingRules = pricingRepo.findByResourceIdAndIsActiveTrueOrderByPricingTypeAsc(resource.getId());
        for (PricingRule rule : pricingRules) {
            if (rule.getPricingType() == PricingType.TAX && rule.getPercentage() != null) {
                taxAmount = totalAmount.multiply(rule.getPercentage()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            }
        }

        if (req.getCouponCode() != null && !req.getCouponCode().isBlank()) {
            Coupon coupon = couponRepo.findByCodeAndIsActiveTrue(req.getCouponCode()).orElse(null);
            if (coupon != null) {
                discountAmount = calculateDiscount(coupon, totalAmount);
            }
        }

        BigDecimal finalAmount = totalAmount.add(taxAmount).subtract(discountAmount);
        if (finalAmount.compareTo(BigDecimal.ZERO) < 0) {
            finalAmount = BigDecimal.ZERO;
        }

        // Approval & payment hold setup
        boolean approvalRequired = resource.isApprovalRequired();
        List<ApprovalWorkflow> workflows = workflowRepo.findByResourceIdAndIsActiveTrueOrderByStepOrderAsc(resource.getId());
        if (!workflows.isEmpty()) {
            approvalRequired = true;
        }
        BookingRuleChecks.Conditions conditions = BookingRuleChecks.conditions(amenityRules, bookingDate);
        approvalRequired |= conditions.needsApproval();

        ApprovalStatus approvalStatus = approvalRequired ? ApprovalStatus.PENDING : ApprovalStatus.NOT_REQUIRED;
        BookingStatus bookingStatus = approvalRequired ? BookingStatus.PENDING : BookingStatus.CONFIRMED;
        LocalDateTime holdExpiresAt = resource.isPaymentRequired()
                ? LocalDateTime.now().plusMinutes(DEFAULT_PAYMENT_HOLD_MINUTES)
                : null;
        boolean payLater = Boolean.TRUE.equals(req.getPayLater());
        if (payLater) {
            holdExpiresAt = payLaterDeadline(resource, bookingDate, startTime, LocalDateTime.now());
        }

        ResourceBooking booking = ResourceBooking.builder()
                .bookingNumber(bookingNumber)
                .resource(resource)
                .bookedBy(user)
                .bookingDate(bookingDate)
                .startTime(startTime)
                .endTime(endTime)
                .endDate(endDate)
                .purpose(req.getPurpose())
                .numberOfGuests(req.getNumberOfGuests())
                .status(bookingStatus)
                .approvalStatus(approvalStatus)
                .holdExpiresAt(holdExpiresAt)
                .payLater(payLater)
                .termsAcceptedAt(resource.getTermsAndConditions() == null || resource.getTermsAndConditions().isBlank() ? null : LocalDateTime.now())
                .totalAmount(finalAmount)
                .taxAmount(taxAmount)
                .discountAmount(discountAmount)
                .depositAmount(conditions.deposit())
                .paymentStatus(resource.isPaymentRequired() ? PaymentStatus.PENDING : PaymentStatus.WAIVED)
                .isRecurring(isRecurring)
                .recurringPattern(recurringPattern)
                .parentBookingId(parentBookingId)
                .community(community)
                .build();

        booking = bookingRepo.save(booking);

        if (approvalRequired && !workflows.isEmpty()) {
            for (ApprovalWorkflow workflow : workflows) {
                BookingApproval approval = BookingApproval.builder()
                        .booking(booking)
                        .workflowStep(workflow)
                        .build();
                approvalRepo.save(approval);
            }
        }

        if (req.getEquipmentIds() != null && !req.getEquipmentIds().isEmpty()) {
            for (Long equipmentId : req.getEquipmentIds()) {
                Resource equipmentResource = resourceRepo.findById(equipmentId).orElse(null);
                if (equipmentResource != null) {
                    BookingEquipment equipment = BookingEquipment.builder()
                            .booking(booking)
                            .resource(equipmentResource)
                            .quantity(1)
                            .build();
                    equipmentRepo.save(equipment);
                }
            }
        }

        if (req.getCouponCode() != null && !req.getCouponCode().isBlank() && discountAmount.compareTo(BigDecimal.ZERO) > 0) {
            couponRepo.findByCodeAndIsActiveTrue(req.getCouponCode()).ifPresent(coupon -> {
                coupon.setCurrentUses(coupon.getCurrentUses() + 1);
                couponRepo.save(coupon);
            });
        }

        return toResponse(booking);
    }

    // ── Query Methods ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ResourceBookingResponse> getMyBookings(Long userId, BookingStatus status) {
        List<ResourceBooking> bookings;
        if (status != null) {
            bookings = bookingRepo.findByBookedByIdAndStatusOrderByBookingDateDesc(userId, status);
        } else {
            bookings = bookingRepo.findByBookedByIdOrderByBookingDateDescStartTimeDesc(userId);
        }
        return bookings.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public Page<ResourceBookingResponse> getMyBookings(Long userId, BookingStatus status, Pageable pageable) {
        return (status == null
                ? bookingRepo.findByBookedByIdOrderByBookingDateDescStartTimeDesc(userId, pageable)
                : bookingRepo.findByBookedByIdAndStatusOrderByBookingDateDescStartTimeDesc(userId, status, pageable))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public List<ResourceBookingResponse> getTodaysBookings(Long communityId) {
        return bookingRepo.findTodaysByCommunity(communityId, LocalDate.now())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<ResourceBookingResponse> getTodaysBookings(Long communityId, Pageable pageable) {
        return bookingRepo.findTodaysByCommunity(communityId, LocalDate.now(), pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<ResourceBookingResponse> getAllBookings(Long communityId, List<BookingStatus> statuses, Pageable pageable) {
        List<BookingStatus> effectiveStatuses = (statuses != null && !statuses.isEmpty())
                ? statuses
                : List.of(BookingStatus.values());
        return bookingRepo.findByCommunityIdAndStatusIn(communityId, effectiveStatuses, pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public ResourceBookingResponse getBooking(Long id) {
        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));
        return toResponse(booking);
    }

    @Transactional(readOnly = true)
    public ResourceBookingResponse getBooking(Long id, Long requestingUserId, Long requestingCommunityId) {
        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));
        Resource resource = booking.getResource();
        Long bookingCommunityId = resource != null && resource.getCommunity() != null
                ? resource.getCommunity().getId() : null;
        boolean isOwner = booking.getBookedBy() != null && booking.getBookedBy().getId().equals(requestingUserId);
        boolean isSameCommunity = requestingCommunityId != null && requestingCommunityId.equals(bookingCommunityId);
        if (!isOwner && !isSameCommunity) {
            throw new org.springframework.security.access.AccessDeniedException("Access denied");
        }
        return toResponse(booking);
    }

    // ── Cancel & Admin Overrides ────────────────────────────────────

    @Transactional
    public ResourceBookingResponse cancelBooking(Long id, Long userId, String reason) {
        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));

        if (!booking.getBookedBy().getId().equals(userId)) {
            throw new IllegalArgumentException("You can only cancel your own bookings");
        }

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new IllegalStateException("Booking is already cancelled");
        }

        if (booking.getStatus() == BookingStatus.CHECKED_IN) {
            throw new IllegalStateException("Cannot cancel a booking that is already checked in");
        }

        String prevState = snapshotState(booking);
        BigDecimal fee = calculateCancellationFee(booking, false);
        BigDecimal refund = calculateRefundAmount(booking, fee);

        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledByResident(true);
        booking.setCancellationReason(reason);
        booking.setCancelledAt(LocalDateTime.now());
        booking.setCancellationFee(fee);
        booking.setRefundAmount(refund);

        Long refundOrderId = initiateIdempotentRefundIfEligible(booking, refund);
        ResourceBooking saved = bookingRepo.save(booking);

        recordAudit(saved, "USER_CANCEL", booking.getBookedBy(),
                reason != null && !reason.isBlank() ? reason : "User cancelled",
                prevState, snapshotState(saved), refundOrderId, refund);

        if (waitlistService != null && saved.getResource() != null) {
            waitlistService.notifyNextInWaitlist(saved.getResource().getId(), saved.getBookingDate());
        }

        return toResponse(saved);
    }

    @Transactional
    public ResourceBookingResponse adminCancelBooking(Long id, String reason) {
        return adminCancelBooking(id, null, reason);
    }

    @Transactional
    public ResourceBookingResponse adminCancelBooking(Long id, AppUser actor, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Admin override reason is required");
        }

        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));
        if (actor != null) {
            assertBookingCommunity(booking, actor.getCommunity() != null ? actor.getCommunity().getId() : null);
        }

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new IllegalStateException("Booking is already cancelled");
        }

        String prevState = snapshotState(booking);
        // Admin override waives late cancellation fee and issues full refund if paid
        BigDecimal fee = BigDecimal.ZERO;
        BigDecimal refund = calculateRefundAmount(booking, fee);

        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancellationReason(reason.trim());
        booking.setCancelledAt(LocalDateTime.now());
        booking.setCancellationFee(fee);
        booking.setRefundAmount(refund);

        Long refundOrderId = initiateIdempotentRefundIfEligible(booking, refund);
        ResourceBooking saved = bookingRepo.save(booking);

        recordAudit(saved, "ADMIN_CANCEL_OVERRIDE", actor, reason.trim(),
                prevState, snapshotState(saved), refundOrderId, refund);

        if (waitlistService != null && saved.getResource() != null) {
            waitlistService.notifyNextInWaitlist(saved.getResource().getId(), saved.getBookingDate());
        }

        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public Page<BookingAuditLog> getAuditHistory(Long bookingId, Pageable pageable) {
        return getAuditHistory(bookingId, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<BookingAuditLog> getAuditHistory(Long bookingId, Long communityId, Pageable pageable) {
        if (communityId == null) {
            AccessRules.requirePlatformAdminWithoutSociety("Booking");
        } else {
            ResourceBooking booking = bookingRepo.findById(bookingId)
                    .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + bookingId));
            assertBookingCommunity(booking, communityId);
        }
        if (bookingAuditLogRepo == null) {
            return Page.empty(pageable);
        }
        return bookingAuditLogRepo.findByBookingIdOrderByCreatedAtDesc(bookingId, pageable);
    }

    // ── Approval ───────────────────────────────────────────────────

    @Transactional
    public ResourceBookingResponse approveBooking(Long id, AppUser approver, String comments) {
        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));
        if (approver != null) {
            assertBookingCommunity(booking, approver.getCommunity() != null ? approver.getCommunity().getId() : null);
        }

        if (booking.getApprovalStatus() != ApprovalStatus.PENDING) {
            throw new IllegalStateException("Booking is not pending approval. Current status: " + booking.getApprovalStatus());
        }

        booking.setApprovalStatus(ApprovalStatus.APPROVED);
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setApprovedBy(approver);
        booking.setApprovedAt(LocalDateTime.now());

        // Update approval records
        List<BookingApproval> approvals = approvalRepo.findByBookingIdOrderByCreatedAtAsc(id);
        for (BookingApproval approval : approvals) {
            if (approval.getStatus() == BookingApproval.ApprovalStepStatus.PENDING) {
                approval.setStatus(BookingApproval.ApprovalStepStatus.APPROVED);
                approval.setApprovedBy(approver);
                approval.setApprovedAt(LocalDateTime.now());
                approval.setComments(comments);
                approvalRepo.save(approval);
            }
        }

        announceDecision(booking, "approved", comments);
        return toResponse(bookingRepo.save(booking));
    }

    @Transactional
    public ResourceBookingResponse rejectBooking(Long id, AppUser approver, String comments) {
        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));
        if (approver != null) {
            assertBookingCommunity(booking, approver.getCommunity() != null ? approver.getCommunity().getId() : null);
        }

        if (booking.getApprovalStatus() != ApprovalStatus.PENDING) {
            throw new IllegalStateException("Booking is not pending approval. Current status: " + booking.getApprovalStatus());
        }

        booking.setApprovalStatus(ApprovalStatus.REJECTED);
        booking.setStatus(BookingStatus.REJECTED);
        booking.setApprovedBy(approver);
        booking.setApprovedAt(LocalDateTime.now());

        // Update approval records
        List<BookingApproval> approvals = approvalRepo.findByBookingIdOrderByCreatedAtAsc(id);
        for (BookingApproval approval : approvals) {
            if (approval.getStatus() == BookingApproval.ApprovalStepStatus.PENDING) {
                approval.setStatus(BookingApproval.ApprovalStepStatus.REJECTED);
                approval.setApprovedBy(approver);
                approval.setApprovedAt(LocalDateTime.now());
                approval.setComments(comments);
                approvalRepo.save(approval);
            }
        }

        announceDecision(booking, "rejected", comments);
        return toResponse(bookingRepo.save(booking));
    }

    // ── Check-in / Check-out ───────────────────────────────────────

    @Transactional
    public ResourceBookingResponse checkIn(Long id) {
        return checkIn(id, null);
    }

    @Transactional
    public ResourceBookingResponse checkIn(Long id, Long communityId) {
        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));
        assertBookingCommunity(booking, communityId);

        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new IllegalStateException("Only confirmed bookings can be checked in. Current status: " + booking.getStatus());
        }

        booking.setStatus(BookingStatus.CHECKED_IN);
        booking.setCheckedInAt(LocalDateTime.now());
        return toResponse(bookingRepo.save(booking));
    }

    @Transactional
    public ResourceBookingResponse checkOut(Long id) {
        return checkOut(id, null);
    }

    @Transactional
    public ResourceBookingResponse checkOut(Long id, Long communityId) {
        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));
        assertBookingCommunity(booking, communityId);

        if (booking.getStatus() != BookingStatus.CHECKED_IN) {
            throw new IllegalStateException("Only checked-in bookings can be checked out. Current status: " + booking.getStatus());
        }

        booking.setStatus(BookingStatus.CHECKED_OUT);
        booking.setCheckedOutAt(LocalDateTime.now());
        return toResponse(bookingRepo.save(booking));
    }

    @Transactional
    public ResourceBookingResponse noShowBooking(Long id) {
        return noShowBooking(id, null);
    }

    @Transactional
    public ResourceBookingResponse noShowBooking(Long id, Long communityId) {
        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));
        assertBookingCommunity(booking, communityId);
        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancellationReason("NO_SHOW");
        return toResponse(bookingRepo.save(booking));
    }

    // ── Gate desk ──────────────────────────────────────────────────

    /** Minutes before the start a guest may be let in. */
    private static final int GATE_EARLY_MINUTES = 30;

    /** Today's confirmed and checked-in bookings, for the guard at the amenity. */
    @Transactional(readOnly = true)
    public List<com.manacommunity.api.booking.dto.GateBookingView> gateToday(Long communityId, LocalDateTime now) {
        return bookingRepo.findByCommunityIdAndBookingDateBetweenOrderByBookingDateAsc(communityId, now.toLocalDate(), now.toLocalDate())
                .stream()
                .filter(b -> b.getStatus() == BookingStatus.CONFIRMED || b.getStatus() == BookingStatus.CHECKED_IN)
                .sorted(java.util.Comparator.comparing(ResourceBooking::getStartTime))
                .map(b -> gateView(b, now))
                .toList();
    }

    /** One booking by the number on the resident's pass. */
    @Transactional(readOnly = true)
    public com.manacommunity.api.booking.dto.GateBookingView gateLookup(String code, Long communityId, LocalDateTime now) {
        return gateView(gateBooking(code, communityId), now);
    }

    /** Lets a booker in. Only on the day, from half an hour before the start, and only once the booking is paid for or settled. */
    @Transactional
    public com.manacommunity.api.booking.dto.GateBookingView gateCheckIn(String code, Long communityId, LocalDateTime now) {
        ResourceBooking booking = gateBooking(code, communityId);
        com.manacommunity.api.booking.dto.GateBookingView view = gateView(booking, now);
        if (booking.getStatus() == BookingStatus.CHECKED_IN) {
            throw new IllegalStateException("This booking is already checked in");
        }
        if (!view.isMayEnter()) {
            throw new IllegalStateException(view.getHoldReason());
        }
        booking.setStatus(BookingStatus.CHECKED_IN);
        booking.setCheckedInAt(now);
        return gateView(bookingRepo.save(booking), now);
    }

    @Transactional
    public com.manacommunity.api.booking.dto.GateBookingView gateCheckOut(String code, Long communityId, LocalDateTime now) {
        ResourceBooking booking = gateBooking(code, communityId);
        if (booking.getStatus() != BookingStatus.CHECKED_IN) {
            throw new IllegalStateException("This booking is not checked in");
        }
        booking.setStatus(BookingStatus.CHECKED_OUT);
        booking.setCheckedOutAt(now);
        return gateView(bookingRepo.save(booking), now);
    }

    private ResourceBooking gateBooking(String code, Long communityId) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Enter the booking number");
        }
        ResourceBooking booking = bookingRepo.findByBookingNumber(code.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("No booking with that number"));
        if (communityId == null) {
            throw new org.springframework.security.access.AccessDeniedException("Booking belongs to another community");
        }
        assertBookingCommunity(booking, communityId);
        return booking;
    }

    private com.manacommunity.api.booking.dto.GateBookingView gateView(ResourceBooking b, LocalDateTime now) {
        String hold = gateHold(b, now);
        return com.manacommunity.api.booking.dto.GateBookingView.builder()
                .id(b.getId()).bookingNumber(b.getBookingNumber())
                .resourceName(b.getResource() != null ? b.getResource().getName() : null)
                .bookedBy(b.getBookedBy() != null ? b.getBookedBy().getFullName() : null)
                .flatNumber(b.getBookedBy() != null ? b.getBookedBy().getFlatNo() : null)
                .date(String.valueOf(b.getBookingDate()))
                .startTime(String.valueOf(b.getStartTime())).endTime(String.valueOf(b.getEndTime()))
                .guests(b.getNumberOfGuests())
                .status(b.getStatus().name())
                .paymentStatus(b.getPaymentStatus() != null ? b.getPaymentStatus().name() : null)
                .mayEnter(hold == null && b.getStatus() == BookingStatus.CONFIRMED)
                .holdReason(hold)
                .build();
    }

    static String gateHold(ResourceBooking b, LocalDateTime now) {
        if (b.getStatus() == BookingStatus.CHECKED_IN) return "Already inside";
        if (b.getStatus() != BookingStatus.CONFIRMED) return "Booking is " + b.getStatus().name().toLowerCase().replace('_', ' ');
        if (!now.toLocalDate().equals(b.getBookingDate())) return "Booked for " + b.getBookingDate();
        LocalTime time = now.toLocalTime();
        if (time.isBefore(subtractMinutesClampedToDayStart(b.getStartTime(), GATE_EARLY_MINUTES))) {
            return "Too early: starts at " + b.getStartTime();
        }
        if (time.isAfter(b.getEndTime())) return "The booking has ended";
        boolean settled = b.getPaymentStatus() == PaymentStatus.PAID || b.getPaymentStatus() == PaymentStatus.WAIVED
                || b.isPayLater();
        if (!settled) return "Payment is pending";
        return null;
    }

    private void assertBookingCommunity(ResourceBooking booking, Long communityId) {
        if (communityId == null) {
            AccessRules.requirePlatformAdminWithoutSociety("Booking");
            return;
        }
        Long ownerCommunityId = booking.getCommunity() != null ? booking.getCommunity().getId() : null;
        if (!communityId.equals(ownerCommunityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Booking belongs to another community");
        }
    }

    // ── Rating ─────────────────────────────────────────────────────

    @Transactional
    public ResourceBookingResponse rateBooking(Long id, Long userId, int rating, String comment) {
        ResourceBooking booking = bookingRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found: " + id));

        if (!booking.getBookedBy().getId().equals(userId)) {
            throw new IllegalArgumentException("You can only rate your own bookings");
        }

        if (booking.getStatus() != BookingStatus.CHECKED_OUT && booking.getStatus() != BookingStatus.COMPLETED) {
            throw new IllegalStateException("You can only rate completed bookings");
        }

        if (rating < 1 || rating > 5) {
            throw new IllegalArgumentException("Rating must be between 1 and 5");
        }

        booking.setRating(rating);
        booking.setRatingComment(comment);
        booking.setRatedAt(LocalDateTime.now());
        return toResponse(bookingRepo.save(booking));
    }

    // ── Slot Generation ────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<SlotResponse> generateSlots(Long resourceId, LocalDate date) {
        Resource resource = resourceRepo.findById(resourceId)
                .orElseThrow(() -> new IllegalArgumentException("Resource not found: " + resourceId));

        // Check if holiday
        if (holidayRepo.existsByResourceIdAndHolidayDate(resourceId, date)) {
            return List.of(); // No slots on holidays
        }

        // Get schedule for the day of week
        ResourceSchedule schedule = scheduleRepo.findByResourceIdAndDayOfWeek(resourceId, date.getDayOfWeek())
                .orElse(null);

        // Slots the manager set by hand replace the equal slots from opening to closing.
        if (handSlots != null && (schedule == null || schedule.isAvailable())) {
            List<com.manacommunity.api.booking.entity.ResourceSlot> offered = handSlots.forDate(resourceId, date);
            if (!offered.isEmpty()) {
                return slotsFrom(resourceId, date, offered);
            }
        }

        // Determine open/close times
        LocalTime openTime;
        LocalTime closeTime;
        if (schedule != null) {
            if (!schedule.isAvailable()) {
                return List.of(); // Resource not available on this day
            }
            openTime = schedule.getOpenTime() != null ? schedule.getOpenTime() : resource.getOpenTime();
            closeTime = schedule.getCloseTime() != null ? schedule.getCloseTime() : resource.getCloseTime();
        } else {
            openTime = resource.getOpenTime();
            closeTime = resource.getCloseTime();
        }

        if (openTime == null || closeTime == null) {
            return List.of(); // No schedule configured
        }

        int durationMinutes = resource.getBookingDurationMinutes() != null ? resource.getBookingDurationMinutes() : 60;
        int explicitBuffer = resource.getBufferTimeMinutes() != null ? resource.getBufferTimeMinutes() : 0;
        int cleaningBuffer = resource.getCleaningTimeMinutes() != null ? resource.getCleaningTimeMinutes() : 0;
        int bufferMinutes = Math.max(explicitBuffer, cleaningBuffer);
        int slotIncrement = durationMinutes + bufferMinutes;

        if (slotIncrement <= 0) {
            return List.of();
        }

        // Get existing bookings for the date
        List<ResourceBooking> existingBookings = bookingRepo.findByResourceIdAndBookingDateAndStatusInOrderByStartTimeAsc(
                resourceId, date, ACTIVE_STATUSES);

        // Check maintenance windows
        List<ResourceMaintenance> maintenanceWindows = maintenanceRepo.findOverlapping(
                resourceId,
                LocalDateTime.of(date, openTime),
                LocalDateTime.of(date, closeTime));

        List<SlotResponse> slots = new ArrayList<>();
        LocalTime slotStart = openTime;

        while (true) {
            LocalTime slotEnd = slotStart.plusMinutes(durationMinutes);

            // Check if slot exceeds close time (handle midnight crossing)
            if (closeTime.isAfter(openTime)) {
                // Normal case: close time is after open time
                if (slotEnd.isAfter(closeTime)) break;
            } else {
                // Midnight crossing: close time is before open time (e.g., 22:00 - 02:00)
                if (slotStart.isBefore(closeTime) && slotStart.isAfter(openTime)) {
                    // This shouldn't happen in midnight crossing after wrapping
                    break;
                }
                if (slotEnd.isBefore(slotStart) && slotEnd.isAfter(closeTime)) break;
            }

            boolean available = true;
            Long bookingId = null;
            String bookedByName = null;

            // Check against existing bookings
            for (ResourceBooking existing : existingBookings) {
                if (slotStart.isBefore(existing.getEndTime()) && slotEnd.isAfter(existing.getStartTime())) {
                    available = false;
                    bookingId = existing.getId();
                    bookedByName = existing.getBookedBy() != null ? existing.getBookedBy().getFullName() : null;
                    break;
                }
            }

            // Check against maintenance windows
            if (available) {
                LocalDateTime slotStartDt = LocalDateTime.of(date, slotStart);
                LocalDateTime slotEndDt = LocalDateTime.of(date, slotEnd);
                for (ResourceMaintenance maint : maintenanceWindows) {
                    if (slotStartDt.isBefore(maint.getEndDate()) && slotEndDt.isAfter(maint.getStartDate())) {
                        available = false;
                        break;
                    }
                }
            }

            slots.add(SlotResponse.builder()
                    .startTime(slotStart.format(DateTimeFormatter.ISO_LOCAL_TIME))
                    .endTime(slotEnd.format(DateTimeFormatter.ISO_LOCAL_TIME))
                    .available(available)
                    .bookingId(bookingId)
                    .bookedByName(bookedByName)
                    .build());

            slotStart = slotStart.plusMinutes(slotIncrement);

            // Safety: prevent infinite loop for midnight-crossing schedules
            if (slotStart.equals(openTime)) break;
        }

        return slots;
    }

    /** The hand-set slots of a day, each marked free or taken by an existing booking or a maintenance window. */
    private List<SlotResponse> slotsFrom(Long resourceId, LocalDate date, List<com.manacommunity.api.booking.entity.ResourceSlot> offered) {
        List<ResourceBooking> existing = bookingRepo.findByResourceIdAndBookingDateAndStatusInOrderByStartTimeAsc(
                resourceId, date, ACTIVE_STATUSES);
        List<ResourceMaintenance> maintenance = maintenanceRepo.findOverlapping(
                resourceId, LocalDateTime.of(date, LocalTime.MIN), LocalDateTime.of(date, LocalTime.MAX));
        List<SlotResponse> out = new ArrayList<>();
        for (com.manacommunity.api.booking.entity.ResourceSlot slot : offered) {
            boolean available = true;
            Long bookingId = null;
            String bookedBy = null;
            for (ResourceBooking b : existing) {
                if (slot.getStartTime().isBefore(b.getEndTime()) && slot.getEndTime().isAfter(b.getStartTime())) {
                    available = false;
                    bookingId = b.getId();
                    bookedBy = b.getBookedBy() != null ? b.getBookedBy().getFullName() : null;
                    break;
                }
            }
            if (available) {
                LocalDateTime from = LocalDateTime.of(date, slot.getStartTime());
                LocalDateTime to = LocalDateTime.of(date, slot.getEndTime());
                for (ResourceMaintenance m : maintenance) {
                    if (from.isBefore(m.getEndDate()) && to.isAfter(m.getStartDate())) {
                        available = false;
                        break;
                    }
                }
            }
            out.add(SlotResponse.builder()
                    .startTime(slot.getStartTime().format(DateTimeFormatter.ISO_LOCAL_TIME))
                    .endTime(slot.getEndTime().format(DateTimeFormatter.ISO_LOCAL_TIME))
                    .available(available).bookingId(bookingId).bookedByName(bookedBy).build());
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<ResourceBookingResponse> getBookingsByResource(Long resourceId, LocalDate date) {
        return bookingRepo.findByResourceIdAndBookingDateAndStatusInOrderByStartTimeAsc(
                        resourceId, date, ACTIVE_STATUSES)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // ── Private Helpers ────────────────────────────────────────────

    private String generateBookingNumber() {
        String datePart = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String randomPart = UUID.randomUUID().toString().replaceAll("-", "").substring(0, 5).toUpperCase();
        return "BK-" + datePart + "-" + randomPart;
    }

    private BigDecimal calculateTotalAmount(Resource resource, LocalDate bookingDate,
                                            LocalTime startTime, LocalTime endTime, String couponCode) {
        // Get pricing rules for the resource
        List<PricingRule> rules = pricingRepo.findByResourceIdAndIsActiveTrueOrderByPricingTypeAsc(resource.getId());

        BigDecimal baseAmount = BigDecimal.ZERO;
        BigDecimal adjustments = BigDecimal.ZERO;

        // Calculate duration in hours
        long durationMinutes = java.time.Duration.between(startTime, endTime).toMinutes();
        if (durationMinutes <= 0) durationMinutes = 60; // Fallback
        BigDecimal durationHours = BigDecimal.valueOf(durationMinutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);

        for (PricingRule rule : rules) {
            if (!isRuleApplicable(rule, bookingDate)) continue;

            switch (rule.getPricingType()) {
                case BASE_HOURLY:
                    if (rule.getAmount() != null) {
                        baseAmount = rule.getAmount().multiply(durationHours);
                    }
                    break;
                case WEEKEND:
                    if (isWeekend(bookingDate) && rule.getPercentage() != null) {
                        adjustments = adjustments.add(
                                baseAmount.multiply(rule.getPercentage()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
                    }
                    break;
                case PEAK_HOUR:
                    if (isPeakHour(rule, startTime) && rule.getPercentage() != null) {
                        adjustments = adjustments.add(
                                baseAmount.multiply(rule.getPercentage()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
                    }
                    break;
                case FESTIVAL:
                    if (rule.getPercentage() != null) {
                        adjustments = adjustments.add(
                                baseAmount.multiply(rule.getPercentage()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
                    }
                    break;
                default:
                    // TAX, DISCOUNT, SECURITY_DEPOSIT, etc. handled separately
                    break;
            }
        }

        return baseAmount.add(adjustments);
    }

    private BigDecimal calculateDiscount(Coupon coupon, BigDecimal amount) {
        if (coupon.getMaxUses() != null && coupon.getCurrentUses() >= coupon.getMaxUses()) {
            return BigDecimal.ZERO;
        }

        LocalDateTime now = LocalDateTime.now();
        if (coupon.getValidFrom() != null && now.isBefore(coupon.getValidFrom())) {
            return BigDecimal.ZERO;
        }
        if (coupon.getValidTo() != null && now.isAfter(coupon.getValidTo())) {
            return BigDecimal.ZERO;
        }

        if (coupon.getMinBookingAmount() != null && amount.compareTo(coupon.getMinBookingAmount()) < 0) {
            return BigDecimal.ZERO;
        }

        BigDecimal discount;
        if (coupon.getDiscountType() == DiscountType.PERCENTAGE) {
            discount = amount.multiply(coupon.getDiscountValue()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        } else {
            discount = coupon.getDiscountValue();
        }

        // Cap at max discount amount
        if (coupon.getMaxDiscountAmount() != null && discount.compareTo(coupon.getMaxDiscountAmount()) > 0) {
            discount = coupon.getMaxDiscountAmount();
        }

        return discount;
    }

    private void announceDecision(ResourceBooking booking, String outcome, String comments) {
        if (events == null || booking.getBookedBy() == null || booking.getResource() == null) {
            return;
        }
        events.publishEvent(new com.manacommunity.api.notification.resident.ResidentNoticeRequested(
                booking.getBookedBy().getId(),
                booking.getCommunity() != null ? booking.getCommunity().getId() : null,
                "Booking " + outcome,
                "Your booking of " + booking.getResource().getName() + " on " + booking.getBookingDate()
                        + " was " + outcome + (comments == null || comments.isBlank() ? "." : ": " + comments),
                "/bookings"));
    }

    private void validateBusinessRules(Resource resource, AppUser user, int requestedOccurrences) {
        List<BusinessRule> rules = ruleRepo.findByResourceIdAndIsActiveTrue(resource.getId());

        for (BusinessRule rule : rules) {
            if (rule.getRuleType() == RuleType.MAX_BOOKINGS) {
                int maxBookings = resource.getMaxBookingsPerUser() != null ? resource.getMaxBookingsPerUser() : Integer.MAX_VALUE;
                if (rule.getRuleValue() != null) {
                    try {
                        maxBookings = Integer.parseInt(rule.getRuleValue());
                    } catch (NumberFormatException ignored) {
                        // Use resource default
                    }
                }
                long currentBookings = bookingRepo.countByBookedByIdAndResourceIdAndStatusIn(
                        user.getId(), resource.getId(), ACTIVE_STATUSES);
                if (currentBookings + requestedOccurrences > maxBookings) {
                    throw new IllegalStateException(
                            "You have reached the maximum number of active bookings (" + maxBookings + ") for this resource");
                }
            }

            if (rule.getRuleType() == RuleType.CAPACITY_LIMIT) {
                int maxActive = resource.getMaxActiveBookings() != null ? resource.getMaxActiveBookings() : Integer.MAX_VALUE;
                if (rule.getRuleValue() != null) {
                    try {
                        maxActive = Integer.parseInt(rule.getRuleValue());
                    } catch (NumberFormatException ignored) {
                        // Use resource default
                    }
                }
                long activeBookings = bookingRepo.countByBookedByIdAndStatusIn(user.getId(), ACTIVE_STATUSES);
                if (activeBookings + requestedOccurrences > maxActive) {
                    throw new IllegalStateException(
                            "You have reached the maximum number of active bookings (" + maxActive + ") across all resources");
                }
            }
        }

        // Also check resource-level limits even without explicit rules
        if (resource.getMaxBookingsPerUser() != null) {
            long currentBookings = bookingRepo.countByBookedByIdAndResourceIdAndStatusIn(
                    user.getId(), resource.getId(), ACTIVE_STATUSES);
            if (currentBookings + requestedOccurrences > resource.getMaxBookingsPerUser()) {
                throw new IllegalStateException(
                        "You have reached the maximum number of active bookings (" + resource.getMaxBookingsPerUser() + ") for this resource");
            }
        }
    }

    private Resource lockResource(Long resourceId) {
        return resourceRepo.findByIdWithPessimisticLock(resourceId)
                .or(() -> resourceRepo.findById(resourceId))
                .orElseThrow(() -> new IllegalArgumentException("Resource not found: " + resourceId));
    }

    private Resource lockResourceForBooking(Long resourceId) {
        Resource candidate = resourceRepo.findById(resourceId)
                .orElseThrow(() -> new IllegalArgumentException("Resource not found: " + resourceId));
        List<Resource> group = findBookingGroup(candidate);
        if (group.size() <= 1) return lockResource(resourceId);
        return group.stream().filter(resource -> resource.getId().equals(resourceId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Resource is no longer available for booking"));
    }

    private List<Resource> findBookingGroup(Resource resource) {
        if (resource.getBookingGroupKey() == null || resource.getBookingGroupKey().isBlank()) {
            return List.of(resource);
        }
        List<Resource> group = resourceRepo.findByCommunityIdAndBookingGroupKeyAndDeletedFalseOrderByIdAsc(
                resource.getCommunity().getId(), resource.getBookingGroupKey());
        return group.isEmpty() ? List.of(resource) : group;
    }

    private LocalTime addMinutesClampedToDayEnd(LocalTime time, int minutes) {
        if (minutes <= 0) {
            return time;
        }
        LocalTime added = time.plusMinutes(minutes);
        return added.isBefore(time) ? LocalTime.of(23, 59, 59) : added;
    }

    private List<LocalDate> expandRecurrenceDates(LocalDate startDate, String pattern,
                                                    Integer requestedCount, String endDateStr) {
        int maxCount = requestedCount != null && requestedCount > 0
                ? Math.min(requestedCount, MAX_RECURRENCE_OCCURRENCES)
                : (endDateStr != null && !endDateStr.isBlank() ? MAX_RECURRENCE_OCCURRENCES : 4);
        LocalDate endLimit = endDateStr != null && !endDateStr.isBlank() ? LocalDate.parse(endDateStr) : null;

        List<LocalDate> dates = new ArrayList<>();
        LocalDate current = startDate;
        for (int i = 0; i < maxCount; i++) {
            if (endLimit != null && current.isAfter(endLimit)) {
                break;
            }
            dates.add(current);
            current = switch (pattern) {
                case "DAILY" -> current.plusDays(1);
                case "BIWEEKLY" -> current.plusWeeks(2);
                case "MONTHLY" -> current.plusMonths(1);
                default -> current.plusWeeks(1);
            };
        }
        if (dates.isEmpty()) {
            dates.add(startDate);
        }
        return dates;
    }

    private BigDecimal calculateCancellationFee(ResourceBooking booking, boolean adminOverride) {
        if (adminOverride || booking.getTotalAmount() == null || booking.getTotalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        if (booking.getPaymentStatus() != PaymentStatus.PAID) {
            return BigDecimal.ZERO;
        }
        Resource resource = booking.getResource();
        int cutoffHours = resource != null && resource.getCancellationHours() != null ? resource.getCancellationHours() : 0;
        if (cutoffHours <= 0 || booking.getBookingDate() == null || booking.getStartTime() == null) {
            return BigDecimal.ZERO;
        }
        LocalDateTime bookingStart = LocalDateTime.of(booking.getBookingDate(), booking.getStartTime());
        if (LocalDateTime.now().isAfter(bookingStart.minusHours(cutoffHours))) {
            BigDecimal feePct = resource.getLateCancellationFeePercent() != null
                    ? resource.getLateCancellationFeePercent()
                    : new BigDecimal("25.00");
            return booking.getTotalAmount()
                    .multiply(feePct)
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO;
    }

    private BigDecimal calculateRefundAmount(ResourceBooking booking, BigDecimal fee) {
        if (booking.getPaymentStatus() != PaymentStatus.PAID || booking.getTotalAmount() == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal refund = booking.getTotalAmount().subtract(fee != null ? fee : BigDecimal.ZERO);
        return refund.compareTo(BigDecimal.ZERO) > 0 ? refund : BigDecimal.ZERO;
    }

    private Long initiateIdempotentRefundIfEligible(ResourceBooking booking, BigDecimal refundAmount) {
        if (booking.getPaymentOrderId() == null || refundAmount == null || refundAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        if (booking.getPaymentStatus() != PaymentStatus.PAID) {
            return booking.getPaymentOrderId();
        }
        try {
            PaymentOrder refundedOrder = paymentOrderService.initiateRefund(booking.getPaymentOrderId(), refundAmount);
            booking.setPaymentStatus(PaymentStatus.REFUND_PENDING);
            return refundedOrder != null ? refundedOrder.getId() : booking.getPaymentOrderId();
        } catch (IllegalStateException alreadyRefundingOrInvalid) {
            log.info("[BookingRefund] Skipping duplicate refund trigger for booking={} order={}: {}",
                    booking.getId(), booking.getPaymentOrderId(), alreadyRefundingOrInvalid.getMessage());
            booking.setPaymentStatus(PaymentStatus.REFUND_PENDING);
            return booking.getPaymentOrderId();
        }
    }

    private String snapshotState(ResourceBooking b) {
        return String.format(
                "{\"status\":\"%s\",\"paymentStatus\":\"%s\",\"totalAmount\":%s,\"cancellationFee\":%s,\"refundAmount\":%s,\"holdExpiresAt\":\"%s\"}",
                b.getStatus(),
                b.getPaymentStatus(),
                b.getTotalAmount() != null ? b.getTotalAmount().toPlainString() : "null",
                b.getCancellationFee() != null ? b.getCancellationFee().toPlainString() : "null",
                b.getRefundAmount() != null ? b.getRefundAmount().toPlainString() : "null",
                b.getHoldExpiresAt() != null ? b.getHoldExpiresAt().toString() : "null"
        );
    }

    private void recordAudit(ResourceBooking booking, String action, AppUser actor, String reason,
                             String prevState, String newState, Long refundOrderId, BigDecimal refundAmount) {
        if (bookingAuditLogRepo == null) {
            return;
        }
        Long commId = booking.getCommunity() != null ? booking.getCommunity().getId()
                : (booking.getResource() != null && booking.getResource().getCommunity() != null
                        ? booking.getResource().getCommunity().getId() : 0L);
        bookingAuditLogRepo.save(BookingAuditLog.builder()
                .bookingId(booking.getId())
                .bookingNumber(booking.getBookingNumber())
                .communityId(commId)
                .action(action)
                .actorUserId(actor != null ? actor.getId() : null)
                .actorName(actor != null ? actor.getFullName() : "SYSTEM")
                .reason(reason)
                .previousStateJson(prevState)
                .newStateJson(newState)
                .refundOrderId(refundOrderId)
                .refundAmount(refundAmount)
                .build());
    }

    private boolean isRuleApplicable(PricingRule rule, LocalDate bookingDate) {
        if (rule.getValidFrom() != null && bookingDate.isBefore(rule.getValidFrom())) return false;
        if (rule.getValidTo() != null && bookingDate.isAfter(rule.getValidTo())) return false;
        return true;
    }

    private boolean isWeekend(LocalDate date) {
        return date.getDayOfWeek() == java.time.DayOfWeek.SATURDAY
                || date.getDayOfWeek() == java.time.DayOfWeek.SUNDAY;
    }

    private boolean isPeakHour(PricingRule rule, LocalTime startTime) {
        if (rule.getStartTime() == null || rule.getEndTime() == null) return false;
        return !startTime.isBefore(rule.getStartTime()) && startTime.isBefore(rule.getEndTime());
    }

    private ResourceBookingResponse toResponse(ResourceBooking b) {
        List<EquipmentResponse> equipmentList = null;
        List<BookingEquipment> equipment = equipmentRepo.findByBookingId(b.getId());
        if (!equipment.isEmpty()) {
            equipmentList = equipment.stream()
                    .map(e -> EquipmentResponse.builder()
                            .id(e.getId())
                            .resourceId(e.getResource() != null ? e.getResource().getId() : null)
                            .resourceName(e.getResource() != null ? e.getResource().getName() : null)
                            .quantity(e.getQuantity())
                            .notes(e.getNotes())
                            .build())
                    .toList();
        }

        Resource resource = b.getResource();
        return ResourceBookingResponse.builder()
                .id(b.getId())
                .bookingNumber(b.getBookingNumber())
                .resourceId(resource != null ? resource.getId() : null)
                .resourceName(resource != null ? resource.getName() : null)
                .resourceCategory(resource != null && resource.getCategory() != null ? resource.getCategory().getName() : null)
                .bookingDate(b.getBookingDate() != null ? b.getBookingDate().toString() : null)
                .startTime(b.getStartTime() != null ? b.getStartTime().format(DateTimeFormatter.ISO_LOCAL_TIME) : null)
                .endTime(b.getEndTime() != null ? b.getEndTime().format(DateTimeFormatter.ISO_LOCAL_TIME) : null)
                .endDate(b.getEndDate() != null ? b.getEndDate().toString() : null)
                .purpose(b.getPurpose())
                .numberOfGuests(b.getNumberOfGuests())
                .status(b.getStatus() != null ? b.getStatus().name() : null)
                .approvalStatus(b.getApprovalStatus() != null ? b.getApprovalStatus().name() : null)
                .qrCode(b.getQrCode())
                .checkedInAt(formatDt(b.getCheckedInAt()))
                .checkedOutAt(formatDt(b.getCheckedOutAt()))
                .totalAmount(b.getTotalAmount())
                .depositAmount(b.getDepositAmount())
                .taxAmount(b.getTaxAmount())
                .discountAmount(b.getDiscountAmount())
                .paymentOrderId(b.getPaymentOrderId())
                .paymentStatus(b.getPaymentStatus() != null ? b.getPaymentStatus().name() : null)
                .paymentReference(b.getPaymentReference())
                .isRecurring(b.isRecurring())
                .rating(b.getRating())
                .ratingComment(b.getRatingComment())
                .bookedById(b.getBookedBy() != null ? b.getBookedBy().getId() : null)
                .bookedByName(b.getBookedBy() != null ? b.getBookedBy().getFullName() : null)
                .approvedByName(b.getApprovedBy() != null ? b.getApprovedBy().getFullName() : null)
                .cancellationReason(b.getCancellationReason())
                .cancellationFee(b.getCancellationFee())
                .refundAmount(b.getRefundAmount())
                .holdExpiresAt(formatDt(b.getHoldExpiresAt()))
                .payLater(b.isPayLater())
                .termsAcceptedAt(formatDt(b.getTermsAcceptedAt()))
                .parentBookingId(b.getParentBookingId())
                .equipment(equipmentList)
                .createdAt(formatDt(b.getCreatedAt()))
                .updatedAt(formatDt(b.getUpdatedAt()))
                .build();
    }

    private String formatDt(LocalDateTime dt) {
        return dt != null ? dt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : null;
    }

    /**
     * Creates (or retrieves idempotently) an {@code INITIATED} payment order for a resource booking.
     * Uses a deterministic idempotency key per booking so gateway retries remain idempotent.
     */
    @Transactional
    public PaymentOrder initiateBookingPayment(Long bookingId, BigDecimal fee,
                                               Long communityId, Long payerUserId,
                                               PaymentGateway gateway) {
        ResourceBooking booking = bookingRepo.findById(bookingId)
                .orElseThrow(() -> new RuntimeException("Booking not found: " + bookingId));

        if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REJECTED) {
            throw new IllegalStateException("Cannot initiate payment for a cancelled/rejected booking: " + bookingId);
        }

        booking.setTotalAmount(fee);
        booking.setPaymentStatus(PaymentStatus.INITIATED);
        if (booking.getHoldExpiresAt() == null) {
            booking.setHoldExpiresAt(LocalDateTime.now().plusMinutes(DEFAULT_PAYMENT_HOLD_MINUTES));
        }
        bookingRepo.save(booking);

        // Deterministic idempotency key scoped by bookingId (remains stable across network retries)
        String stableIdempotencyKey = "AMENITY-BOOKING-" + bookingId;

        PaymentOrder order = paymentOrderService.createOrder(
                CreatePaymentOrderRequest.builder()
                        .communityId(communityId)
                        .idempotencyKey(stableIdempotencyKey)
                        .gateway(gateway)
                        .referenceType(PaymentReferenceType.AMENITY_BOOKING)
                        .referenceId(bookingId)
                        .payerUserId(payerUserId)
                        .amount(fee)
                        .build());

        booking.setPaymentOrderId(order.getId());
        bookingRepo.save(booking);
        return order;
    }

    /**
     * Scheduled worker releasing expired unpaid payment holds so abandoned checkouts
     * never tie up resource inventory indefinitely.
     */
    @Scheduled(fixedDelayString = "${mana.booking.hold-expiry-poll-ms:60000}")
    @Transactional
    public int expireUnpaidHolds() {
        List<ResourceBooking> expired = bookingRepo.findExpiredUnpaidHolds(LocalDateTime.now());
        int released = 0;
        for (ResourceBooking booking : expired) {
            String prevState = snapshotState(booking);
            booking.setStatus(BookingStatus.CANCELLED);
            booking.setPaymentStatus(PaymentStatus.FAILED);
            booking.setCancellationReason("PAYMENT_HOLD_EXPIRED");
            booking.setCancelledAt(LocalDateTime.now());
            ResourceBooking saved = bookingRepo.save(booking);

            recordAudit(saved, "HOLD_EXPIRED", null, "Unpaid payment hold expired",
                    prevState, snapshotState(saved), null, BigDecimal.ZERO);

            if (waitlistService != null && saved.getResource() != null) {
                waitlistService.notifyNextInWaitlist(saved.getResource().getId(), saved.getBookingDate());
            }
            released++;
        }
        if (released > 0) {
            log.info("[BookingHoldScheduler] Expired {} unpaid temporary booking holds", released);
        }
        return released;
    }

    /**
     * Marks a resource booking's paymentStatus to PAID after gateway capture, safely handling
     * late webhooks that arrive after a payment hold already timed out or was cancelled.
     */
    @Transactional
    public ResourceBooking confirmBookingOnPaymentSuccess(Long bookingId, String paymentNote) {
        ResourceBooking booking = bookingRepo.findById(bookingId)
                .orElseThrow(() -> new RuntimeException("Booking not found: " + bookingId));

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            String prevState = snapshotState(booking);
            // Late payment webhook arrived after hold timeout/cancellation
            Resource resource = booking.getResource() != null ? lockResource(booking.getResource().getId()) : null;
            boolean canRestore = "PAYMENT_HOLD_EXPIRED".equals(booking.getCancellationReason()) && resource != null;

            if (canRestore) {
                int cleaningMins = resource.getCleaningTimeMinutes() != null ? resource.getCleaningTimeMinutes() : 0;
                LocalTime checkEnd = addMinutesClampedToDayEnd(booking.getEndTime(), cleaningMins);
                List<ResourceBooking> conflicts = bookingRepo.findConflicting(
                        resource.getId(), booking.getBookingDate(), booking.getStartTime(), checkEnd);
                int maxSlots = (resource.getMaxCapacity() != null && resource.getMaxCapacity() > 1)
                        ? resource.getMaxCapacity() : 1;

                if (conflicts.size() < maxSlots) {
                    booking.setStatus(booking.getApprovalStatus() == ApprovalStatus.PENDING
                            ? BookingStatus.PENDING : BookingStatus.CONFIRMED);
                    booking.setPaymentStatus(PaymentStatus.PAID);
                    booking.setHoldExpiresAt(null);
                    booking.setCancellationReason(null);
                    booking.setCancelledAt(null);
                    booking.setPaymentNote(paymentNote);
                    ResourceBooking restored = bookingRepo.save(booking);
                    recordAudit(restored, "LATE_PAYMENT_RESTORED", null,
                            "Restored expired hold on late capture while slot remained free",
                            prevState, snapshotState(restored), null, null);
                    return restored;
                }
            }

            // Slot was taken by someone else or manually cancelled -> mark PAID momentarily then auto-refund
            booking.setPaymentStatus(PaymentStatus.PAID);
            BigDecimal refundAmt = booking.getTotalAmount() != null ? booking.getTotalAmount() : BigDecimal.ZERO;
            Long refundOrderId = initiateIdempotentRefundIfEligible(booking, refundAmt);
            booking.setRefundAmount(refundAmt);
            booking.setPaymentNote("LATE_PAYMENT_AUTO_REFUND: " + (paymentNote != null ? paymentNote : ""));
            ResourceBooking saved = bookingRepo.save(booking);
            recordAudit(saved, "LATE_PAYMENT_AUTO_REFUND", null,
                    "Late payment received after slot was taken/cancelled; auto-refund initiated",
                    prevState, snapshotState(saved), refundOrderId, refundAmt);
            return saved;
        }

        booking.setPaymentStatus(PaymentStatus.PAID);
        booking.setHoldExpiresAt(null);
        booking.setPaymentNote(paymentNote);
        return bookingRepo.save(booking);
    }

    /**
     * @deprecated Use {@link #initiateBookingPayment} + gateway flow + {@link #confirmBookingOnPaymentSuccess}.
     * Retained as admin/offline-payment fallback; sets PAID directly for cash/manual collections.
     */
    @Deprecated
    @Transactional
    public ResourceBooking confirmBookingWithPayment(Long bookingId, BigDecimal fee, String paymentNote) {
        return confirmBookingWithPayment(bookingId, fee, paymentNote, null);
    }

    @Deprecated
    @Transactional
    public ResourceBooking confirmBookingWithPayment(Long bookingId, BigDecimal fee, String paymentNote, Long communityId) {
        ResourceBooking booking = bookingRepo.findById(bookingId)
                .orElseThrow(() -> new RuntimeException("Booking not found: " + bookingId));
        assertBookingCommunity(booking, communityId);
        if (fee == null || fee.signum() <= 0) {
            throw new IllegalArgumentException("Collected payment amount must be positive.");
        }
        if (booking.getPaymentStatus() == PaymentStatus.PAID) {
            throw new IllegalStateException("Booking payment has already been recorded.");
        }
        if (booking.getPaymentStatus() != PaymentStatus.PENDING && booking.getPaymentStatus() != PaymentStatus.INITIATED) {
            throw new IllegalStateException("Booking is not awaiting payment.");
        }
        if (booking.getTotalAmount() == null || booking.getTotalAmount().compareTo(fee) != 0) {
            throw new IllegalArgumentException("Collected amount must match the booking total.");
        }
        if (paymentNote == null || paymentNote.isBlank() || paymentNote.length() > 500) {
            throw new IllegalArgumentException("An offline collection reference is required.");
        }
        booking.setPaymentStatus(PaymentStatus.PAID);
        booking.setPaymentNote(paymentNote);
        return bookingRepo.save(booking);
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private FlatBookingLimitService flatLimits;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ResourceSlotService handSlots;

    @Autowired(required = false)
    private AmenityBlockService amenityBlocks;

    /** An amenity with terms is booked only by someone who has accepted them. */
    private static void requireTermsAccepted(Resource resource, ResourceBookingRequest req) {
        String terms = resource.getTermsAndConditions();
        if (terms != null && !terms.isBlank() && !Boolean.TRUE.equals(req.getAcceptedTerms())) {
            throw new IllegalArgumentException("Read and accept the terms of " + resource.getName() + " to book it.");
        }
    }

    /** A resident who keeps cancelling is held to the amenity's monthly limit of cancellations. */
    private void requireCancellationAllowance(Resource resource, AppUser user) {
        int most = resource.getMaxCancellationsPerMonth() == null ? 0 : resource.getMaxCancellationsPerMonth();
        if (most <= 0 || user == null) {
            return;
        }
        java.time.YearMonth month = java.time.YearMonth.now();
        long used = bookingRepo.countByResourceIdAndBookedByIdAndCancelledByResidentTrueAndCancelledAtBetween(
                resource.getId(), user.getId(), month.atDay(1).atStartOfDay(), month.plusMonths(1).atDay(1).atStartOfDay());
        if (used >= most) {
            throw new IllegalStateException("You have cancelled " + used + " booking(s) of " + resource.getName()
                    + " this month, the most allowed. Ask the society office to book for you.");
        }
    }

    /** Pay later holds the booking until the amenity's deadline, but never later than an hour before it starts. */
    static LocalDateTime payLaterDeadline(Resource resource, LocalDate date, LocalTime start, LocalDateTime now) {
        if (!resource.isPaymentRequired() || !resource.isAllowPayLater()) {
            throw new IllegalArgumentException("Pay later is not offered for " + resource.getName() + ".");
        }
        int hours = resource.getPayLaterHours() == null || resource.getPayLaterHours() < 1 ? 24 : resource.getPayLaterHours();
        LocalDateTime lastChance = LocalDateTime.of(date, start).minusHours(1);
        LocalDateTime deadline = now.plusHours(hours).isBefore(lastChance) ? now.plusHours(hours) : lastChance;
        if (!deadline.isAfter(now.plusMinutes(DEFAULT_PAYMENT_HOLD_MINUTES))) {
            throw new IllegalStateException("This booking is too soon to pay later. Pay now to confirm it.");
        }
        return deadline;
    }

    private static int bufferMinutes(Resource resource) {
        return resource.getBufferTimeMinutes() != null && resource.getBufferTimeMinutes() > 0 ? resource.getBufferTimeMinutes() : 0;
    }

    private static LocalTime subtractMinutesClampedToDayStart(LocalTime time, int minutes) {
        int total = time.getHour() * 60 + time.getMinute() - minutes;
        return total <= 0 ? LocalTime.MIN : LocalTime.of(total / 60, total % 60);
    }

    private void requireDuesInOrder(AppUser user, Community community) {
        if (duesRestrictions != null && user != null && community != null) {
            duesRestrictions.requireNotBlocked(community.getId(), user.getId(),
                    com.manacommunity.api.finance.service.DuesRestrictionService.Restricted.AMENITY_BOOKING);
        }
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.DuesRestrictionService duesRestrictions;
}
