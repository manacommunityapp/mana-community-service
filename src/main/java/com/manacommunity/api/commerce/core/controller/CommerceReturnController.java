package com.manacommunity.api.commerce.core.controller;

import com.manacommunity.api.commerce.core.dto.CommerceReturnDto;
import com.manacommunity.api.commerce.core.dto.CommerceReturnRequest;
import com.manacommunity.api.commerce.core.service.CommerceReturnService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/api/v1/commerce/returns")
@RequiredArgsConstructor
public class CommerceReturnController {

    private final CommerceReturnService returnService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<CommerceReturnDto> create(
            @Valid @RequestBody CommerceReturnRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(returnService.createReturn(user, req));
    }

    @GetMapping("/my")
    public ResponseEntity<Page<CommerceReturnDto>> getMy(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(returnService.getMyReturns(user, pageable(page, size)));
    }

    @GetMapping("/admin")
    @PreAuthorize("hasAuthority('Manage Commerce Orders')")
    public ResponseEntity<Page<CommerceReturnDto>> getAdmin(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(returnService.getAdminReturns(user, status, pageable(page, size)));
    }

    @PostMapping("/{returnCode}/resolve")
    @PreAuthorize("hasAuthority('Manage Commerce Orders')")
    public ResponseEntity<CommerceReturnDto> resolve(
            @PathVariable String returnCode,
            @Valid @RequestBody ResolveReturnRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(returnService.resolveReturn(user, returnCode, body.status(), body.adminNote()));
    }

    private Pageable pageable(int page, int size) {
        if (page < 0 || size < 1) {
            throw new IllegalArgumentException("page must be non-negative and size must be positive.");
        }
        return PageRequest.of(page, Math.min(size, 100));
    }

    public record ResolveReturnRequest(
            @NotBlank @Pattern(regexp = "(?i)APPROVED|REJECTED") String status,
            @Size(max = 2000) String adminNote) {}
}
