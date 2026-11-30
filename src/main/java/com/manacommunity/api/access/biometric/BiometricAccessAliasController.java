package com.manacommunity.api.access.biometric;

import com.manacommunity.api.access.biometric.dto.BiometricDtos.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/api/v1/access/turnstiles")
@RequiredArgsConstructor
public class BiometricAccessAliasController {

    private final BiometricTurnstileService turnstileService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    @PreAuthorize("hasAuthority('Manage Gate')")
    public ResponseEntity<List<BiometricTurnstileDto>> listTurnstiles(
            @RequestParam(required = false) Long societyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        Long cid = societyId != null ? societyId : communityId;
        if (cid != null && communityId != null && !cid.equals(communityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community access denied");
        }
        if (cid == null) {
            AppUser user = loggedInUserService.resolve(principal);
            cid = user.getCommunity().getId();
        }
        return ResponseEntity.ok(turnstileService.getTurnstilesForCommunity(cid));
    }

    @PostMapping("/verify-face")
    @PreAuthorize("hasAuthority('Manage Gate')")
    public ResponseEntity<VerifyFaceResult> verifyFace(@Valid @RequestBody VerifyFaceRequest request) {
        return ResponseEntity.ok(turnstileService.verifyFace(request));
    }

    @PostMapping("/{id}/relay-unlock")
    @PreAuthorize("hasAuthority('Manage Gate')")
    public ResponseEntity<?> relayUnlock(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "No physical turnstile relay integration is configured");
    }

    @GetMapping("/logs")
    @PreAuthorize("hasAuthority('Manage Gate')")
    public ResponseEntity<Page<BiometricAccessLogDto>> getAccessLogs(
            @RequestParam(required = false) Long societyId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        Long cid = societyId != null ? societyId : communityId;
        if (cid != null && communityId != null && !cid.equals(communityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community access denied");
        }
        if (cid == null) {
            AppUser user = loggedInUserService.resolve(principal);
            cid = user.getCommunity().getId();
        }
        if (page < 0 || size < 1) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "page must be non-negative and size must be positive");
        }
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50), Sort.by(Sort.Direction.DESC, "timestamp"));
        return ResponseEntity.ok(turnstileService.getAccessLogs(cid, pageable));
    }
}
