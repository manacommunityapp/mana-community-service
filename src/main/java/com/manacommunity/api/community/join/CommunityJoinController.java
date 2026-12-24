package com.manacommunity.api.community.join;

import com.manacommunity.api.community.join.CommunityJoinService.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Join a society with its invite code; that society's admin approves. */
@RestController
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class CommunityJoinController {

    private final CommunityJoinService service;
    private final LoggedInUserService users;

    public record RejectRequest(String reason) {}

    @PostMapping("/api/communities/join")
    public ResponseEntity<RequestView> join(@RequestBody JoinRequest body, @AuthenticationPrincipal UserPrincipal p) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.request(users.resolve(p), body));
    }

    @GetMapping("/api/communities/join-requests/mine")
    public List<RequestView> mine(@AuthenticationPrincipal UserPrincipal p) {
        return service.mine(users.resolve(p));
    }

    @PostMapping("/api/communities/join-requests/{id}/withdraw")
    public ResponseEntity<Void> withdraw(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal p) {
        service.withdraw(users.resolve(p), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/admin/join-requests")
    public List<RequestView> pending(@AuthenticationPrincipal UserPrincipal p) {
        AppUser admin = users.resolve(p);
        CommunityJoinService.requireAdmin(admin);
        return service.pending(p.getCommunityId());
    }

    @PostMapping("/api/admin/join-requests/{id}/approve")
    public RequestView approve(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal p) {
        AppUser admin = users.resolve(p);
        CommunityJoinService.requireAdmin(admin);
        return service.approve(admin, p.getCommunityId(), id);
    }

    @PostMapping("/api/admin/join-requests/{id}/reject")
    public RequestView reject(@PathVariable Long id, @RequestBody RejectRequest body, @AuthenticationPrincipal UserPrincipal p) {
        AppUser admin = users.resolve(p);
        CommunityJoinService.requireAdmin(admin);
        return service.reject(admin, p.getCommunityId(), id, body == null ? null : body.reason());
    }
}
