package com.manacommunity.api.academy.service;

import com.manacommunity.api.academy.entity.*;
import com.manacommunity.api.academy.repository.*;
import com.manacommunity.api.education.service.EducationPaymentGatewayAdapter;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.DeliveryStrategy;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AcademyService {

    public record CategoryMeta(String id, String code, String name, String description, String icon, int displayOrder) {}

    public static final List<CategoryMeta> CATEGORY_CATALOG = List.of(
            new CategoryMeta("cat-tech", "TECH", "Technology & Coding", "Software engineering, AI, cloud, web dev & coding workshops", "💻", 1),
            new CategoryMeta("cat-fitness", "FITNESS", "Fitness & Yoga", "Yoga, Zumba, HIIT, aerobics & strength sessions", "🧘", 2),
            new CategoryMeta("cat-kids", "KIDS", "Kids & Teens", "Coding for kids, Vedic math, storytelling, art & robotics", "👶", 3),
            new CategoryMeta("cat-arts", "ARTS", "Arts & Crafts", "Painting, pottery, sketching, DIY crafts & photography", "🎨", 4),
            new CategoryMeta("cat-prof", "PROFESSIONAL", "Professional & Career", "Interview prep, resume building, public speaking & leadership", "💼", 5),
            new CategoryMeta("cat-cooking", "COOKING", "Culinary & Baking", "Baking, gourmet cooking, healthy meal prep & culinary workshops", "🍳", 6),
            new CategoryMeta("cat-music", "MUSIC", "Music & Dance", "Guitar, classical singing, keyboard, salsa & contemporary dance", "🎵", 7),
            new CategoryMeta("cat-sports", "SPORTS", "Sports Coaching", "Chess mastery, cricket coaching, badminton drills & table tennis", "🏏", 8),
            new CategoryMeta("cat-finance", "FINANCE", "Financial Literacy", "Personal budgeting, stock markets, mutual funds & tax planning", "📊", 9),
            new CategoryMeta("cat-lang", "LANGUAGE", "Languages", "Spoken English, Hindi, French & regional conversation clubs", "🗣️", 10),
            new CategoryMeta("cat-acad", "ACADEMIC", "Academic Tutoring", "Math, science, exam prep & peer mentoring sessions", "📚", 11)
    );

    private static final Map<String, String> CATEGORY_ALIASES = Map.ofEntries(
            Map.entry("CAT-TECH", "TECH"),
            Map.entry("TECHNOLOGY", "TECH"),
            Map.entry("CODING", "TECH"),
            Map.entry("CAT-FITNESS", "FITNESS"),
            Map.entry("CAT-KIDS", "KIDS"),
            Map.entry("CAT-ARTS", "ARTS"),
            Map.entry("CAT-PROF", "PROFESSIONAL"),
            Map.entry("CAT-COOKING", "COOKING"),
            Map.entry("CAT-MUSIC", "MUSIC"),
            Map.entry("CAT-SPORTS", "SPORTS"),
            Map.entry("CAT-FINANCE", "FINANCE"),
            Map.entry("CAT-LANG", "LANGUAGE"),
            Map.entry("CAT-ACAD", "ACADEMIC")
    );

    private static final Set<String> VALID_CATEGORY_CODES = CATEGORY_CATALOG.stream()
            .map(CategoryMeta::code)
            .collect(Collectors.toSet());

    private static final Map<String, CategoryMeta> CATEGORY_BY_CODE = CATEGORY_CATALOG.stream()
            .collect(Collectors.toMap(CategoryMeta::code, c -> c));

    private static final Set<String> VALID_PROGRAM_STATUSES = Set.of(
            "PENDING_APPROVAL", "OPEN", "PUBLISHED", "REGISTRATION_OPEN", "FULL", "IN_PROGRESS", "CLOSED", "UPCOMING", "COMPLETED", "CANCELLED"
    );

    private static final Set<String> OPEN_ENROLL_STATUSES = Set.of("OPEN", "PUBLISHED", "REGISTRATION_OPEN");

    private final AcademyProgramRepository programRepo;
    private final AcademyEnrollmentRepository enrollmentRepo;
    private final AcademyProgramSessionRepository sessionRepo;
    private final AcademyInstructorRepository instructorRepo;
    private final AcademyAttendanceRepository attendanceRepo;
    private final AcademyReviewRepository reviewRepo;
    private final AcademyCertificateRepository certificateRepo;

    @Autowired(required = false)
    private JdbcTemplate jdbc;

    @Autowired(required = false)
    private UnifiedNotificationService notifications;

    @Autowired(required = false)
    private EducationPaymentGatewayAdapter paymentGatewayAdapter;

    @Value("${app.academy.qr-secret:mana-academy-qr-signing-key-v1}")
    private String qrSecret = "mana-academy-qr-signing-key-v1";

    private static final long QR_TOKEN_TTL_SECONDS = 900L; // 15 minutes

    // ── Categories ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getCategories(Long communityId) {
        List<AcademyProgram> programs = communityId != null
                ? programRepo.findByCommunityIdOrderByCreatedAtDesc(communityId)
                : List.of();
        Map<String, Long> counts = programs.stream()
                .collect(Collectors.groupingBy(p -> normalizeCategory(p.getCategory()), Collectors.counting()));

        return CATEGORY_CATALOG.stream()
                .filter(c -> c.displayOrder() <= 9)
                .map(c -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", c.id());
                    m.put("code", c.code());
                    m.put("name", c.name());
                    m.put("description", c.description());
                    m.put("icon", c.icon());
                    m.put("displayOrder", c.displayOrder());
                    m.put("active", true);
                    m.put("programCount", counts.getOrDefault(c.code(), 0L));
                    return m;
                })
                .toList();
    }

    // ── Programs & Search ────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getPrograms(Long communityId, Long viewerUserId,
                                                 String category, String status,
                                                 String learningType, String query,
                                                 int page, int size) {
        boundedPage(page, size);
        List<AcademyProgram> raw;
        if (query != null && !query.isBlank()) {
            raw = programRepo.searchInCommunity(communityId, query.trim());
        } else if (category != null && !category.isBlank() && !"ALL".equalsIgnoreCase(category.trim())) {
            String normalized = normalizeCategory(category);
            raw = programRepo.findByCommunityIdOrderByCreatedAtDesc(communityId).stream()
                    .filter(p -> normalizeCategory(p.getCategory()).equals(normalized))
                    .toList();
        } else if (status != null && !status.isBlank()) {
            String normalized = normalizeProgramStatus(status);
            raw = programRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, normalized);
        } else {
            raw = programRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        }

        if (learningType != null && !learningType.isBlank()) {
            String lt = learningType.trim().toUpperCase(Locale.ROOT);
            raw = raw.stream().filter(p -> lt.equalsIgnoreCase(p.getLearningType())).toList();
        }

        int fromIdx = Math.min(page * size, raw.size());
        int toIdx = Math.min(fromIdx + Math.min(size, 100), raw.size());
        List<AcademyProgram> slice = raw.subList(fromIdx, toIdx);
        return toProgramDtos(slice, viewerUserId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getProgram(Long id, Long communityId, Long viewerUserId) {
        AcademyProgram program = programRepo.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        return toProgramDtos(List.of(program), viewerUserId).get(0);
    }

    @Transactional
    public Map<String, Object> createProgram(UserPrincipal principal, Map<String, Object> body, boolean adminCreated) {
        Long communityId = requireCommunity(principal);
        Long userId = principal.getId();

        String title = str(body.get("title"));
        if (title == null || title.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title is required");
        }
        String rawCat = firstNonBlank(str(body.get("category")), str(body.get("categoryCode")), str(body.get("categoryId")));
        String category = normalizeCategory(rawCat);

        Integer capacity = firstPositiveInt(intVal(body.get("maxSeats")), intVal(body.get("capacity")), intVal(body.get("totalSeats")));
        int maxSeats = capacity != null ? capacity : 20;

        BigDecimal fee = firstNonNull(decVal(body.get("fee")), decVal(body.get("price")));
        if (fee == null || fee.signum() < 0) fee = BigDecimal.ZERO;

        String instructorName = firstNonBlank(
                str(body.get("instructorName")),
                resolveUserName(principal),
                "Community Instructor");

        String learningType = firstNonBlank(str(body.get("learningType")), "WORKSHOP").toUpperCase(Locale.ROOT);
        String level = firstNonBlank(str(body.get("level")), "ALL_LEVELS").toUpperCase(Locale.ROOT);
        String mode = firstNonBlank(str(body.get("mode")), "IN_PERSON").toUpperCase(Locale.ROOT);
        LocalDate startDate = parseDate(str(body.get("startDate")));
        LocalDate endDate = parseDate(str(body.get("endDate")));
        String startTime = firstNonBlank(str(body.get("startTime")), "17:00");
        Integer dur = intVal(body.get("durationMinutes"));
        int durationMinutes = (dur != null && dur > 0) ? dur : 60;
        boolean certEnabled = boolVal(body.get("certificateEnabled"), boolVal(body.get("certificateProvided"), false));

        String status = adminCreated ? firstNonBlank(str(body.get("status")), "OPEN") : "OPEN";
        if (!adminCreated) {
            Optional<AcademyInstructor> instrOpt = instructorRepo.findByCommunityIdAndUserId(communityId, userId);
            if (instrOpt.isPresent() && !"APPROVED".equals(instrOpt.get().getStatus())) {
                status = "PENDING_APPROVAL";
            }
        }
        if ("PUBLISHED".equalsIgnoreCase(status)) status = "OPEN";

        String tags = normalizeTagsField(body.get("tags"));
        String prereqs = normalizeTagsField(body.get("prerequisites"));

        AcademyProgram program = programRepo.save(AcademyProgram.builder()
                .communityId(communityId)
                .instructorId(userId)
                .instructorName(instructorName)
                .title(title.trim())
                .summary(str(body.get("summary")))
                .description(str(body.get("description")))
                .category(category)
                .learningType(learningType)
                .level(level)
                .mode(mode)
                .location(firstNonBlank(str(body.get("location")), "Clubhouse"))
                .onlineMeetingUrl(str(body.get("onlineMeetingUrl")))
                .maxSeats(maxSeats)
                .enrolledCount(0)
                .fee(fee)
                .startDate(startDate != null ? startDate : LocalDate.now().plusDays(1))
                .endDate(endDate)
                .startTime(startTime)
                .durationMinutes(durationMinutes)
                .scheduleText(firstNonBlank(str(body.get("scheduleText")),
                        (startDate != null ? startDate.toString() : "Upcoming") + " • " + startTime))
                .prerequisites(prereqs)
                .targetAudience(str(body.get("targetAudience")))
                .tags(tags)
                .coverImageUrl(str(body.get("coverImageUrl")))
                .certificateEnabled(certEnabled)
                .status(normalizeProgramStatus(status))
                .averageRating(new BigDecimal("5.00"))
                .reviewCount(0)
                .build());

        persistProgramSessions(program, body);
        syncInstructorCounts(communityId, userId);

        return toProgramDtos(List.of(program), userId).get(0);
    }

    @Transactional
    public Map<String, Object> updateProgram(Long id, Long communityId, Long viewerUserId, Map<String, Object> body) {
        AcademyProgram program = programRepo.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));

        if (body.containsKey("title")) {
            String t = str(body.get("title"));
            if (t == null || t.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title cannot be blank");
            program.setTitle(t.trim());
        }
        if (body.containsKey("description")) program.setDescription(str(body.get("description")));
        if (body.containsKey("summary")) program.setSummary(str(body.get("summary")));
        if (body.containsKey("category") || body.containsKey("categoryId") || body.containsKey("categoryCode")) {
            program.setCategory(normalizeCategory(firstNonBlank(
                    str(body.get("category")), str(body.get("categoryCode")), str(body.get("categoryId")))));
        }
        if (body.containsKey("instructorName")) program.setInstructorName(str(body.get("instructorName")));
        Integer newSeats = firstPositiveInt(intVal(body.get("maxSeats")), intVal(body.get("capacity")), intVal(body.get("totalSeats")));
        if (newSeats != null) {
            if (newSeats < program.getEnrolledCount()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "maxSeats cannot be lower than current enrollment");
            }
            program.setMaxSeats(newSeats);
        }
        BigDecimal fee = firstNonNull(decVal(body.get("fee")), decVal(body.get("price")));
        if (fee != null) {
            if (fee.signum() < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "fee cannot be negative");
            program.setFee(fee);
        }
        if (body.containsKey("scheduleText")) program.setScheduleText(str(body.get("scheduleText")));
        if (body.containsKey("location")) program.setLocation(str(body.get("location")));
        if (body.containsKey("status")) program.setStatus(normalizeProgramStatus(str(body.get("status"))));

        programRepo.save(program);
        return toProgramDtos(List.of(program), viewerUserId).get(0);
    }

    @Transactional
    public void deleteProgram(Long id, Long communityId) {
        AcademyProgram program = programRepo.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        if (enrollmentRepo.countByProgramIdAndStatusNot(id, "CANCELLED") > 0) {
            program.setStatus("CLOSED");
            programRepo.save(program);
        } else {
            programRepo.delete(program);
        }
    }

    // ── Enrollments & Shared Payment Checkout ────────────────────────────────

    @Transactional(readOnly = true)
    public Map<String, Object> getCheckoutOptions(Long communityId) {
        if (paymentGatewayAdapter == null) {
            return Map.of(
                    "primaryGateway", "CASHFREE",
                    "gatewayOptions", List.of("CASHFREE"),
                    "cashfreeConfigured", false,
                    "razorpayConfigured", false,
                    "manualPaymentEnabled", true,
                    "manualPaymentModes", List.of("UPI", "BANK_TRANSFER", "CASH")
            );
        }
        return paymentGatewayAdapter.resolveCheckoutOptions(communityId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> createProgramPaymentOrder(Long programId, UserPrincipal principal, String requestedProvider) {
        Long communityId = requireCommunity(principal);
        AcademyProgram program = programRepo.findByIdAndCommunityId(programId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        if (!OPEN_ENROLL_STATUSES.contains(program.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Program is not open for enrollment");
        }
        if (program.getFee() == null || program.getFee().signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Program is free and does not require payment");
        }
        if (enrollmentRepo.findByProgramIdAndUserId(programId, principal.getId())
                .filter(e -> !"CANCELLED".equalsIgnoreCase(e.getStatus())).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already enrolled");
        }
        long activeEnrolled = enrollmentRepo.countByProgramIdAndStatusNot(programId, "CANCELLED");
        if (program.getMaxSeats() > 0 && activeEnrolled >= program.getMaxSeats()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Program is full");
        }
        if (paymentGatewayAdapter == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Shared payment gateway adapter is not configured");
        }
        EducationPaymentGatewayAdapter.GatewayOrderResult order = paymentGatewayAdapter.createOrder(
                communityId, 0L, programId, principal.getId(),
                resolveUserEmail(principal), resolveUserPhone(principal),
                program.getFee(), requestedProvider);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("programId", String.valueOf(programId));
        out.put("amount", program.getFee());
        out.put("provider", order.provider());
        out.put("gatewayOrderId", order.gatewayOrderId());
        out.put("paymentSessionId", order.paymentSessionId());
        out.put("gatewayKeyId", order.gatewayKeyId());
        out.put("environment", order.environment());
        return out;
    }

    @Transactional
    public Map<String, Object> enroll(Long programId, UserPrincipal principal, Map<String, Object> body) {
        Long communityId = requireCommunity(principal);
        Long userId = principal.getId();

        AcademyProgram program = programRepo.findForUpdateByIdAndCommunityId(programId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));

        if (!OPEN_ENROLL_STATUSES.contains(program.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Program is not open for enrollment");
        }

        String paymentRef = body != null ? str(body.get("paymentRef")) : null;
        if (program.getFee() != null && program.getFee().signum() > 0) {
            String gwOrderId = body != null ? str(body.get("gatewayOrderId")) : null;
            String gwPaymentId = body != null ? str(body.get("gatewayPaymentId")) : null;
            String gwSig = body != null ? str(body.get("gatewaySignature")) : null;
            String gwProvider = body != null ? str(body.get("gatewayProvider")) : null;
            if (gwOrderId != null && !gwOrderId.isBlank() && paymentGatewayAdapter != null) {
                paymentRef = paymentGatewayAdapter.verifyGatewayPayment(gwProvider, gwOrderId, gwPaymentId, gwSig);
            }
            if (paymentRef == null || paymentRef.isBlank()) {
                throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                        "Payment reference or verified gateway payment is required for paid program enrollment");
            }
        }

        Optional<AcademyEnrollment> existingOpt = enrollmentRepo.findByProgramIdAndUserId(programId, userId);
        if (existingOpt.isPresent() && !"CANCELLED".equalsIgnoreCase(existingOpt.get().getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already enrolled");
        }

        long activeEnrolled = enrollmentRepo.countByProgramIdAndStatusNot(programId, "CANCELLED");
        if (program.getMaxSeats() > 0 && activeEnrolled >= program.getMaxSeats()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Program is full");
        }

        int seatNumber = Math.toIntExact(activeEnrolled + 1);
        String userName = firstNonBlank(body != null ? str(body.get("userName")) : null, resolveUserName(principal), "Resident");
        String tower = firstNonBlank(body != null ? str(body.get("tower")) : null, resolveUserTower(principal), "Tower A");
        String flatNumber = firstNonBlank(body != null ? str(body.get("flatNumber")) : null, resolveUserFlat(principal), "");
        String qrCode = "ACAD-PASS-" + programId + "-" + userId + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);

        AcademyEnrollment enrollment = existingOpt.orElseGet(AcademyEnrollment::new);
        enrollment.setProgramId(programId);
        enrollment.setUserId(userId);
        enrollment.setUserName(userName);
        enrollment.setTower(tower);
        enrollment.setFlatNumber(flatNumber);
        enrollment.setSeatNumber(seatNumber);
        enrollment.setQrPassCode(qrCode);
        enrollment.setAmountPaid(program.getFee() != null ? program.getFee() : BigDecimal.ZERO);
        enrollment.setPaymentRef(paymentRef);
        enrollment.setStatus("CONFIRMED");
        enrollment.setCancelledAt(null);
        try {
            enrollment = enrollmentRepo.save(enrollment);
        } catch (DataIntegrityViolationException dup) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already enrolled in this program");
        }

        int newCount = Math.toIntExact(activeEnrolled + 1);
        program.setEnrolledCount(newCount);
        if (program.getMaxSeats() > 0 && newCount >= program.getMaxSeats()) {
            program.setStatus("FULL");
        }
        programRepo.save(program);
        syncInstructorCounts(communityId, program.getInstructorId());

        return toEnrollmentDto(enrollment, program,
                sessionRepo.findByProgramIdOrderBySessionOrderAsc(programId),
                attendanceRepo.findByEnrollmentIdOrderByCheckInTimeDesc(enrollment.getId()),
                certificateRepo.findByEnrollmentId(enrollment.getId()).orElse(null));
    }

    @Transactional
    public void cancelEnrollment(Long programId, Long userId, Long communityId) {
        AcademyProgram program = programRepo.findForUpdateByIdAndCommunityId(programId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));

        AcademyEnrollment enrollment = enrollmentRepo.findByProgramIdAndUserId(programId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Enrollment not found"));
        if ("CANCELLED".equalsIgnoreCase(enrollment.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Enrollment is already cancelled");
        }

        enrollment.setStatus("CANCELLED");
        enrollment.setCancelledAt(LocalDateTime.now());
        enrollmentRepo.save(enrollment);

        long remaining = enrollmentRepo.countByProgramIdAndStatusNot(programId, "CANCELLED");
        program.setEnrolledCount(Math.toIntExact(remaining));
        if ("FULL".equals(program.getStatus()) && (program.getMaxSeats() == 0 || remaining < program.getMaxSeats())) {
            program.setStatus("OPEN");
        }
        programRepo.save(program);
        syncInstructorCounts(communityId, program.getInstructorId());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> myEnrollments(Long userId, int page, int size) {
        boundedPage(page, size);
        List<AcademyEnrollment> list = enrollmentRepo.findByUserIdOrderByEnrolledAtDesc(userId).stream()
                .filter(e -> !"CANCELLED".equalsIgnoreCase(e.getStatus()))
                .toList();
        if (list.isEmpty()) return List.of();

        int fromIdx = Math.min(page * size, list.size());
        int toIdx = Math.min(fromIdx + Math.min(size, 100), list.size());
        List<AcademyEnrollment> slice = list.subList(fromIdx, toIdx);

        List<Long> progIds = slice.stream().map(AcademyEnrollment::getProgramId).distinct().toList();
        Map<Long, AcademyProgram> progMap = programRepo.findAllById(progIds).stream()
                .collect(Collectors.toMap(AcademyProgram::getId, p -> p));
        Map<Long, List<AcademyProgramSession>> sessMap = sessionRepo.findByProgramIdInOrderBySessionOrderAsc(progIds).stream()
                .collect(Collectors.groupingBy(AcademyProgramSession::getProgramId));

        return slice.stream().map(en -> {
            AcademyProgram p = progMap.get(en.getProgramId());
            List<AcademyProgramSession> sessions = sessMap.getOrDefault(en.getProgramId(), List.of());
            List<AcademyAttendance> att = attendanceRepo.findByEnrollmentIdOrderByCheckInTimeDesc(en.getId());
            AcademyCertificate cert = certificateRepo.findByEnrollmentId(en.getId()).orElse(null);
            return toEnrollmentDto(en, p, sessions, att, cert);
        }).toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getProgramRoster(Long programId, UserPrincipal principal) {
        return getProgramRoster(programId, principal, null);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getProgramRoster(Long programId, UserPrincipal principal, Long requestedSessionId) {
        Long communityId = requireCommunity(principal);
        AcademyProgram program = programRepo.findByIdAndCommunityId(programId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));

        boolean isAdmin = hasAdminAuthority(principal);
        if (!isAdmin && !Objects.equals(program.getInstructorId(), principal.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the program instructor or admin can view roster");
        }

        List<AcademyEnrollment> enrollments = enrollmentRepo.findByProgramIdOrderByEnrolledAtAsc(programId).stream()
                .filter(e -> !"CANCELLED".equalsIgnoreCase(e.getStatus()))
                .toList();
        List<AcademyProgramSession> sessions = sessionRepo.findByProgramIdOrderBySessionOrderAsc(programId);
        List<AcademyAttendance> attendances = attendanceRepo.findByProgramIdOrderByCheckInTimeDesc(programId);
        Long targetSessionId = requestedSessionId != null
                ? requestedSessionId
                : (sessions.isEmpty() ? null : sessions.get(0).getId());
        LocalDate today = LocalDate.now();
        Set<Long> checkedSessionIds = attendances.stream()
                .filter(a -> "PRESENT".equalsIgnoreCase(a.getStatus()) && (
                        targetSessionId != null
                                ? Objects.equals(a.getSessionId(), targetSessionId)
                                : a.getCheckInTime().toLocalDate().equals(today)))
                .map(AcademyAttendance::getEnrollmentId)
                .collect(Collectors.toSet());

        return enrollments.stream()
                .map(e -> {
                    Map<String, Object> dto = toRosterItemDto(e, program, Math.max(1, sessions.size()), checkedSessionIds.contains(e.getId()));
                    if (targetSessionId != null) dto.put("sessionId", String.valueOf(targetSessionId));
                    return dto;
                })
                .toList();
    }

    // ── Instructors ──────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getInstructors(Long communityId, String statusFilter) {
        List<AcademyInstructor> list = (statusFilter != null && !statusFilter.isBlank())
                ? instructorRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, statusFilter.trim().toUpperCase(Locale.ROOT))
                : instructorRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        return list.stream().map(this::toInstructorDto).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getInstructorByUserId(Long communityId, Long userId) {
        AcademyInstructor instr = instructorRepo.findByCommunityIdAndUserId(communityId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor profile not found"));
        return toInstructorDto(instr);
    }

    @Transactional
    public Map<String, Object> applyAsInstructor(UserPrincipal principal, Map<String, Object> body) {
        Long communityId = requireCommunity(principal);
        Long userId = principal.getId();

        Optional<AcademyInstructor> existing = instructorRepo.findByCommunityIdAndUserId(communityId, userId);
        if (existing.isPresent() && !"REJECTED".equalsIgnoreCase(existing.get().getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Instructor profile or active application already exists");
        }

        String fullName = firstNonBlank(
                str(body.get("fullName")), str(body.get("applicantName")), resolveUserName(principal));
        if (fullName == null || fullName.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "fullName is required");
        }
        String skills = firstNonBlank(str(body.get("skills")), str(body.get("proposedSubject")));
        String bio = firstNonBlank(str(body.get("bio")), str(body.get("qualifications")));
        Integer exp = intVal(body.get("experienceYears"));

        AcademyInstructor instructor = existing.orElseGet(AcademyInstructor::new);
        instructor.setCommunityId(communityId);
        instructor.setUserId(userId);
        instructor.setFullName(fullName.trim());
        instructor.setEmail(firstNonBlank(str(body.get("email")), resolveUserEmail(principal)));
        instructor.setPhone(firstNonBlank(str(body.get("phone")), resolveUserPhone(principal)));
        instructor.setProfession(firstNonBlank(str(body.get("profession")), "Community Instructor"));
        instructor.setBio(bio);
        instructor.setProfilePicUrl(str(body.get("profilePicUrl")));
        instructor.setTower(firstNonBlank(str(body.get("tower")), resolveUserTower(principal), "Tower A"));
        instructor.setFlatNumber(firstNonBlank(str(body.get("flatNumber")), resolveUserFlat(principal)));
        instructor.setSkills(skills);
        instructor.setExperienceYears(exp != null ? Math.max(0, exp) : 0);
        instructor.setStatus("APPLIED");
        instructor.setRejectionReason(null);

        String prevStatus = existing.map(AcademyInstructor::getStatus).orElse(null);
        instructor = instructorRepo.save(instructor);
        recordInstructorHistory(instructor.getId(), communityId, prevStatus, "APPLIED", null, userId);
        return toInstructorDto(instructor);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> pendingInstructors(Long communityId) {
        return instructorRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, "APPLIED")
                .stream().map(this::toInstructorDto).toList();
    }

    @Transactional
    public Map<String, Object> updateInstructorStatus(Long instructorId, UserPrincipal principal, String status, String reason) {
        Long communityId = requireCommunity(principal);
        AcademyInstructor instr = instructorRepo.findByIdAndCommunityId(instructorId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor application not found"));

        String prevStatus = instr.getStatus();
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("APPROVED", "REJECTED", "SUSPENDED", "COMMUNITY_VERIFIED").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid instructor status");
        }
        instr.setStatus(normalized);
        if ("APPROVED".equals(normalized)) {
            instr.setApprovedBy(principal.getId());
            instr.setApprovedAt(LocalDateTime.now());
            instr.setRejectionReason(null);
        } else if ("REJECTED".equals(normalized)) {
            instr.setRejectionReason(reason);
        }
        instr = instructorRepo.save(instr);
        recordInstructorHistory(instr.getId(), communityId, prevStatus, normalized, reason, principal.getId());
        notifyInstructorDecision(instr, normalized, reason);
        return toInstructorDto(instr);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> instructorHistory(Long instructorId, UserPrincipal principal) {
        Long communityId = requireCommunity(principal);
        AcademyInstructor instr = instructorRepo.findByIdAndCommunityId(instructorId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor application not found"));
        if (!hasAdminAuthority(principal) && !Objects.equals(instr.getUserId(), principal.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not authorized to inspect instructor approval history");
        }
        if (jdbc == null) return List.of();
        return jdbc.queryForList(
                "SELECT id, instructor_id, community_id, previous_status, new_status, reason, changed_by, changed_at " +
                        "FROM academy_instructor_approval_history WHERE instructor_id = ? AND community_id = ? ORDER BY changed_at DESC, id DESC",
                instructorId, communityId);
    }

    // ── Attendance & Signed Timed QR Check-in ────────────────────────────────

    @Transactional(readOnly = true)
    public Map<String, Object> issueEnrollmentQrToken(Long enrollmentId, UserPrincipal principal, Long requestedSessionId) {
        Long communityId = requireCommunity(principal);
        AcademyEnrollment enrollment = enrollmentRepo.findById(enrollmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Enrollment not found"));
        if ("CANCELLED".equalsIgnoreCase(enrollment.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cancelled enrollments cannot generate QR tokens");
        }
        AcademyProgram program = programRepo.findByIdAndCommunityId(enrollment.getProgramId(), communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        if (!Objects.equals(enrollment.getUserId(), principal.getId())
                && !hasAdminAuthority(principal)
                && !Objects.equals(program.getInstructorId(), principal.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not authorized to issue QR pass for this enrollment");
        }

        List<AcademyProgramSession> sessions = sessionRepo.findByProgramIdOrderBySessionOrderAsc(program.getId());
        Long sessionId = requestedSessionId != null
                ? requestedSessionId
                : (sessions.isEmpty() ? 0L : sessions.get(0).getId());
        if (requestedSessionId != null && sessions.stream().noneMatch(s -> Objects.equals(s.getId(), requestedSessionId))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Session does not belong to enrolled program");
        }

        long exp = Instant.now().getEpochSecond() + QR_TOKEN_TTL_SECONDS;
        String token = signEnrollmentQrPayload(enrollment.getId(), sessionId, exp);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enrollmentId", String.valueOf(enrollment.getId()));
        out.put("programId", String.valueOf(program.getId()));
        out.put("sessionId", String.valueOf(sessionId));
        out.put("token", token);
        out.put("expiresAt", Instant.ofEpochSecond(exp).toString());
        out.put("expiresEpochSec", exp);
        out.put("ttlSeconds", QR_TOKEN_TTL_SECONDS);
        return out;
    }

    @Transactional
    public Map<String, Object> checkInByToken(UserPrincipal principal, Map<String, Object> body) {
        Long communityId = requireCommunity(principal);
        String token = body != null ? str(body.get("token")) : null;
        Long enrollmentId = body != null ? longVal(body.get("enrollmentId")) : null;
        Long requestedSessionId = body != null ? longVal(body.get("sessionId")) : null;
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Signed QR token is required");
        }
        String trimmedToken = token.trim();
        if ("MANUAL".equalsIgnoreCase(trimmedToken)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Static MANUAL check-in is disabled; use a valid signed QR token");
        }

        AcademyEnrollment enrollment;
        Long sessionId = requestedSessionId;
        long nowEpoch = Instant.now().getEpochSecond();

        if (trimmedToken.startsWith("ACAD1.")) {
            String[] parts = trimmedToken.split("\\.");
            if (parts.length != 5) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed signed QR token");
            }
            long tokEnrollmentId, tokSessionId, tokExp;
            try {
                tokEnrollmentId = Long.parseLong(parts[1]);
                tokSessionId = Long.parseLong(parts[2]);
                tokExp = Long.parseLong(parts[3]);
            } catch (NumberFormatException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid QR token payload");
            }
            String expectedSig = hmacSha256Hex("ACAD1." + tokEnrollmentId + "." + tokSessionId + "." + tokExp);
            if (!MessageDigest.isEqual(expectedSig.getBytes(StandardCharsets.UTF_8), parts[4].getBytes(StandardCharsets.UTF_8))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid QR token signature");
            }
            if (nowEpoch > tokExp) {
                throw new ResponseStatusException(HttpStatus.GONE, "QR token expired — refresh your session pass and retry");
            }
            if (enrollmentId != null && !Objects.equals(enrollmentId, tokEnrollmentId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "QR token does not match supplied enrollment");
            }
            enrollment = enrollmentRepo.findById(tokEnrollmentId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Enrollment not found"));
            if (sessionId == null && tokSessionId > 0) sessionId = tokSessionId;
        } else {
            Optional<AcademyProgramSession> sOpt = sessionRepo.findByQrCheckInToken(trimmedToken);
            if (sOpt.isPresent()) {
                sessionId = sOpt.get().getId();
                Long targetPid = sOpt.get().getProgramId();
                enrollment = enrollmentId != null
                        ? enrollmentRepo.findById(enrollmentId)
                                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Enrollment not found"))
                        : enrollmentRepo.findByProgramIdAndUserId(targetPid, principal.getId())
                                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No active enrollment for session"));
            } else {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or unsigned QR token — generate a signed timed QR pass");
            }
        }

        if ("CANCELLED".equalsIgnoreCase(enrollment.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cancelled enrollment cannot check in");
        }
        AcademyProgram program = programRepo.findByIdAndCommunityId(enrollment.getProgramId(), communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));

        if (!Objects.equals(enrollment.getUserId(), principal.getId())
                && !hasAdminAuthority(principal)
                && !Objects.equals(program.getInstructorId(), principal.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not authorized to check in this enrollment");
        }

        if (sessionId == null || sessionId <= 0) {
            List<AcademyProgramSession> sessions = sessionRepo.findByProgramIdOrderBySessionOrderAsc(program.getId());
            if (!sessions.isEmpty()) sessionId = sessions.get(0).getId();
        }

        // Duplicate check-in prevention for same enrollment + session
        if (sessionId != null && sessionId > 0) {
            Optional<AcademyAttendance> duplicate = attendanceRepo.findFirstByEnrollmentIdAndSessionIdOrderByIdDesc(enrollment.getId(), sessionId);
            if (duplicate.isPresent() && "PRESENT".equalsIgnoreCase(duplicate.get().getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Duplicate check-in blocked: attendance already verified for this session");
            }
        }

        AcademyAttendance attendance;
        try {
            attendance = recordAttendanceRecord(
                    communityId, program, enrollment, sessionId, principal.getId(), "QR_SCAN", "PRESENT");
        } catch (DataIntegrityViolationException dup) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Duplicate check-in blocked: attendance already verified for this session");
        }

        Map<String, Object> out = new LinkedHashMap<>(toAttendanceDto(attendance));
        out.put("success", true);
        out.put("message", "Checked in for " + program.getTitle());
        return out;
    }

    @Transactional
    public Map<String, Object> markSessionAttendance(Long sessionId, UserPrincipal principal, Map<String, Object> body) {
        Long communityId = requireCommunity(principal);
        AcademyProgramSession session = sessionRepo.findById(sessionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Program session not found"));
        AcademyProgram program = programRepo.findByIdAndCommunityId(session.getProgramId(), communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        if (!hasAdminAuthority(principal) && !Objects.equals(program.getInstructorId(), principal.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the program instructor or admin can mark session attendance");
        }

        Long targetUserId = firstNonNull(longVal(body.get("userId")), principal.getId());
        AcademyEnrollment enrollment = enrollmentRepo.findByProgramIdAndUserId(program.getId(), targetUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Enrollment not found for learner"));

        String checkInMethod = firstNonBlank(str(body.get("checkInMethod")), "INSTRUCTOR_ROSTER");
        String status = firstNonBlank(str(body.get("status")), "PRESENT").toUpperCase(Locale.ROOT);
        AcademyAttendance saved = recordAttendanceRecord(
                communityId, program, enrollment, session.getId(), principal.getId(), checkInMethod, status);
        return toAttendanceDto(saved);
    }

    @Transactional
    public Map<String, Object> toggleAttendeeAttendance(Long enrollmentId, UserPrincipal principal) {
        return toggleAttendeeAttendance(enrollmentId, principal, null);
    }

    @Transactional
    public Map<String, Object> toggleAttendeeAttendance(Long enrollmentId, UserPrincipal principal, Long requestedSessionId) {
        Long communityId = requireCommunity(principal);
        AcademyEnrollment enrollment = enrollmentRepo.findById(enrollmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Enrollment not found"));
        AcademyProgram program = programRepo.findByIdAndCommunityId(enrollment.getProgramId(), communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));

        if (!hasAdminAuthority(principal) && !Objects.equals(program.getInstructorId(), principal.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only program instructor or admin can toggle attendance");
        }

        List<AcademyProgramSession> sessions = sessionRepo.findByProgramIdOrderBySessionOrderAsc(program.getId());
        Long sessionId = requestedSessionId != null
                ? requestedSessionId
                : (sessions.isEmpty() ? null : sessions.get(0).getId());
        if (requestedSessionId != null && sessions.stream().noneMatch(s -> Objects.equals(s.getId(), requestedSessionId))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Session does not belong to program");
        }

        LocalDate today = LocalDate.now();
        Optional<AcademyAttendance> existingTarget = sessionId != null
                ? attendanceRepo.findFirstByEnrollmentIdAndSessionIdOrderByIdDesc(enrollmentId, sessionId)
                : attendanceRepo.findByEnrollmentIdOrderByCheckInTimeDesc(enrollmentId).stream()
                        .filter(a -> a.getCheckInTime().toLocalDate().equals(today))
                        .findFirst();

        boolean nowPresent;
        if (existingTarget.isPresent()) {
            AcademyAttendance att = existingTarget.get();
            nowPresent = !"PRESENT".equalsIgnoreCase(att.getStatus());
            att.setStatus(nowPresent ? "PRESENT" : "ABSENT");
            att.setMarkedBy(principal.getId());
            attendanceRepo.save(att);
        } else {
            recordAttendanceRecord(communityId, program, enrollment, sessionId, principal.getId(), "INSTRUCTOR_ROSTER", "PRESENT");
            nowPresent = true;
        }

        recountEnrollmentAttendance(enrollment);
        Map<String, Object> out = toRosterItemDto(enrollment, program, Math.max(1, sessions.size()), nowPresent);
        if (sessionId != null) out.put("sessionId", String.valueOf(sessionId));
        return out;
    }

    // ── Reviews ──────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getProgramReviews(Long programId, Long communityId) {
        programRepo.findByIdAndCommunityId(programId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        return reviewRepo.findByProgramIdOrderByCreatedAtDesc(programId)
                .stream().map(this::toReviewDto).toList();
    }

    @Transactional
    public Map<String, Object> submitReview(Long programId, UserPrincipal principal, Map<String, Object> body) {
        Long communityId = requireCommunity(principal);
        Long userId = principal.getId();
        AcademyProgram program = programRepo.findByIdAndCommunityId(programId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));

        Integer rating = intVal(body.get("overallRating"));
        if (rating == null || rating < 1 || rating > 5) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "overallRating must be between 1 and 5");
        }

        AcademyReview review = reviewRepo.findByProgramIdAndUserId(programId, userId)
                .orElseGet(AcademyReview::new);
        review.setCommunityId(communityId);
        review.setProgramId(programId);
        review.setInstructorId(program.getInstructorId());
        review.setUserId(userId);
        review.setUserName(firstNonBlank(str(body.get("userName")), resolveUserName(principal), "Resident"));
        review.setOverallRating(rating);
        review.setInstructorRating(intVal(body.get("instructorRating")));
        review.setContentRating(intVal(body.get("contentRating")));
        review.setReviewComment(str(body.get("reviewComment")));
        review.setWouldRecommend(boolVal(body.get("wouldRecommend"), true));
        review = reviewRepo.save(review);

        recomputeRatings(communityId, program);
        return toReviewDto(review);
    }

    // ── Certificates ─────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getMyCertificates(Long userId) {
        return certificateRepo.findByUserIdAndRevokedFalseOrderByIssueDateDesc(userId)
                .stream().map(this::toCertificateDto).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getCertificate(Long certId, Long communityId) {
        AcademyCertificate cert = certificateRepo.findByIdAndCommunityId(certId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Certificate not found"));
        return toCertificateDto(cert);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> verifyCertificate(String hashOrNumber) {
        AcademyCertificate cert = certificateRepo.findByVerificationHash(hashOrNumber)
                .or(() -> certificateRepo.findByCertificateNumber(hashOrNumber))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Certificate not found"));
        Map<String, Object> out = new LinkedHashMap<>(toCertificateDto(cert));
        out.put("valid", !cert.isRevoked());
        return out;
    }

    @Transactional
    public List<Map<String, Object>> issueProgramCertificates(Long programId, UserPrincipal principal) {
        Long communityId = requireCommunity(principal);
        AcademyProgram program = programRepo.findByIdAndCommunityId(programId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        if (!hasAdminAuthority(principal) && !Objects.equals(program.getInstructorId(), principal.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the instructor or admin can issue certificates");
        }

        List<AcademyEnrollment> enrollments = enrollmentRepo.findByProgramIdOrderByEnrolledAtAsc(programId).stream()
                .filter(e -> !"CANCELLED".equalsIgnoreCase(e.getStatus()))
                .filter(e -> "ATTENDED".equalsIgnoreCase(e.getStatus())
                        || "COMPLETED".equalsIgnoreCase(e.getStatus())
                        || e.getAttendanceCount() > 0)
                .toList();

        CategoryMeta catMeta = CATEGORY_BY_CODE.get(normalizeCategory(program.getCategory()));
        String categoryName = catMeta != null ? catMeta.name() : program.getCategory();
        List<Map<String, Object>> issued = new ArrayList<>();

        for (AcademyEnrollment en : enrollments) {
            Optional<AcademyCertificate> existing = certificateRepo.findByEnrollmentId(en.getId());
            if (existing.isPresent()) {
                issued.add(toCertificateDto(existing.get()));
                continue;
            }
            String certNum = "ACAD-" + programId + "-" + en.getId() + "-" + LocalDate.now().getYear();
            String hash = sha256Hex(certNum + "|" + communityId + "|" + en.getUserId() + "|" + programId);
            AcademyCertificate cert = certificateRepo.save(AcademyCertificate.builder()
                    .communityId(communityId)
                    .certificateNumber(certNum)
                    .programId(programId)
                    .enrollmentId(en.getId())
                    .programTitle(program.getTitle())
                    .categoryName(categoryName)
                    .instructorName(program.getInstructorName())
                    .userId(en.getUserId())
                    .userName(firstNonBlank(en.getUserName(), "Resident Learner"))
                    .recipientFlat(firstNonBlank(en.getFlatNumber(), en.getTower(), ""))
                    .gradeScore("COMPLETED")
                    .skillsAcquired(program.getTags())
                    .verificationHash(hash)
                    .issueDate(LocalDate.now())
                    .build());
            en.setStatus("COMPLETED");
            enrollmentRepo.save(en);
            issued.add(toCertificateDto(cert));
        }

        program.setCertificateEnabled(true);
        programRepo.save(program);
        return issued;
    }

    // ── Teaching Dashboard & Admin Stats ─────────────────────────────────────

    @Transactional(readOnly = true)
    public Map<String, Object> teachingDashboard(UserPrincipal principal) {
        Long instructorId = requireUser(principal);
        Long communityId = requireCommunity(principal);
        List<AcademyProgram> programs = programRepo.findByCommunityIdAndInstructorIdOrderByCreatedAtDesc(communityId, instructorId);

        long activeWorkshops = programs.stream()
                .filter(p -> OPEN_ENROLL_STATUSES.contains(p.getStatus()))
                .count();
        long completedWorkshops = programs.stream()
                .filter(p -> "COMPLETED".equalsIgnoreCase(p.getStatus()))
                .count();
        long students = programs.stream().mapToLong(AcademyProgram::getEnrolledCount).sum();

        List<Long> progIds = programs.stream().map(AcademyProgram::getId).toList();
        List<AcademyEnrollment> enrollments = progIds.isEmpty() ? List.of() : enrollmentRepo.findByProgramIdInOrderByEnrolledAtDesc(progIds);
        BigDecimal gross = enrollments.stream()
                .filter(e -> !"CANCELLED".equalsIgnoreCase(e.getStatus()))
                .map(e -> e.getAmountPaid() != null ? e.getAmountPaid() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<Long, AcademyProgram> progMap = programs.stream().collect(Collectors.toMap(AcademyProgram::getId, p -> p));
        LocalDate today = LocalDate.now();
        List<Map<String, Object>> attendees = enrollments.stream()
                .filter(e -> !"CANCELLED".equalsIgnoreCase(e.getStatus()))
                .map(e -> {
                    AcademyProgram p = progMap.get(e.getProgramId());
                    boolean todayPresent = attendanceRepo.findByEnrollmentIdOrderByCheckInTimeDesc(e.getId()).stream()
                            .anyMatch(a -> "PRESENT".equalsIgnoreCase(a.getStatus()) && a.getCheckInTime().toLocalDate().equals(today));
                    return toRosterItemDto(e, p, 1, todayPresent);
                })
                .toList();

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalGrossRevenue", gross);
        stats.put("platformFeeAmount", BigDecimal.ZERO);
        stats.put("netPayoutAmount", gross);
        stats.put("pendingPayout", BigDecimal.ZERO);
        stats.put("totalLearnersTaught", students);
        stats.put("activeWorkshopsCount", activeWorkshops);
        stats.put("completedWorkshopsCount", completedWorkshops);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("activeWorkshops", activeWorkshops);
        result.put("totalStudents", students);
        result.put("stats", stats);
        result.put("hostedPrograms", toProgramDtos(programs, instructorId));
        result.put("attendees", attendees);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> adminStats(Long communityId) {
        long totalPrograms = programRepo.countByCommunityId(communityId);
        long activePrograms = programRepo.countByCommunityIdAndStatus(communityId, "OPEN");
        long totalEnrollments = enrollmentRepo.countForCommunity(communityId);
        long verifiedInstructors = instructorRepo.countByCommunityIdAndStatus(communityId, "APPROVED");
        long pendingInstructors = instructorRepo.countByCommunityIdAndStatus(communityId, "APPLIED");
        long pendingPrograms = programRepo.countByCommunityIdAndStatus(communityId, "PENDING_APPROVAL");
        long certificatesIssued = certificateRepo.countByCommunityIdAndRevokedFalse(communityId);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalPrograms", totalPrograms);
        stats.put("activePrograms", activePrograms);
        stats.put("totalActiveWorkshops", activePrograms);
        stats.put("totalResidentFaculty", verifiedInstructors);
        stats.put("totalEnrollments", totalEnrollments);
        stats.put("totalCertificatesIssued", certificatesIssued);
        stats.put("grossRevenueGmv", 0);
        stats.put("communityFundContribution", 0);
        stats.put("pendingInstructorApplications", pendingInstructors);
        stats.put("pendingProgramApprovals", pendingPrograms);
        return stats;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> pendingPrograms(Long communityId, Long viewerUserId) {
        List<AcademyProgram> list = programRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, "PENDING_APPROVAL");
        return toProgramDtos(list, viewerUserId);
    }

    @Transactional
    public Map<String, Object> approveOrRejectProgram(Long id, Long communityId, boolean approve) {
        AcademyProgram program = programRepo.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        if (!"PENDING_APPROVAL".equals(program.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Program is not pending approval");
        }
        program.setStatus(approve ? "OPEN" : "CLOSED");
        programRepo.save(program);
        syncInstructorCounts(communityId, program.getInstructorId());
        return Map.of("success", true, "programId", id, "status", program.getStatus());
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private void persistProgramSessions(AcademyProgram program, Map<String, Object> body) {
        Object rawSessions = body.get("sessions");
        if (!(rawSessions instanceof List<?> list) || list.isEmpty()) {
            rawSessions = body.get("syllabus");
        }
        List<AcademyProgramSession> toSave = new ArrayList<>();
        if (rawSessions instanceof List<?> list && !list.isEmpty()) {
            int order = 1;
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> m)) continue;
                String sTitle = str(m.get("title"));
                if (sTitle == null || sTitle.isBlank()) sTitle = program.getTitle() + " - Session " + order;
                Integer sOrder = firstPositiveInt(intVal(m.get("sessionOrder")), intVal(m.get("sessionNumber")));
                LocalDate sDate = parseDate(str(m.get("sessionDate")));
                toSave.add(AcademyProgramSession.builder()
                        .programId(program.getId())
                        .sessionOrder(sOrder != null ? sOrder : order)
                        .title(sTitle.trim())
                        .description(str(m.get("description")))
                        .sessionDate(sDate != null ? sDate : program.getStartDate())
                        .startTime(firstNonBlank(str(m.get("startTime")), program.getStartTime()))
                        .endTime(str(m.get("endTime")))
                        .location(firstNonBlank(str(m.get("location")), program.getLocation()))
                        .meetingLink(firstNonBlank(str(m.get("meetingLink")), program.getOnlineMeetingUrl()))
                        .qrCheckInToken("SESS-" + program.getId() + "-" + order + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT))
                        .build());
                order++;
            }
        }
        if (toSave.isEmpty()) {
            toSave.add(AcademyProgramSession.builder()
                    .programId(program.getId())
                    .sessionOrder(1)
                    .title(program.getTitle() + " - Session 1")
                    .description(program.getSummary())
                    .sessionDate(program.getStartDate())
                    .startTime(program.getStartTime())
                    .location(program.getLocation())
                    .meetingLink(program.getOnlineMeetingUrl())
                    .qrCheckInToken("SESS-" + program.getId() + "-1-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT))
                    .build());
        }
        sessionRepo.saveAll(toSave);
    }

    private AcademyAttendance recordAttendanceRecord(Long communityId, AcademyProgram program, AcademyEnrollment enrollment,
                                                     Long sessionId, Long markedBy, String method, String status) {
        Optional<AcademyAttendance> existing = sessionId != null
                ? attendanceRepo.findFirstByEnrollmentIdAndSessionIdOrderByIdDesc(enrollment.getId(), sessionId)
                : Optional.empty();
        AcademyAttendance att = existing.orElseGet(AcademyAttendance::new);
        att.setCommunityId(communityId);
        att.setProgramId(program.getId());
        att.setSessionId(sessionId);
        att.setEnrollmentId(enrollment.getId());
        att.setUserId(enrollment.getUserId());
        att.setUserName(enrollment.getUserName());
        att.setStatus(status);
        att.setCheckInMethod(method);
        att.setCheckInTime(LocalDateTime.now());
        att.setMarkedBy(markedBy);
        att = attendanceRepo.save(att);

        recountEnrollmentAttendance(enrollment);
        return att;
    }

    private void recountEnrollmentAttendance(AcademyEnrollment enrollment) {
        long count = attendanceRepo.countByEnrollmentIdAndStatus(enrollment.getId(), "PRESENT");
        enrollment.setAttendanceCount(Math.toIntExact(count));
        if (count > 0 && "CONFIRMED".equalsIgnoreCase(enrollment.getStatus())) {
            enrollment.setStatus("ATTENDED");
        }
        enrollmentRepo.save(enrollment);
    }

    private void recomputeRatings(Long communityId, AcademyProgram program) {
        List<AcademyReview> reviews = reviewRepo.findByProgramIdOrderByCreatedAtDesc(program.getId());
        double avg = reviews.stream().mapToInt(AcademyReview::getOverallRating).average().orElse(5.0);
        program.setAverageRating(BigDecimal.valueOf(avg).setScale(2, RoundingMode.HALF_UP));
        program.setReviewCount(reviews.size());
        programRepo.save(program);

        if (program.getInstructorId() != null) {
            instructorRepo.findByCommunityIdAndUserId(communityId, program.getInstructorId()).ifPresent(instr -> {
                List<AcademyReview> instrReviews = reviewRepo.findByInstructorIdOrderByCreatedAtDesc(instr.getUserId());
                double iAvg = instrReviews.stream().mapToInt(AcademyReview::getOverallRating).average().orElse(5.0);
                instr.setAverageRating(BigDecimal.valueOf(iAvg).setScale(2, RoundingMode.HALF_UP));
                instr.setReviewCount(instrReviews.size());
                instructorRepo.save(instr);
            });
        }
    }

    private void syncInstructorCounts(Long communityId, Long userId) {
        if (userId == null) return;
        instructorRepo.findByCommunityIdAndUserId(communityId, userId).ifPresent(instr -> {
            List<AcademyProgram> progs = programRepo.findByCommunityIdAndInstructorIdOrderByCreatedAtDesc(communityId, userId);
            int learners = progs.stream().mapToInt(AcademyProgram::getEnrolledCount).sum();
            instr.setTotalSessions(progs.size());
            instr.setTotalLearners(learners);
            instructorRepo.save(instr);
        });
    }

    private List<Map<String, Object>> toProgramDtos(List<AcademyProgram> programs, Long viewerUserId) {
        if (programs.isEmpty()) return List.of();
        List<Long> ids = programs.stream().map(AcademyProgram::getId).toList();
        Map<Long, List<AcademyProgramSession>> sessMap = sessionRepo.findByProgramIdInOrderBySessionOrderAsc(ids).stream()
                .collect(Collectors.groupingBy(AcademyProgramSession::getProgramId));
        Set<Long> enrolledProgIds = viewerUserId != null
                ? enrollmentRepo.findByUserIdOrderByEnrolledAtDesc(viewerUserId).stream()
                        .filter(e -> !"CANCELLED".equalsIgnoreCase(e.getStatus()))
                        .map(AcademyEnrollment::getProgramId)
                        .collect(Collectors.toSet())
                : Set.of();

        return programs.stream().map(p -> {
            String catCode = normalizeCategory(p.getCategory());
            CategoryMeta meta = CATEGORY_BY_CODE.get(catCode);
            List<AcademyProgramSession> sessions = sessMap.getOrDefault(p.getId(), List.of());
            int maxSeats = Math.max(0, p.getMaxSeats());
            int available = maxSeats > 0 ? Math.max(0, maxSeats - p.getEnrolledCount()) : 0;
            boolean isFull = maxSeats > 0 && p.getEnrolledCount() >= maxSeats;
            BigDecimal fee = p.getFee() != null ? p.getFee() : BigDecimal.ZERO;

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", String.valueOf(p.getId()));
            m.put("communityId", String.valueOf(p.getCommunityId()));
            m.put("instructorId", p.getInstructorId() != null ? String.valueOf(p.getInstructorId()) : "");
            m.put("instructorName", firstNonBlank(p.getInstructorName(), "Community Instructor"));
            m.put("categoryId", meta != null ? meta.id() : "cat-" + catCode.toLowerCase(Locale.ROOT));
            m.put("categoryCode", catCode);
            m.put("category", catCode);
            m.put("categoryName", meta != null ? meta.name() : catCode);
            m.put("title", p.getTitle());
            m.put("summary", firstNonBlank(p.getSummary(), p.getDescription(), ""));
            m.put("description", firstNonBlank(p.getDescription(), ""));
            m.put("coverImageUrl", p.getCoverImageUrl());
            m.put("learningType", firstNonBlank(p.getLearningType(), "WORKSHOP"));
            m.put("level", firstNonBlank(p.getLevel(), "ALL_LEVELS"));
            m.put("mode", firstNonBlank(p.getMode(), "IN_PERSON"));
            m.put("location", firstNonBlank(p.getLocation(), "Clubhouse"));
            m.put("onlineMeetingUrl", p.getOnlineMeetingUrl());
            m.put("startDate", p.getStartDate() != null ? p.getStartDate().toString() : null);
            m.put("endDate", p.getEndDate() != null ? p.getEndDate().toString() : null);
            m.put("startTime", firstNonBlank(p.getStartTime(), "17:00"));
            m.put("scheduleText", p.getScheduleText());
            m.put("durationMinutes", p.getDurationMinutes());
            m.put("capacity", maxSeats);
            m.put("totalSeats", maxSeats);
            m.put("maxSeats", maxSeats);
            m.put("enrolledCount", p.getEnrolledCount());
            m.put("waitlistCount", 0);
            m.put("availableSeats", available);
            m.put("isFull", isFull);
            m.put("pricingType", fee.signum() > 0 ? "PAID" : "FREE");
            m.put("price", fee);
            m.put("fee", fee);
            m.put("prerequisites", p.getPrerequisites());
            m.put("targetAudience", p.getTargetAudience());
            m.put("tags", p.getTags());
            m.put("certificateEnabled", p.isCertificateEnabled());
            m.put("certificateProvided", p.isCertificateEnabled());
            m.put("status", p.getStatus());
            m.put("averageRating", p.getAverageRating() != null ? p.getAverageRating() : new BigDecimal("5.00"));
            m.put("reviewCount", p.getReviewCount());
            m.put("userEnrolled", enrolledProgIds.contains(p.getId()));
            m.put("totalSessions", Math.max(1, sessions.size()));
            m.put("sessions", sessions.stream().map(this::toSessionDto).toList());
            m.put("createdAt", p.getCreatedAt());
            m.put("updatedAt", p.getUpdatedAt());
            return m;
        }).toList();
    }

    private Map<String, Object> toSessionDto(AcademyProgramSession s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(s.getId()));
        m.put("programId", String.valueOf(s.getProgramId()));
        m.put("sessionOrder", s.getSessionOrder());
        m.put("sessionNumber", s.getSessionOrder());
        m.put("title", s.getTitle());
        m.put("description", s.getDescription());
        m.put("sessionDate", s.getSessionDate() != null ? s.getSessionDate().toString() : null);
        m.put("startTime", s.getStartTime());
        m.put("endTime", s.getEndTime());
        m.put("location", s.getLocation());
        m.put("meetingLink", s.getMeetingLink());
        m.put("qrCheckInToken", s.getQrCheckInToken());
        m.put("completed", s.isCompleted());
        return m;
    }

    private Map<String, Object> toEnrollmentDto(AcademyEnrollment en, AcademyProgram p,
                                                List<AcademyProgramSession> sessions,
                                                List<AcademyAttendance> attendances,
                                                AcademyCertificate cert) {
        CategoryMeta meta = p != null ? CATEGORY_BY_CODE.get(normalizeCategory(p.getCategory())) : null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(en.getId()));
        m.put("programId", String.valueOf(en.getProgramId()));
        m.put("programTitle", p != null ? p.getTitle() : "Community Program");
        m.put("userId", String.valueOf(en.getUserId()));
        m.put("userName", firstNonBlank(en.getUserName(), "Resident"));
        m.put("tower", en.getTower());
        m.put("flatNumber", en.getFlatNumber());
        m.put("seatNumber", en.getSeatNumber());
        m.put("status", en.getStatus());
        m.put("amountPaid", en.getAmountPaid() != null ? en.getAmountPaid() : BigDecimal.ZERO);
        m.put("pricePaid", en.getAmountPaid() != null ? en.getAmountPaid() : BigDecimal.ZERO);
        m.put("paymentStatus", en.getAmountPaid() != null && en.getAmountPaid().signum() > 0 ? "PAID" : "FREE");
        m.put("qrPassCode", en.getQrPassCode());
        long defaultSid = sessions.isEmpty() ? 0L : sessions.get(0).getId();
        long exp = Instant.now().getEpochSecond() + QR_TOKEN_TTL_SECONDS;
        String signed = signEnrollmentQrPayload(en.getId(), defaultSid, exp);
        m.put("signedQrToken", signed);
        m.put("qrExpiresAt", Instant.ofEpochSecond(exp).toString());
        m.put("qrCheckInToken", signed);
        m.put("instructorName", p != null ? p.getInstructorName() : "");
        m.put("categoryName", meta != null ? meta.name() : (p != null ? p.getCategory() : ""));
        m.put("startDate", p != null && p.getStartDate() != null ? p.getStartDate().toString() : null);
        m.put("startTime", p != null ? p.getStartTime() : null);
        m.put("location", p != null ? p.getLocation() : "Clubhouse");
        m.put("mode", p != null ? p.getMode() : "IN_PERSON");
        m.put("attendanceCount", en.getAttendanceCount());
        m.put("attendedSessions", en.getAttendanceCount());
        m.put("attendanceMarked", en.getAttendanceCount() > 0);
        m.put("totalSessions", Math.max(1, sessions.size()));
        m.put("attendanceHistory", attendances.stream().map(this::toAttendanceDto).toList());
        if (cert != null) m.put("certificateId", String.valueOf(cert.getId()));
        m.put("enrolledAt", en.getEnrolledAt());
        return m;
    }

    private Map<String, Object> toRosterItemDto(AcademyEnrollment en, AcademyProgram p, int totalSessions, boolean checkedToday) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(en.getId()));
        m.put("enrollmentId", String.valueOf(en.getId()));
        m.put("programId", String.valueOf(en.getProgramId()));
        m.put("programTitle", p != null ? p.getTitle() : "");
        m.put("userId", String.valueOf(en.getUserId()));
        m.put("userName", firstNonBlank(en.getUserName(), "Resident"));
        m.put("studentName", firstNonBlank(en.getUserName(), "Resident"));
        m.put("tower", firstNonBlank(en.getTower(), "Tower A"));
        m.put("flatNumber", firstNonBlank(en.getFlatNumber(), "—"));
        m.put("seatNumber", en.getSeatNumber() != null ? en.getSeatNumber() : 1);
        m.put("status", en.getStatus());
        m.put("enrolledAt", en.getEnrolledAt());
        m.put("attendedCount", en.getAttendanceCount());
        m.put("totalSessions", totalSessions);
        m.put("paymentStatus", en.getAmountPaid() != null && en.getAmountPaid().signum() > 0 ? "PAID" : "FREE");
        m.put("amount", en.getAmountPaid() != null ? en.getAmountPaid() : BigDecimal.ZERO);
        m.put("checkedInToday", checkedToday);
        m.put("qrToken", en.getQrPassCode());
        return m;
    }

    private Map<String, Object> toInstructorDto(AcademyInstructor instr) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(instr.getId()));
        m.put("communityId", String.valueOf(instr.getCommunityId()));
        m.put("residentUserId", String.valueOf(instr.getUserId()));
        m.put("fullName", instr.getFullName());
        m.put("applicantName", instr.getFullName());
        m.put("email", instr.getEmail());
        m.put("phone", instr.getPhone());
        m.put("profession", instr.getProfession());
        m.put("bio", instr.getBio());
        m.put("qualifications", instr.getBio());
        m.put("profilePicUrl", instr.getProfilePicUrl());
        m.put("avatarUrl", instr.getProfilePicUrl());
        m.put("tower", instr.getTower());
        m.put("flatNumber", instr.getFlatNumber());
        m.put("skills", instr.getSkills());
        m.put("proposedSubject", instr.getSkills());
        m.put("experienceYears", instr.getExperienceYears());
        m.put("status", instr.getStatus());
        m.put("isVerified", "APPROVED".equalsIgnoreCase(instr.getStatus()));
        m.put("totalSessions", instr.getTotalSessions());
        m.put("totalLearners", instr.getTotalLearners());
        m.put("averageRating", instr.getAverageRating());
        m.put("reviewCount", instr.getReviewCount());
        m.put("approvedAt", instr.getApprovedAt());
        m.put("appliedDate", instr.getCreatedAt());
        m.put("createdAt", instr.getCreatedAt());
        return m;
    }

    private Map<String, Object> toAttendanceDto(AcademyAttendance att) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(att.getId()));
        m.put("sessionId", att.getSessionId() != null ? String.valueOf(att.getSessionId()) : "");
        m.put("programId", String.valueOf(att.getProgramId()));
        m.put("enrollmentId", String.valueOf(att.getEnrollmentId()));
        m.put("userId", String.valueOf(att.getUserId()));
        m.put("userName", att.getUserName());
        m.put("status", att.getStatus());
        m.put("attended", "PRESENT".equalsIgnoreCase(att.getStatus()));
        m.put("checkInTime", att.getCheckInTime());
        m.put("checkInMethod", att.getCheckInMethod());
        m.put("createdAt", att.getCreatedAt());
        return m;
    }

    private Map<String, Object> toReviewDto(AcademyReview r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(r.getId()));
        m.put("programId", String.valueOf(r.getProgramId()));
        m.put("instructorId", r.getInstructorId() != null ? String.valueOf(r.getInstructorId()) : "");
        m.put("userId", String.valueOf(r.getUserId()));
        m.put("userName", r.getUserName());
        m.put("overallRating", r.getOverallRating());
        m.put("instructorRating", r.getInstructorRating());
        m.put("contentRating", r.getContentRating());
        m.put("reviewComment", r.getReviewComment());
        m.put("wouldRecommend", r.isWouldRecommend());
        m.put("createdAt", r.getCreatedAt());
        return m;
    }

    private Map<String, Object> toCertificateDto(AcademyCertificate c) {
        List<String> skills = c.getSkillsAcquired() == null || c.getSkillsAcquired().isBlank()
                ? List.of()
                : Arrays.stream(c.getSkillsAcquired().split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(c.getId()));
        m.put("certificateNumber", c.getCertificateNumber());
        m.put("programId", String.valueOf(c.getProgramId()));
        m.put("enrollmentId", String.valueOf(c.getEnrollmentId()));
        m.put("programTitle", c.getProgramTitle());
        m.put("categoryName", c.getCategoryName());
        m.put("instructorName", c.getInstructorName());
        m.put("instructorDesignation", "Verified Mana Academy Instructor");
        m.put("userId", String.valueOf(c.getUserId()));
        m.put("userName", c.getUserName());
        m.put("recipientName", c.getUserName());
        m.put("recipientFlat", c.getRecipientFlat());
        m.put("issueDate", c.getIssueDate() != null ? c.getIssueDate().toString() : null);
        m.put("gradeScore", c.getGradeScore());
        m.put("skillsAcquired", skills);
        m.put("verificationHash", c.getVerificationHash());
        m.put("verificationUrl", "/api/academy/certificates/verify/" + c.getVerificationHash());
        m.put("revoked", c.isRevoked());
        return m;
    }

    public static String normalizeCategory(String value) {
        if (value == null || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "category is required");
        }
        String upper = value.trim().toUpperCase(Locale.ROOT);
        String mapped = CATEGORY_ALIASES.getOrDefault(upper, upper);
        if (!VALID_CATEGORY_CODES.contains(mapped)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid academy category: " + value);
        }
        return mapped;
    }

    public static String normalizeProgramStatus(String value) {
        if (value == null || value.isBlank()) return "OPEN";
        String upper = value.trim().toUpperCase(Locale.ROOT);
        if ("PUBLISHED".equals(upper)) return "OPEN";
        if (!VALID_PROGRAM_STATUSES.contains(upper)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid academy program status: " + value);
        }
        return upper;
    }

    private static Long requireUser(UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Authentication required");
        }
        return principal.getId();
    }

    private static Long requireCommunity(UserPrincipal principal) {
        requireUser(principal);
        if (principal.getCommunityId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community context is required");
        }
        return principal.getCommunityId();
    }

    private static boolean hasAdminAuthority(UserPrincipal principal) {
        if (principal == null || principal.getAuthorities() == null) return false;
        return principal.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .anyMatch(r -> r.contains("ADMIN"));
    }

    private static void boundedPage(int page, int size) {
        if (page < 0 || size < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be non-negative and size must be positive");
        }
    }

    private static String resolveUserName(UserPrincipal principal) {
        AppUser u = principal != null ? principal.getUser() : null;
        return u != null ? u.getFullName() : null;
    }

    private static String resolveUserEmail(UserPrincipal principal) {
        AppUser u = principal != null ? principal.getUser() : null;
        return u != null ? u.getEmail() : null;
    }

    private static String resolveUserPhone(UserPrincipal principal) {
        AppUser u = principal != null ? principal.getUser() : null;
        return u != null ? u.getPhone() : null;
    }

    private static String resolveUserTower(UserPrincipal principal) {
        AppUser u = principal != null ? principal.getUser() : null;
        return u != null ? u.getTower() : null;
    }

    private static String resolveUserFlat(UserPrincipal principal) {
        AppUser u = principal != null ? principal.getUser() : null;
        return u != null ? u.getFlatNo() : null;
    }

    private static String normalizeTagsField(Object raw) {
        if (raw == null) return null;
        if (raw instanceof List<?> list) {
            return list.stream().map(Object::toString).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.joining(", "));
        }
        return raw.toString();
    }

    private static String str(Object o) { return o == null ? null : o.toString().trim(); }

    private static Integer intVal(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.intValue();
        try { return Integer.parseInt(o.toString().trim()); } catch (Exception e) { return null; }
    }

    private static Long longVal(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        try { return Long.parseLong(o.toString().trim()); } catch (Exception e) { return null; }
    }

    private static BigDecimal decVal(Object o) {
        if (o == null) return null;
        if (o instanceof BigDecimal bd) return bd;
        if (o instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try { return new BigDecimal(o.toString().trim()); } catch (Exception e) { return null; }
    }

    private static boolean boolVal(Object o, boolean fallback) {
        if (o == null) return fallback;
        if (o instanceof Boolean b) return b;
        return Boolean.parseBoolean(o.toString().trim());
    }

    private static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s.trim().substring(0, Math.min(10, s.trim().length()))); } catch (Exception e) { return null; }
    }

    private static String firstNonBlank(String... vals) {
        for (String v : vals) if (v != null && !v.isBlank()) return v;
        return null;
    }

    private static Integer firstPositiveInt(Integer... vals) {
        for (Integer v : vals) if (v != null && v > 0) return v;
        return null;
    }

    @SafeVarargs
    private static <T> T firstNonNull(T... vals) {
        for (T v : vals) if (v != null) return v;
        return null;
    }

    private void recordInstructorHistory(Long instructorId, Long communityId, String previousStatus, String newStatus, String reason, Long changedBy) {
        if (jdbc == null) return;
        try {
            jdbc.update(
                    "INSERT INTO academy_instructor_approval_history (instructor_id, community_id, previous_status, new_status, reason, changed_by) VALUES (?, ?, ?, ?, ?, ?)",
                    instructorId, communityId, previousStatus, newStatus, reason, changedBy);
        } catch (Exception ignored) {}
    }

    private void notifyInstructorDecision(AcademyInstructor instr, String status, String reason) {
        if (notifications == null || instr.getUserId() == null) return;
        try {
            String title = "APPROVED".equals(status)
                    ? "Mana Academy Instructor Application Approved"
                    : "Mana Academy Instructor Status: " + status;
            String body = "APPROVED".equals(status)
                    ? "Congratulations! You are now a verified Mana Academy instructor."
                    : "Your instructor application status was updated to " + status + (reason != null && !reason.isBlank() ? " (" + reason + ")" : ".");
            notifications.orchestrate(UnifiedNotificationRequest.builder()
                    .recipientUserId(instr.getUserId())
                    .category(NotificationCategory.COMMUNITY_NOTICE)
                    .priority(NotificationPriority.NORMAL)
                    .strategy(DeliveryStrategy.PREFERENCE_BASED)
                    .title(title)
                    .body(body)
                    .data(Map.of("instructorId", instr.getId(), "status", status))
                    .actionUrl("/academy/teaching")
                    .build());
        } catch (Exception ignored) {}
    }

    private String signEnrollmentQrPayload(Long enrollmentId, Long sessionId, long expiresEpochSec) {
        String core = "ACAD1." + enrollmentId + "." + (sessionId == null ? 0L : sessionId) + "." + expiresEpochSec;
        return core + "." + hmacSha256Hex(core);
    }

    private String hmacSha256Hex(String input) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            String secret = (qrSecret == null || qrSecret.isBlank()) ? "mana-academy-qr-signing-key-v1" : qrSecret;
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(16, raw.length); i++) {
                sb.append(String.format("%02x", raw[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return sha256Hex(input).substring(0, 32);
        }
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return UUID.randomUUID().toString().replace("-", "");
        }
    }
}
