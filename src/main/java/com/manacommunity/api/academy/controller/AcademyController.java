package com.manacommunity.api.academy.controller;

import com.manacommunity.api.academy.entity.AcademyEnrollment;
import com.manacommunity.api.academy.entity.AcademyProgram;
import com.manacommunity.api.academy.repository.AcademyEnrollmentRepository;
import com.manacommunity.api.academy.repository.AcademyProgramRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/academy")
@RequiredArgsConstructor
public class AcademyController {

    private static final List<String> CATEGORIES = List.of(
            "SPORTS", "ARTS", "TECHNOLOGY", "LANGUAGE", "FITNESS", "ACADEMIC", "MUSIC", "COOKING");
    private static final String ADMIN_ROLE = "hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')";

    private final AcademyProgramRepository programRepo;
    private final AcademyEnrollmentRepository enrollmentRepo;

    public record ProgramRequest(
            @Size(max = 200) String title,
            @Size(max = 10000) String description,
            @Size(max = 50) String category,
            @Size(max = 100) String instructorName,
            @Positive Integer maxSeats,
            @DecimalMin("0.00") BigDecimal fee,
            @Size(max = 200) String scheduleText) {}

    @GetMapping("/categories")
    public ResponseEntity<List<String>> getCategories() {
        return ResponseEntity.ok(CATEGORIES);
    }

