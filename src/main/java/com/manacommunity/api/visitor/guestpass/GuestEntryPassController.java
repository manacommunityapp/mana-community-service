package com.manacommunity.api.visitor.guestpass;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/visitors/guest-pass")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class GuestEntryPassController {

    private final GuestEntryPassService service;
    private final LoggedInUserService loggedInUserService;

    public record ScanRequest(String passCode, String gate) {
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(user(principal)).stream().map(GuestEntryPassController::view).toList();
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody GuestEntryPassService.CreateRequest request,
                                                      @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(view(service.create(user(principal), request)));
    }

    @PutMapping("/{id}/revoke")
    public ResponseEntity<Void> revoke(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        service.revoke(user(principal), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/scan-log")
    public List<GuestEntryScan> scanLog(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.scanLog(user(principal), id);
    }

    @PostMapping("/scan")
    public Map<String, Object> scan(@RequestBody ScanRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        return view(service.admit(user(principal), request.passCode(), request.gate(), LocalDateTime.now()));
    }

    private AppUser user(UserPrincipal principal) {
        return loggedInUserService.resolve(principal);
    }

    private static Map<String, Object> view(GuestEntryPass p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("communityId", p.getCommunityId());
        m.put("residentId", p.getResidentId());
        m.put("residentName", p.getResidentName());
        m.put("flatNumber", p.getFlatNumber());
        m.put("guestName", p.getGuestName());
        m.put("guestPhone", p.getGuestPhone());
        m.put("validFrom", p.getValidFrom());
        m.put("validUntil", p.getValidUntil());
        m.put("maxEntries", p.getMaxEntries());
        m.put("usedEntries", p.getUsedEntries());
        m.put("purpose", p.getPurpose());
        m.put("passCode", p.getPassCode());
        m.put("qrCodeData", p.getPassCode());
        m.put("qrCodeImageUrl", null);
        m.put("status", "ACTIVE".equals(p.getStatus()) && p.getValidUntil().isBefore(LocalDateTime.now())
                ? "EXPIRED" : p.getStatus());
        m.put("createdAt", p.getCreatedAt());
        return m;
    }
}
