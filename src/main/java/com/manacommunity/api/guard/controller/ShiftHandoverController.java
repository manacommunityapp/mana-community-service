package com.manacommunity.api.guard.controller;

import com.manacommunity.api.guard.dto.CreateHandoverRequest;
import com.manacommunity.api.guard.entity.HandoverItem;
import com.manacommunity.api.guard.entity.ShiftHandover;
import com.manacommunity.api.guard.service.ShiftHandoverService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/guard/handovers")
@RequiredArgsConstructor
public class ShiftHandoverController {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final ShiftHandoverService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/today")
    public ResponseEntity<List<ShiftHandoverResponse>> today(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getTodayHandovers(loggedInUserService.resolve(principal)).stream().map(this::toResponse).toList());
    }

    @GetMapping({"", "/history"})
    public ResponseEntity<List<ShiftHandoverResponse>> history(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getHistory(loggedInUserService.resolve(principal)).stream().map(this::toResponse).toList());
    }

    @PostMapping
    public ResponseEntity<ShiftHandoverResponse> create(@RequestBody CreateHandoverRequest req,
                                                         @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(service.create(req, user)));
    }

    @RequestMapping(value = "/{id}/acknowledge", method = {RequestMethod.PATCH, RequestMethod.POST})
    public ResponseEntity<ShiftHandoverResponse> acknowledge(@PathVariable Long id,
                                                      @RequestBody(required = false) AcknowledgeRequest request,
                                                      @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Set<Long> acknowledgedIds = request != null ? request.acknowledgedOpenItemIds() : Set.of();
        return ResponseEntity.ok(toResponse(service.acknowledge(id, user, acknowledgedIds)));
    }

    private ShiftHandoverResponse toResponse(ShiftHandover handover) {
        List<HandoverItemResponse> items = handover.getItems() == null ? List.of() : handover.getItems().stream()
                .map(item -> new HandoverItemResponse(item.getId(), item.getCategory(), item.getDescription(),
                        item.getPriority(), Boolean.TRUE.equals(item.getResolvedBefore())))
                .toList();
        // Nothing changes a handover after it is accepted, so its last update is the acceptance.
        LocalDateTime acknowledgedAt = "ACKNOWLEDGED".equals(handover.getStatus()) ? handover.getUpdatedAt() : null;
        return new ShiftHandoverResponse(handover.getId(), handover.getShiftDate(), handover.getShiftDate(),
                handover.getShiftType(), handover.getStatus(), handover.getNotes(), items,
                nameOf(handover.getCreatedByUser()),
                handover.getCreatedAt() == null ? null : handover.getCreatedAt().format(TIME),
                nameOf(handover.getAcknowledgedBy()), acknowledgedAt);
    }

    private static String nameOf(AppUser user) {
        return user == null ? null : user.getFullName();
    }

    public record HandoverItemResponse(Long id, String category, String description, String priority, boolean resolvedBefore) {}
    public record ShiftHandoverResponse(Long id, java.time.LocalDate shiftDate, java.time.LocalDate date, String shiftType, String status, String notes, List<HandoverItemResponse> items,
                                        String outgoingGuardName, String handoverTime, String incomingGuardName, LocalDateTime acknowledgedAt) {}
    public record AcknowledgeRequest(Set<Long> acknowledgedOpenItemIds) {}
}
