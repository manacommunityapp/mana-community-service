package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationComplaintService;
import com.manacommunity.api.education.service.EducationPtmService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Parent-teacher meetings and the complaint workflow. */
@RestController
@RequestMapping("/api/education/institutions/{institutionId}")
@RequiredArgsConstructor
public class EducationPtmComplaintController {
    private final EducationPtmService ptm;
    private final EducationComplaintService complaints;

    // ---- Parent-teacher meetings ----
    @PostMapping("/ptm/slots")
    @ResponseStatus(HttpStatus.CREATED)
    public List<Map<String, Object>> createSlots(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                                 @RequestBody Map<String, Object> body) {
        return ptm.createSlots(actor, institutionId, body);
    }

    @GetMapping("/ptm/slots")
    public List<Map<String, Object>> slots(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam(required = false) Long teacherUserId) {
        return ptm.listSlots(actor, institutionId, from, teacherUserId);
    }

    @PostMapping("/ptm/slots/{slotId}/book")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> book(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                    @PathVariable long slotId, @RequestBody Map<String, Object> body) {
        return ptm.book(actor, institutionId, slotId, body);
    }

    @DeleteMapping("/ptm/slots/{slotId}")
    public Map<String, Object> cancelSlot(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                          @PathVariable long slotId) {
        return ptm.cancelSlot(actor, institutionId, slotId);
    }

    @GetMapping("/ptm/bookings")
    public List<Map<String, Object>> bookings(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId) {
        return ptm.myBookings(actor, institutionId);
    }

    @PostMapping("/ptm/bookings/{bookingId}/cancel")
    public Map<String, Object> cancelBooking(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                             @PathVariable long bookingId) {
        return ptm.cancelBooking(actor, institutionId, bookingId);
    }

    @PostMapping("/ptm/bookings/{bookingId}/complete")
    public Map<String, Object> completeBooking(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                               @PathVariable long bookingId, @RequestBody Map<String, Object> body) {
        return ptm.completeBooking(actor, institutionId, bookingId, body);
    }

    // ---- Complaints ----
    @PostMapping("/complaints")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createComplaint(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                               @RequestBody Map<String, Object> body) {
        return complaints.create(actor, institutionId, body);
    }

    @GetMapping("/complaints")
    public List<Map<String, Object>> listComplaints(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                                    @RequestParam(required = false) String status,
                                                    @RequestParam(defaultValue = "false") boolean mine) {
        return complaints.list(actor, institutionId, status, mine);
    }

    @PostMapping("/complaints/{ticketId}/assign")
    public Map<String, Object> assign(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                      @PathVariable long ticketId, @RequestBody Map<String, Object> body) {
        return complaints.assign(actor, institutionId, ticketId, body);
    }

    @PostMapping("/complaints/{ticketId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> comment(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                       @PathVariable long ticketId, @RequestBody Map<String, Object> body) {
        return complaints.comment(actor, institutionId, ticketId, body);
    }

    @GetMapping("/complaints/{ticketId}/comments")
    public List<Map<String, Object>> comments(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                              @PathVariable long ticketId) {
        return complaints.comments(actor, institutionId, ticketId);
    }
}
