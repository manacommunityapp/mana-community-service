package com.manacommunity.api.user.controller;

import com.manacommunity.api.user.dto.FamilyMemberRequest;
import com.manacommunity.api.user.dto.FamilyMemberResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.FamilyMemberService;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/users/{userId}/family-members")
public class AdminUserFamilyMemberController {

    private final FamilyMemberService service;
    private final LoggedInUserService loggedInUserService;

    public AdminUserFamilyMemberController(FamilyMemberService service, LoggedInUserService loggedInUserService) {
        this.service = service;
        this.loggedInUserService = loggedInUserService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<List<FamilyMemberResponse>> getFamilyMembersForUser(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long userId) {
        AppUser actor = loggedInUserService.resolve(principal);
        Long communityId = (principal != null) ? principal.getCommunityId() : null;
        return ResponseEntity.ok(service.getFamilyMembersByUserId(userId, actor, communityId));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<FamilyMemberResponse> addFamilyMemberForUser(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long userId,
            @Valid @RequestBody FamilyMemberRequest request) {
        AppUser actor = loggedInUserService.resolve(principal);
        Long communityId = (principal != null) ? principal.getCommunityId() : null;
        FamilyMemberResponse created = service.addFamilyMemberForUser(userId, request, actor, communityId);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{memberId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<FamilyMemberResponse> updateFamilyMemberForUser(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long userId,
            @PathVariable Long memberId,
            @Valid @RequestBody FamilyMemberRequest request) {
        AppUser actor = loggedInUserService.resolve(principal);
        Long communityId = (principal != null) ? principal.getCommunityId() : null;
        return ResponseEntity.ok(service.updateFamilyMemberForUser(userId, memberId, request, actor, communityId));
    }

    @DeleteMapping("/{memberId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<Void> deleteFamilyMemberForUser(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long userId,
            @PathVariable Long memberId) {
        AppUser actor = loggedInUserService.resolve(principal);
        Long communityId = (principal != null) ? principal.getCommunityId() : null;
        service.deleteFamilyMemberForUser(userId, memberId, actor, communityId);
        return ResponseEntity.noContent().build();
    }
}
