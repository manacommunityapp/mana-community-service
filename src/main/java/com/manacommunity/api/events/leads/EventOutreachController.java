package com.manacommunity.api.events.leads;

import com.manacommunity.api.events.leads.EventOutreachService.*;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Attendee badges and sponsor stall leads for community events. */
@RestController
@RequestMapping("/api/events")
@RequiredArgsConstructor
public class EventOutreachController {

    private static final String ORGANISER = "hasAuthority('Create Event') or hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN')";

    private final EventOutreachService service;
    private final LoggedInUserService loggedInUserService;

    public record LeadRequest(String code, Boolean shareContact) {}

    @GetMapping("/{eventId}/badges/pdf")
    @PreAuthorize(ORGANISER)
    public ResponseEntity<byte[]> badges(@PathVariable Long eventId, @AuthenticationPrincipal UserPrincipal principal) {
        byte[] pdf = service.badgesPdf(eventId, principal.getCommunityId());
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename("badges-" + eventId + ".pdf").build().toString())
                .body(pdf);
    }

    @GetMapping("/sponsors/{sponsorId}/stall-code")
    @PreAuthorize(ORGANISER)
    public StallCode stallCode(@PathVariable Long sponsorId, @AuthenticationPrincipal UserPrincipal principal) {
        return service.stallCode(sponsorId, principal.getCommunityId());
    }

    @GetMapping("/sponsors/{sponsorId}/leads")
    @PreAuthorize(ORGANISER)
    public List<LeadView> leads(@PathVariable Long sponsorId, @AuthenticationPrincipal UserPrincipal principal) {
        return service.leads(sponsorId, principal.getCommunityId());
    }

    @PostMapping("/sponsor-leads")
    @PreAuthorize("isAuthenticated()")
    public LeadResult visitStall(@RequestBody LeadRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return service.recordLead(loggedInUserService.resolve(principal), principal.getCommunityId(),
                request == null ? null : request.code(), request != null && Boolean.TRUE.equals(request.shareContact()));
    }
}