    @GetMapping("/programs")
    public ResponseEntity<Page<AcademyProgram>> getPrograms(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Long communityId = requireCommunity(principal);
        PageRequest pageable = boundedPage(page, size);
        if (category != null && !category.isBlank()) {
            String normalized = normalizeCategory(category);
            return ResponseEntity.ok(programRepo.findByCommunityIdAndCategoryOrderByCreatedAtDesc(communityId, normalized, pageable));
        }
        if (status != null && !status.isBlank()) {
            String normalized = normalizeProgramStatus(status);
            return ResponseEntity.ok(programRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, normalized, pageable));
        }
        return ResponseEntity.ok(programRepo.findByCommunityIdOrderByCreatedAtDesc(communityId, pageable));
    }

    @PostMapping("/programs")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<AcademyProgram> createProgram(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ProgramRequest request) {
        requireProgramFields(request);
        AcademyProgram program = AcademyProgram.builder()
                .communityId(requireCommunity(principal))
                .instructorId(principal.getId())
                .title(request.title().trim())
                .description(request.description())
                .category(normalizeCategory(request.category()))
                .instructorName(request.instructorName())
                .maxSeats(request.maxSeats() != null ? request.maxSeats() : 0)
                .fee(request.fee() != null ? request.fee() : BigDecimal.ZERO)
                .scheduleText(request.scheduleText())
                .status("PENDING_APPROVAL")
                .enrolledCount(0)
                .build();
        return ResponseEntity.status(HttpStatus.CREATED).body(programRepo.save(program));
    }

    @GetMapping("/programs/{id}")
    public ResponseEntity<AcademyProgram> getProgram(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return programRepo.findByIdAndCommunityId(id, requireCommunity(principal))
                .map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/programs/{id}")
    @PreAuthorize(ADMIN_ROLE)
    @Transactional
    public ResponseEntity<AcademyProgram> updateProgram(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ProgramRequest request) {
        AcademyProgram program = programRepo.findByIdAndCommunityId(id, requireCommunity(principal))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        if (request.title() != null) {
            if (request.title().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title cannot be blank");
            program.setTitle(request.title().trim());
        }
        if (request.description() != null) program.setDescription(request.description());
        if (request.category() != null) program.setCategory(normalizeCategory(request.category()));
        if (request.instructorName() != null) program.setInstructorName(request.instructorName());
        if (request.maxSeats() != null) {
            if (request.maxSeats() < program.getEnrolledCount()) throw new ResponseStatusException(HttpStatus.CONFLICT, "maxSeats cannot be lower than current enrollment");
            program.setMaxSeats(request.maxSeats());
        }
        if (request.fee() != null) program.setFee(request.fee());
        if (request.scheduleText() != null) program.setScheduleText(request.scheduleText());
        return ResponseEntity.ok(programRepo.save(program));
    }

    @DeleteMapping("/programs/{id}")
    @PreAuthorize(ADMIN_ROLE)
    @Transactional
    public ResponseEntity<Void> deleteProgram(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        AcademyProgram program = programRepo.findByIdAndCommunityId(id, requireCommunity(principal))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        if (enrollmentRepo.countByProgramId(id) > 0) {
            program.setStatus("CLOSED");
            programRepo.save(program);
        } else {
            programRepo.delete(program);
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/programs/{programId}/enroll")
    @Transactional
    public ResponseEntity<AcademyEnrollment> enroll(
            @PathVariable Long programId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = requireCommunity(principal);
        AcademyProgram program = programRepo.findForUpdateByIdAndCommunityId(programId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        if (!"OPEN".equals(program.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Program is not open for enrollment");
        if (program.getFee() != null && program.getFee().signum() > 0) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                    "Paid academy enrollment is unavailable until a payment provider is configured");
        }
        if (enrollmentRepo.findByProgramIdAndUserId(programId, principal.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already enrolled");
        }
        long enrolled = enrollmentRepo.countByProgramId(programId);
        if (program.getMaxSeats() > 0 && enrolled >= program.getMaxSeats()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Program is full");
        }
        AcademyEnrollment enrollment = enrollmentRepo.save(AcademyEnrollment.builder()
                .programId(programId).userId(principal.getId()).build());
        program.setEnrolledCount(Math.toIntExact(enrolled + 1));
        programRepo.save(program);
        return ResponseEntity.status(HttpStatus.CREATED).body(enrollment);
    }

    @GetMapping("/my-enrollments")
    public ResponseEntity<Page<AcademyEnrollment>> myEnrollments(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(enrollmentRepo.findByUserIdOrderByEnrolledAtDesc(
                requireUser(principal), boundedPage(page, size)));
    }

    @GetMapping("/certificates")
    public ResponseEntity<Page<Map<String, Object>>> getCertificates(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        requireUser(principal);
        boundedPage(page, size);
        throw unavailable("Signed academy certificates are not configured");
    }

    @GetMapping("/certificates/{certId}")
    public ResponseEntity<Map<String, Object>> getCertificate(
            @PathVariable String certId,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireUser(principal);
        throw unavailable("Signed academy certificates are not configured");
    }

    @PostMapping("/attendance/check-in")
    public ResponseEntity<Map<String, Object>> checkIn() {
        throw unavailable("Academy attendance timestamps are not stored by this module");
    }

    @GetMapping("/instructors")
    public ResponseEntity<Page<Map<String, Object>>> getInstructors(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        requireCommunity(principal);
        boundedPage(page, size);
        throw unavailable("Instructor profiles are not persisted by this module");
    }

    @PostMapping("/instructors/apply")
    public ResponseEntity<Map<String, Object>> applyAsInstructor() {
        throw unavailable("Instructor applications are not persisted by this module");
    }

    @GetMapping("/teaching/dashboard")
    public ResponseEntity<Map<String, Object>> teachingDashboard(@AuthenticationPrincipal UserPrincipal principal) {
        Long instructorId = requireUser(principal);
        Long communityId = requireCommunity(principal);
        List<AcademyProgram> programs = programRepo.findByCommunityIdAndInstructorIdOrderByCreatedAtDesc(communityId, instructorId);
        long students = programs.stream().mapToLong(AcademyProgram::getEnrolledCount).sum();
        return ResponseEntity.ok(Map.of(
                "activeWorkshops", programRepo.countByCommunityIdAndInstructorIdAndStatus(communityId, instructorId, "OPEN"),
                "totalStudents", students));
    }

    @PostMapping("/teaching/workshops")
    public ResponseEntity<AcademyProgram> createWorkshop(@AuthenticationPrincipal UserPrincipal principal,
                                                          @Valid @RequestBody ProgramRequest request) {
        requireProgramFields(request);
        AcademyProgram program = AcademyProgram.builder()
                .communityId(requireCommunity(principal)).instructorId(principal.getId())
                .title(request.title().trim()).description(request.description())
                .category(normalizeCategory(request.category())).instructorName(request.instructorName())
                .maxSeats(request.maxSeats() != null ? request.maxSeats() : 0)
                .fee(request.fee() != null ? request.fee() : BigDecimal.ZERO)
                .scheduleText(request.scheduleText()).status("PENDING_APPROVAL").enrolledCount(0).build();
        return ResponseEntity.status(HttpStatus.CREATED).body(programRepo.save(program));
    }

    @PostMapping("/teaching/attendees/{attendeeId}/toggle-attendance")
    public ResponseEntity<Map<String, Object>> toggleAttendance(@PathVariable Long attendeeId) {
        throw unavailable("Academy attendance sessions are not configured");
    }

    @GetMapping("/admin/stats")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> adminStats(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = requireCommunity(principal);
        return ResponseEntity.ok(Map.of(
                "totalPrograms", programRepo.countByCommunityId(communityId),
                "activePrograms", programRepo.countByCommunityIdAndStatus(communityId, "OPEN"),
                "totalEnrollments", enrollmentRepo.countForCommunity(communityId)));
    }

    @GetMapping("/admin/instructors/pending")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<List<Object>> pendingInstructors() {
        throw unavailable("Instructor application records are not configured");
    }

    @PostMapping("/admin/instructors/{id}/approve")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> approveInstructor(@PathVariable Long id) {
        throw unavailable("Instructor application records are not configured");
    }

    @PostMapping("/admin/instructors/{id}/reject")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Map<String, Object>> rejectInstructor(@PathVariable Long id) {
        throw unavailable("Instructor application records are not configured");
    }

    @GetMapping("/admin/programs/pending")
    @PreAuthorize(ADMIN_ROLE)
    public ResponseEntity<Page<AcademyProgram>> pendingPrograms(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(programRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(
                requireCommunity(principal), "PENDING_APPROVAL", boundedPage(page, size)));
    }

    @PostMapping("/admin/programs/{id}/approve")
    @PreAuthorize(ADMIN_ROLE)
    @Transactional
    public ResponseEntity<Map<String, Object>> approveProgram(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        AcademyProgram program = programRepo.findByIdAndCommunityId(id, requireCommunity(principal))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        requirePending(program);
        program.setStatus("OPEN");
        programRepo.save(program);
        return ResponseEntity.ok(Map.of("success", true, "programId", id, "status", program.getStatus()));
    }

    @PostMapping("/admin/programs/{id}/reject")
    @PreAuthorize(ADMIN_ROLE)
    @Transactional
    public ResponseEntity<Map<String, Object>> rejectProgram(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        AcademyProgram program = programRepo.findByIdAndCommunityId(id, requireCommunity(principal))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academy program not found"));
        requirePending(program);
        program.setStatus("CLOSED");
        programRepo.save(program);
        return ResponseEntity.ok(Map.of("success", true, "programId", id, "status", program.getStatus()));
    }

    private static void requirePending(AcademyProgram program) {
        if (!"PENDING_APPROVAL".equals(program.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Program is not pending approval");
    }

    private static void requireProgramFields(ProgramRequest request) {
        if (request.title() == null || request.title().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title is required");
        normalizeCategory(request.category());
    }

    private static String normalizeCategory(String value) {
        if (value == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "category is required");
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(normalized)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid academy category");
        return normalized;
    }

    private static String normalizeProgramStatus(String value) {
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!List.of("PENDING_APPROVAL", "OPEN", "CLOSED", "UPCOMING", "COMPLETED").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid academy program status");
        }
        return normalized;
    }

    private static Long requireUser(UserPrincipal principal) {
        if (principal == null || principal.getId() == null) throw new org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Authentication required");
        return principal.getId();
    }

    private static Long requireCommunity(UserPrincipal principal) {
        requireUser(principal);
        if (principal.getCommunityId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community context is required");
        return principal.getCommunityId();
    }

    private static PageRequest boundedPage(int page, int size) {
        if (page < 0 || size < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be non-negative and size must be positive");
        return PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    private static ResponseStatusException unavailable(String message) {
        return new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, message);
    }
}
