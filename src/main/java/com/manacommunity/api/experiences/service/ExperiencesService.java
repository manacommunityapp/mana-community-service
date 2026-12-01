package com.manacommunity.api.experiences.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.experiences.entity.*;
import com.manacommunity.api.experiences.repository.*;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExperiencesService {

    private final ExperienceRepository experienceRepository;
    private final ExperienceBookingRepository bookingRepository;
    private final ExperienceWaitlistRepository waitlistRepository;
    private final ExperienceRefundRepository refundRepository;
    private final ExperienceReviewRepository reviewRepository;
    private final ExperienceUserInterestRepository userInterestRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // ── DTO Records (JSON-compatible with mobile & web clients) ────────────────

    public record ExperienceDto(
        String id, String title, String category, String emoji, String backdropColor,
        String description, String organizerName, boolean organizerVerified,
        String venue, String venueArea, String startDate, String startTime,
        Integer durationMins, boolean isFree, Integer priceIndividual, Integer priceGroup,
        Integer groupMinSize, Integer groupCurrentSize, String groupDeadline,
        String visibility, String communityTag, int capacity, int registeredCount,
        String status, boolean isFeatured, List<String> tags, String ageSuitability,
        String refundPolicy
    ) {}

    public record CreateExperienceRequest(
        String title, String category, String emoji, String backdropColor,
        String description, String venue, String venueArea, String startDate, String startTime,
        Integer durationMins, Boolean isFree, Integer priceIndividual, Integer priceGroup,
        Integer groupMinSize, String visibility, Integer capacity, List<String> tags,
        String ageSuitability, String refundPolicy
    ) {}

    public record BookingDto(
        String bookingId, String experienceId, String experienceTitle,
        String category, String emoji, String backdropColor,
        String ticketType, int attendeeCount, double totalAmount,
        double originalAmount, double discountAmount, String couponCode,
        String status, String bookedAt, String qrData,
        String refundStatus, List<Map<String, Object>> familyMembers
    ) {}

    public record BookRequest(
        String experienceId, String name, String phone, int attendeeCount,
        String ticketType, String couponCode, List<Map<String, Object>> familyMembers
    ) {}

    public record BookResult(
        String bookingId, String upiIntentUrl, double totalAmount, double discountAmount,
        String couponCode, String qrData, String status
    ) {}

    public record CouponResult(
        boolean valid, String code, String discountType, double discountValue,
        double discountAmount, double finalAmount, String message
    ) {}

    public record WaitlistEntryDto(
        String waitlistId, String experienceId, int position,
        String name, String phone, String joinedAt
    ) {}

    public record RefundRequestDto(
        String refundId, String bookingId, String reason, double amountRequested,
        String status, String requestedAt, int estimatedDays
    ) {}

    public record OrganizerReportDto(
        String experienceId, String experienceTitle, String emoji, String backdropColor,
        String startDate, String venue, int capacity, int registeredCount, int checkedInCount,
        double grossRevenue, double platformFee, double netSettlement, double refundsTotal,
        List<Map<String, Object>> ticketBreakdown, int couponUsageCount,
        List<Map<String, Object>> attendees
    ) {}

    public record ReviewDto(
        String reviewId, String experienceId, String reviewerName, String reviewerInitials,
        double rating, String title, String body, String attendedDate,
        String createdAt, int helpfulCount, boolean verifiedAttendee, int photosCount
    ) {}

    public record ReviewRequest(
        String experienceId, String bookingId, String reviewerName, double rating, String title, String body
    ) {}

    public record ItineraryItemDto(
        String experienceId, String experienceTitle, String emoji, String backdropColor,
        String date, String startTime, String venue, String venueArea,
        Double price, boolean isFree, String notes
    ) {}

    private static final Map<String, String> COUPON_CODES = Map.of(
        "MANA10",  "PERCENT:10",
        "FLAT200", "FLAT:200",
        "SAVE50",  "PERCENT:50",
        "WELCOME", "FLAT:100"
    );

    // ── Experiences CRUD & Browse ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ExperienceDto> getExperiences(Long communityId, Boolean featured, String category, String query) {
        List<ExperienceEntity> entities = communityId != null
            ? experienceRepository.findByCommunityIdOrderByStartDateAsc(communityId)
            : experienceRepository.findAll();

        return entities.stream()
            .map(this::toDto)
            .filter(e -> featured == null || !featured || e.isFeatured())
            .filter(e -> category == null || category.isBlank() || e.category().equalsIgnoreCase(category))
            .filter(e -> query == null || query.isBlank()
                || e.title().toLowerCase().contains(query.toLowerCase())
                || (e.description() != null && e.description().toLowerCase().contains(query.toLowerCase()))
                || e.tags().stream().anyMatch(t -> t.toLowerCase().contains(query.toLowerCase())))
            .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ExperienceDto getExperience(String id) {
        ExperienceEntity entity = experienceRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Experience not found: " + id));
        return toDto(entity);
    }

    @Transactional
    public ExperienceDto createExperience(AppUser user, CreateExperienceRequest req) {
        String id = "exp-" + UUID.randomUUID().toString().substring(0, 8);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        String tagsCsv = req.tags() != null ? String.join(",", req.tags()) : "";
        boolean isFree = Boolean.TRUE.equals(req.isFree());

        ExperienceEntity entity = ExperienceEntity.builder()
            .id(id)
            .communityId(communityId)
            .organizerUserId(user.getId())
            .title(req.title() != null ? req.title().trim() : "Community Experience")
            .category(req.category() != null ? req.category().trim().toUpperCase() : "WORKSHOPS")
            .emoji(req.emoji() != null ? req.emoji() : "✨")
            .backdropColor(req.backdropColor() != null ? req.backdropColor() : "#4F46E5")
            .description(req.description())
            .organizerName(user.getFullName() != null ? user.getFullName() : "Community Organizer")
            .organizerVerified(true)
            .venue(req.venue())
            .venueArea(req.venueArea())
            .startDate(req.startDate())
            .startTime(req.startTime())
            .durationMins(req.durationMins() != null ? req.durationMins() : 60)
            .isFree(isFree)
            .priceIndividual(isFree ? null : req.priceIndividual())
            .priceGroup(isFree ? null : req.priceGroup())
            .groupMinSize(req.groupMinSize())
            .groupCurrentSize(0)
            .visibility(req.visibility() != null ? req.visibility() : "OPEN")
            .capacity(req.capacity() != null && req.capacity() > 0 ? req.capacity() : 50)
            .registeredCount(0)
            .status("UPCOMING")
            .isFeatured(false)
            .tagsCsv(tagsCsv)
            .ageSuitability(req.ageSuitability() != null ? req.ageSuitability() : "All ages")
            .refundPolicy(req.refundPolicy() != null ? req.refundPolicy() : "Refundable till 24h before")
            .build();

        return toDto(experienceRepository.save(entity));
    }

    // ── Bookings ───────────────────────────────────────────────────────────────

    @Transactional
    public BookResult bookExperience(AppUser user, BookRequest req) {
        int attendees = Math.max(1, req.attendeeCount());
        ExperienceEntity exp = experienceRepository.findByIdForUpdate(req.experienceId())
            .orElseThrow(() -> new ResourceNotFoundException("Experience not found: " + req.experienceId()));

        int currentReg = exp.getRegisteredCount() != null ? exp.getRegisteredCount() : 0;
        int cap = exp.getCapacity() != null ? exp.getCapacity() : 50;
        if (currentReg + attendees > cap) {
            throw new IllegalStateException("Experience is at full capacity. Please join the waitlist.");
        }

        double perTicket = 0.0;
        if (!Boolean.TRUE.equals(exp.getIsFree())) {
            if ("GROUP".equalsIgnoreCase(req.ticketType()) && exp.getPriceGroup() != null) {
                perTicket = exp.getPriceGroup().doubleValue();
            } else if (exp.getPriceIndividual() != null) {
                perTicket = exp.getPriceIndividual().doubleValue();
            }
        }

        double base = attendees * perTicket;
        CouponResult coupon = req.couponCode() != null && !req.couponCode().isBlank()
            ? validateCoupon(req.couponCode(), base)
            : new CouponResult(false, null, null, 0, 0, base, null);

        double discount = coupon.valid() ? coupon.discountAmount() : 0.0;
        double total = Math.max(0.0, base - discount);

        String bookingId = "EXP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        String qrData = "EXP-QR-" + bookingId;
        String familyJson = null;
        if (req.familyMembers() != null && !req.familyMembers().isEmpty()) {
            try {
                familyJson = objectMapper.writeValueAsString(req.familyMembers());
            } catch (Exception ignored) {}
        }

        ExperienceBookingEntity booking = ExperienceBookingEntity.builder()
            .bookingId(bookingId)
            .experienceId(exp.getId())
            .userId(user.getId())
            .communityId(user.getCommunity() != null ? user.getCommunity().getId() : exp.getCommunityId())
            .residentName(req.name() != null && !req.name().isBlank() ? req.name().trim() : user.getFullName())
            .residentPhone(req.phone() != null && !req.phone().isBlank() ? req.phone().trim() : user.getPhone())
            .ticketType(req.ticketType() != null ? req.ticketType() : "GENERAL")
            .attendeeCount(attendees)
            .totalAmount(BigDecimal.valueOf(total))
            .originalAmount(BigDecimal.valueOf(base))
            .discountAmount(BigDecimal.valueOf(discount))
            .couponCode(coupon.valid() ? coupon.code() : null)
            .status("CONFIRMED")
            .bookedAt(LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
            .qrData(qrData)
            .refundStatus("NONE")
            .checkedIn(false)
            .familyMembersJson(familyJson)
            .build();

        bookingRepository.save(booking);

        exp.setRegisteredCount(currentReg + attendees);
        exp.setUpdatedAt(LocalDateTime.now());
        experienceRepository.save(exp);

        String upi = total > 0
            ? "upi://pay?pa=manaexperiences@ybl&pn=ManaExperiences&am=" + total + "&cu=INR&tn=EXP+" + bookingId
            : null;
        return new BookResult(bookingId, upi, total, discount, booking.getCouponCode(), qrData, "CONFIRMED");
    }

    @Transactional(readOnly = true)
    public List<BookingDto> getMyBookings(AppUser user) {
        List<ExperienceBookingEntity> bookings = bookingRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        Map<String, ExperienceEntity> expCache = new HashMap<>();
        return bookings.stream().map(b -> {
            ExperienceEntity exp = expCache.computeIfAbsent(b.getExperienceId(),
                id -> experienceRepository.findById(id).orElse(null));
            List<Map<String, Object>> family = null;
            if (b.getFamilyMembersJson() != null) {
                try {
                    family = objectMapper.readValue(b.getFamilyMembersJson(), List.class);
                } catch (Exception ignored) {}
            }
            return new BookingDto(
                b.getBookingId(),
                b.getExperienceId(),
                exp != null ? exp.getTitle() : "Community Experience",
                exp != null ? exp.getCategory() : "WORKSHOPS",
                exp != null ? exp.getEmoji() : "✨",
                exp != null ? exp.getBackdropColor() : "#059669",
                b.getTicketType(),
                b.getAttendeeCount(),
                b.getTotalAmount().doubleValue(),
                b.getOriginalAmount().doubleValue(),
                b.getDiscountAmount().doubleValue(),
                b.getCouponCode(),
                b.getStatus(),
                b.getBookedAt(),
                b.getQrData(),
                b.getRefundStatus(),
                family
            );
        }).collect(Collectors.toList());
    }

    @Transactional
    public Map<String, Object> cancelBooking(AppUser user, String bookingId) {
        ExperienceBookingEntity booking = bookingRepository.findByBookingIdAndUserId(bookingId, user.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + bookingId));

        if (!"CANCELLED".equals(booking.getStatus())) {
            booking.setStatus("CANCELLED");
            booking.setUpdatedAt(LocalDateTime.now());
            bookingRepository.save(booking);

            experienceRepository.findByIdForUpdate(booking.getExperienceId()).ifPresent(exp -> {
                int updatedCount = Math.max(0, (exp.getRegisteredCount() != null ? exp.getRegisteredCount() : 0) - booking.getAttendeeCount());
                exp.setRegisteredCount(updatedCount);
                exp.setUpdatedAt(LocalDateTime.now());
                experienceRepository.save(exp);
            });
        }
        return Map.of("success", true, "message", "Booking cancelled successfully");
    }

    // ── Coupons, Waitlist, Refunds, Organizer Reports ─────────────────────────

    public CouponResult validateCoupon(String rawCode, double originalAmount) {
        String code = rawCode != null ? rawCode.trim().toUpperCase() : "";
        if (!COUPON_CODES.containsKey(code)) {
            return new CouponResult(false, code, null, 0, 0, originalAmount, "Invalid coupon code");
        }
        String[] parts = COUPON_CODES.get(code).split(":");
        boolean isPercent = parts[0].equals("PERCENT");
        double value = Double.parseDouble(parts[1]);
        double discountAmt = isPercent ? originalAmount * value / 100.0 : Math.min(value, originalAmount);
        double finalAmt = Math.max(0.0, originalAmount - discountAmt);
        String msg = isPercent ? (int) value + "% off applied!" : "₹" + (int) value + " off applied!";
        return new CouponResult(true, code, parts[0], value, discountAmt, finalAmt, msg);
    }

    @Transactional
    public WaitlistEntryDto joinWaitlist(AppUser user, String experienceId, String name, String phone) {
        long existingCount = waitlistRepository.countByExperienceId(experienceId);
        int position = (int) (existingCount + 1);
        String waitlistId = "WL-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        String joinedAt = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);

        ExperienceWaitlistEntity entry = ExperienceWaitlistEntity.builder()
            .waitlistId(waitlistId)
            .experienceId(experienceId)
            .userId(user != null ? user.getId() : null)
            .position(position)
            .name(name != null && !name.isBlank() ? name.trim() : (user != null ? user.getFullName() : "Resident"))
            .phone(phone != null ? phone.trim() : (user != null ? user.getPhone() : ""))
            .joinedAt(joinedAt)
            .build();
        waitlistRepository.save(entry);

        return new WaitlistEntryDto(waitlistId, experienceId, position, entry.getName(), entry.getPhone(), joinedAt);
    }

    @Transactional
    public RefundRequestDto requestRefund(AppUser user, String bookingId, String reason, double requestedAmount) {
        ExperienceBookingEntity booking = bookingRepository.findByBookingIdAndUserId(bookingId, user.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + bookingId));

        double maxRefund = booking.getTotalAmount() != null ? booking.getTotalAmount().doubleValue() : 0.0;
        double boundedAmount = Math.min(Math.max(0.0, requestedAmount > 0 ? requestedAmount : maxRefund), maxRefund);

        booking.setRefundStatus("REQUESTED");
        booking.setUpdatedAt(LocalDateTime.now());
        bookingRepository.save(booking);

        String refundId = "RFD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        String requestedAt = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);

        ExperienceRefundEntity refund = ExperienceRefundEntity.builder()
            .refundId(refundId)
            .bookingId(bookingId)
            .userId(user.getId())
            .reason(reason)
            .amountRequested(BigDecimal.valueOf(boundedAmount))
            .status("REQUESTED")
            .requestedAt(requestedAt)
            .estimatedDays(5)
            .build();
        refundRepository.save(refund);

        return new RefundRequestDto(refundId, bookingId, reason, boundedAmount, "REQUESTED", requestedAt, 5);
    }

    @Transactional(readOnly = true)
    public List<ExperienceDto> getOrganizerExperiences(AppUser user) {
        List<ExperienceEntity> owned = experienceRepository.findByOrganizerUserIdOrderByCreatedAtDesc(user.getId());
        return owned.stream().map(this::toDto).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public OrganizerReportDto getOrganizerReport(AppUser user, String experienceId) {
        ExperienceEntity exp = experienceRepository.findById(experienceId)
            .orElseThrow(() -> new ResourceNotFoundException("Experience not found: " + experienceId));

        boolean isOwner = Objects.equals(exp.getOrganizerUserId(), user.getId());
        String role = user.getRole() != null ? user.getRole().toUpperCase() : "";
        boolean isAdmin = role.contains("ADMIN") || role.contains("MANAGER");
        if (!isOwner && !isAdmin) {
            throw new AccessDeniedException("Only the event organizer or an admin can view this report.");
        }

        List<ExperienceBookingEntity> bookings = bookingRepository.findByExperienceIdOrderByCreatedAtDesc(experienceId);
        List<ExperienceBookingEntity> activeBookings = bookings.stream()
            .filter(b -> !"CANCELLED".equalsIgnoreCase(b.getStatus()))
            .toList();

        double grossRevenue = activeBookings.stream()
            .mapToDouble(b -> b.getTotalAmount() != null ? b.getTotalAmount().doubleValue() : 0.0)
            .sum();
        double platformFee = Math.round(grossRevenue * 5.0) / 100.0;
        double netSettlement = grossRevenue - platformFee;
        double refundsTotal = bookings.stream()
            .filter(b -> "REQUESTED".equalsIgnoreCase(b.getRefundStatus()) || "PROCESSED".equalsIgnoreCase(b.getRefundStatus()))
            .mapToDouble(b -> b.getTotalAmount() != null ? b.getTotalAmount().doubleValue() : 0.0)
            .sum();

        int registeredCount = activeBookings.stream().mapToInt(b -> b.getAttendeeCount() != null ? b.getAttendeeCount() : 1).sum();
        int checkedInCount = (int) activeBookings.stream().filter(b -> Boolean.TRUE.equals(b.getCheckedIn())).count();
        int couponUsageCount = (int) activeBookings.stream().filter(b -> b.getCouponCode() != null && !b.getCouponCode().isBlank()).count();

        Map<String, List<ExperienceBookingEntity>> byTicket = activeBookings.stream()
            .collect(Collectors.groupingBy(b -> b.getTicketType() != null ? b.getTicketType() : "GENERAL"));
        List<Map<String, Object>> breakdown = byTicket.entrySet().stream()
            .map(e -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("type", e.getKey());
                m.put("count", e.getValue().size());
                m.put("revenue", e.getValue().stream().mapToDouble(b -> b.getTotalAmount() != null ? b.getTotalAmount().doubleValue() : 0.0).sum());
                return m;
            })
            .collect(Collectors.toList());

        List<Map<String, Object>> attendees = bookings.stream().map(b -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("bookingId", b.getBookingId());
            row.put("name", b.getResidentName() != null ? b.getResidentName() : "Resident");
            row.put("phone", b.getResidentPhone() != null ? b.getResidentPhone() : "");
            row.put("ticketType", b.getTicketType());
            row.put("attendeeCount", b.getAttendeeCount());
            row.put("amountPaid", b.getTotalAmount() != null ? b.getTotalAmount().doubleValue() : 0.0);
            row.put("status", b.getStatus());
            row.put("bookedAt", b.getBookedAt());
            row.put("checkedIn", Boolean.TRUE.equals(b.getCheckedIn()));
            row.put("checkedInAt", b.getCheckedInAt());
            row.put("couponUsed", b.getCouponCode());
            row.put("refundStatus", b.getRefundStatus());
            return row;
        }).collect(Collectors.toList());

        return new OrganizerReportDto(
            exp.getId(), exp.getTitle(), exp.getEmoji(), exp.getBackdropColor(),
            exp.getStartDate(), exp.getVenue(),
            exp.getCapacity() != null ? exp.getCapacity() : 0,
            registeredCount, checkedInCount, grossRevenue, platformFee, netSettlement, refundsTotal,
            breakdown, couponUsageCount, attendees
        );
    }

    // ── Reviews & Buddy Interests ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ReviewDto> getReviews(String experienceId) {
        return reviewRepository.findByExperienceIdOrderByCreatedAtDesc(experienceId)
            .stream()
            .map(r -> new ReviewDto(
                r.getReviewId(), r.getExperienceId(), r.getReviewerName(), r.getReviewerInitials(),
                r.getRating(), r.getTitle(), r.getBody(), r.getAttendedDate(), r.getCreatedAt(),
                r.getHelpfulCount(), Boolean.TRUE.equals(r.getVerifiedAttendee()), r.getPhotosCount()
            ))
            .collect(Collectors.toList());
    }

    @Transactional
    public ReviewDto submitReview(AppUser user, ReviewRequest req) {
        String reviewerName = req.reviewerName() != null && !req.reviewerName().isBlank()
            ? req.reviewerName().trim()
            : (user != null && user.getFullName() != null ? user.getFullName() : "Resident");
        String[] parts = reviewerName.split("\\s+");
        String initials = parts.length >= 2
            ? parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1)
            : (reviewerName.length() >= 2 ? reviewerName.substring(0, 2) : "RR");
        String reviewId = "rv-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String today = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);

        ExperienceReviewEntity review = ExperienceReviewEntity.builder()
            .reviewId(reviewId)
            .experienceId(req.experienceId())
            .userId(user != null ? user.getId() : null)
            .reviewerName(reviewerName)
            .reviewerInitials(initials.toUpperCase())
            .rating(req.rating())
            .title(req.title())
            .body(req.body())
            .attendedDate(today)
            .createdAt(today)
            .helpfulCount(0)
            .verifiedAttendee(true)
            .photosCount(0)
            .build();
        reviewRepository.save(review);

        return new ReviewDto(reviewId, req.experienceId(), reviewerName, initials.toUpperCase(),
            req.rating(), req.title(), req.body(), today, today, 0, true, 0);
    }

    @Transactional(readOnly = true)
    public List<String> getUserInterests(AppUser user) {
        return userInterestRepository.findByUserId(user.getId())
            .map(entity -> entity.getInterestsCsv() != null && !entity.getInterestsCsv().isBlank()
                ? Arrays.stream(entity.getInterestsCsv().split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList()
                : Collections.<String>emptyList())
            .orElse(Collections.emptyList());
    }

    @Transactional
    public Map<String, Object> saveUserInterests(AppUser user, List<String> interests) {
        String csv = interests != null ? String.join(",", interests) : "";
        ExperienceUserInterestEntity entity = userInterestRepository.findByUserId(user.getId())
            .orElseGet(() -> ExperienceUserInterestEntity.builder().userId(user.getId()).build());
        entity.setInterestsCsv(csv);
        entity.setUpdatedAt(LocalDateTime.now());
        userInterestRepository.save(entity);
        return Map.of("success", true, "message", "Interests saved");
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getBuddyRecommendations(Long communityId, List<String> interests) {
        Map<String, String> tagToCategory = Map.of(
            "CRICKET", "SPORTS", "SWIMMING", "SPORTS", "BADMINTON", "SPORTS",
            "YOGA", "WORKSHOPS", "FITNESS", "WORKSHOPS", "DANCE", "WORKSHOPS",
            "MOVIES", "MOVIES", "MUSIC", "LIVE_EVENTS",
            "COOKING", "WORKSHOPS", "TREKKING", "OUTINGS"
        );
        Set<String> categories = interests.stream()
            .map(i -> tagToCategory.getOrDefault(i.toUpperCase(), ""))
            .filter(c -> !c.isEmpty())
            .collect(Collectors.toSet());
        Map<String, String> reasons = Map.of(
            "SPORTS", "Matches your sports interest",
            "WORKSHOPS", "Based on your wellness & hobby picks",
            "MOVIES", "Top pick for movie lovers",
            "OUTINGS", "Great for your adventurous spirit"
        );
        return getExperiences(communityId, null, null, null).stream()
            .filter(e -> categories.isEmpty() || categories.contains(e.category()))
            .limit(5)
            .map(e -> Map.of(
                "experience", (Object) e,
                "reason", reasons.getOrDefault(e.category(), "Recommended for you"),
                "matchScore", (Object) (70 + Math.abs(e.id().hashCode() % 28))
            ))
            .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ItineraryItemDto> buildItinerary(Long communityId) {
        return getExperiences(communityId, null, null, null).stream()
            .limit(5)
            .map(e -> new ItineraryItemDto(
                e.id(), e.title(), e.emoji(), e.backdropColor(),
                e.startDate(), e.startTime(), e.venue(), e.venueArea(),
                e.priceIndividual() != null ? e.priceIndividual().doubleValue() : null,
                e.isFree(), e.refundPolicy()
            ))
            .collect(Collectors.toList());
    }

    private ExperienceDto toDto(ExperienceEntity e) {
        List<String> tags = e.getTagsCsv() != null && !e.getTagsCsv().isBlank()
            ? Arrays.stream(e.getTagsCsv().split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList()
            : Collections.emptyList();
        return new ExperienceDto(
            e.getId(), e.getTitle(), e.getCategory(), e.getEmoji(), e.getBackdropColor(),
            e.getDescription(), e.getOrganizerName(), Boolean.TRUE.equals(e.getOrganizerVerified()),
            e.getVenue(), e.getVenueArea(), e.getStartDate(), e.getStartTime(),
            e.getDurationMins(), Boolean.TRUE.equals(e.getIsFree()),
            e.getPriceIndividual(), e.getPriceGroup(),
            e.getGroupMinSize(), e.getGroupCurrentSize(), e.getGroupDeadline(),
            e.getVisibility(), e.getCommunityTag(),
            e.getCapacity() != null ? e.getCapacity() : 50,
            e.getRegisteredCount() != null ? e.getRegisteredCount() : 0,
            e.getStatus(), Boolean.TRUE.equals(e.getIsFeatured()),
            tags, e.getAgeSuitability(), e.getRefundPolicy()
        );
    }
}
