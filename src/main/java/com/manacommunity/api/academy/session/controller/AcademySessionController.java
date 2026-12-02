package com.manacommunity.api.academy.session.controller;

import com.manacommunity.api.academy.session.entity.AcademySession;
import com.manacommunity.api.academy.session.entity.AcademySessionEnrollment;
import com.manacommunity.api.academy.session.service.AcademySessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/academy/sessions")
@RequiredArgsConstructor
public class AcademySessionController {

    private final AcademySessionService service;

    public record CreateSessionRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 10000) String description,
            @NotBlank @Pattern(regexp = "(?i)SPORTS|ARTS|TECHNOLOGY|LANGUAGE|FITNESS|ACADEMIC|MUSIC|COOKING") String category,
            @Pattern(regexp = "(?i)WORKSHOP|CLASS|SEMINAR|COURSE") String sessionType,
            @Pattern(regexp = "(?i)IN_PERSON|ONLINE|HYBRID") String format,
            @Size(max = 300) String location,
            @Size(max = 2048) String onlineLink,
            @NotNull OffsetDateTime startsAt,
            @NotNull OffsetDateTime endsAt,
            @Positive Integer maxSeats,
            @NotNull @DecimalMin("0.00") BigDecimal price,
            @Size(max = 2048) String coverImage) {}

    public record FeedbackRequest(@NotNull @jakarta.validation.constraints.Min(1)
                                  @jakarta.validation.constraints.Max(5) Integer rating,
                                  @Size(max = 2000) String text) {}

    @GetMapping
    public ResponseEntity<Page<AcademySession>> list(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageRequest bounded = boundedPage(page, size);
        if (principal == null || principal.getCommunityId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community context is required");
        }
        String normalizedCategory = category == null ? null : category.trim().toUpperCase(Locale.ROOT);
        if (normalizedCategory != null && !List.of("SPORTS", "ARTS", "TECHNOLOGY", "LANGUAGE", "FITNESS", "ACADEMIC", "MUSIC", "COOKING").contains(normalizedCategory)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid academy category");
        }
        Long communityId = principal.getCommunityId();
        return ResponseEntity.ok(service.getUpcomingSessions(communityId, normalizedCategory,
                PageRequest.of(bounded.getPageNumber(), bounded.getPageSize(), Sort.by("startsAt").ascending())));
    }

    @GetMapping("/my-teaching")
    public ResponseEntity<Page<AcademySession>> myTeaching(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(service.getMyTeaching(principal.getId(), boundedPage(page, size)));
    }

    @GetMapping("/enrollments/my")
    public ResponseEntity<Page<AcademySessionEnrollment>> myEnrollments(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(service.getMyEnrollments(principal.getId(), boundedPage(page, size)));
    }

    @PostMapping
    public ResponseEntity<AcademySession> create(@Valid @RequestBody CreateSessionRequest body,
                                                  @AuthenticationPrincipal UserPrincipal principal) {
        if (body.endsAt().isBefore(body.startsAt()) || body.endsAt().equals(body.startsAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "endsAt must be later than startsAt");
        }
        AcademySession session = AcademySession.builder()
                .communityId(principal.getCommunityId())
                .instructorId(principal.getId())
                .title(body.title())
                .description(body.description())
                .category(body.category().toUpperCase(java.util.Locale.ROOT))
                .sessionType(body.sessionType() != null ? body.sessionType().toUpperCase(java.util.Locale.ROOT) : "WORKSHOP")
                .format(body.format() != null ? body.format().toUpperCase(java.util.Locale.ROOT) : "IN_PERSON")
                .location(body.location())
                .onlineLink(body.onlineLink())
                .startsAt(body.startsAt())
                .endsAt(body.endsAt())
                .maxSeats(body.maxSeats())
                .price(body.price())
                .coverImage(body.coverImage())
                .build();
        if (session.getCommunityId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community is required");
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createSession(session));
    }

    @PostMapping("/{id}/publish")
    public ResponseEntity<AcademySession> publish(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.publishSession(id, principal.getId(), principal.getCommunityId()));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<AcademySession> cancel(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.cancelSession(id, principal.getId(), principal.getCommunityId()));
    }

    @PostMapping("/{id}/enroll")
    public ResponseEntity<AcademySessionEnrollment> enroll(@PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.ok(service.enroll(id, principal.getId(), principal.getCommunityId(), body));
    }

    @DeleteMapping("/enrollments/{id}")
    public ResponseEntity<Map<String, Boolean>> cancelEnrollment(@PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        service.cancelEnrollment(id, principal.getId(), principal.getCommunityId());
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping("/enrollments/{id}/feedback")
    public ResponseEntity<Map<String, Boolean>> feedback(@PathVariable Long id,
            @Valid @RequestBody FeedbackRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        service.submitFeedback(id, principal.getId(), body.rating(), body.text());
        return ResponseEntity.ok(Map.of("success", true));
    }

    private static PageRequest boundedPage(int page, int size) {
        if (page < 0 || size < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "page must be non-negative and size must be positive");
        return PageRequest.of(page, Math.min(size, 100));
    }
}
