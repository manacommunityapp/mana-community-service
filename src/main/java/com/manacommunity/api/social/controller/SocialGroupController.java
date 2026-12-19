package com.manacommunity.api.social.controller;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.module.ModuleRequired;
import com.manacommunity.api.social.entity.*;
import com.manacommunity.api.social.service.SocialGroupService;
import com.manacommunity.api.socialhub.service.SocialHubCompatibilityFacade;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/social", "/api/v1/social", "/api/social-groups", "/api/v1/social-groups"})
@RequiredArgsConstructor
public class SocialGroupController {

    private final SocialGroupService service;
    private final LoggedInUserService loggedInUserService;
    private final SocialHubCompatibilityFacade compatibilityFacade;

    private Long requireUserId(UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new SecurityException("Authenticated user is required");
        }
        return principal.getId();
    }

    private Long resolveCommunityId(UserPrincipal principal, Long paramCommunityId) {
        if (principal == null || principal.getCommunityId() == null || principal.getCommunityId() <= 0) {
            throw new SecurityException("Verified community context is required");
        }
        Long principalCommunityId = principal.getCommunityId();
        if (paramCommunityId != null && paramCommunityId > 0 && !paramCommunityId.equals(principalCommunityId)) {
            throw new SecurityException("Cannot access or create groups in another community");
        }
        return principalCommunityId;
    }

    private OffsetDateTime parseDateTime(Object raw) {
        if (raw == null) return null;
        String str = raw.toString().trim();
        if (str.isEmpty()) return null;
        try {
            return OffsetDateTime.parse(str);
        } catch (Exception ignored) {
        }
        try {
            return Instant.parse(str).atOffset(ZoneOffset.UTC);
        } catch (Exception ignored) {
        }
        return LocalDateTime.parse(str).atOffset(ZoneOffset.UTC);
    }

    @GetMapping({"", "/groups"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<SocialGroup>> listGroups(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Long resolvedCommunityId = resolveCommunityId(principal, communityId);
        Long currentUserId = requireUserId(principal);
        AppUser viewer = loggedInUserService.resolve(principal);
        PageRequest pageRequest = PageRequest.of(
                Math.max(0, page),
                Math.min(Math.max(1, size), 100),
                Sort.by("createdAt").descending());
        Page<SocialGroup> result = compatibilityFacade.getSocialGroups(
                viewer,
                type,
                pageRequest,
                () -> service.getGroupsByCommunity(resolvedCommunityId, type, pageRequest, currentUserId));
        return ResponseEntity.ok(result.getContent());
    }

    @PostMapping({"", "/groups"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<SocialGroup> createGroup(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestBody Map<String, Object> body) {
        Long resolvedCommunityId = resolveCommunityId(principal, communityId);
        Long createdBy = requireUserId(principal);
        String name = body.get("name") != null ? body.get("name").toString().trim() : "";
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Group name is required");
        }
        String description = body.get("description") != null ? body.get("description").toString() : null;
        String groupType = body.get("groupType") != null ? body.get("groupType").toString() : "INTEREST";
        boolean isPrivate = body.get("isPrivate") != null && Boolean.parseBoolean(body.get("isPrivate").toString());
        int maxMembers = body.get("maxMembers") != null ? Integer.parseInt(body.get("maxMembers").toString()) : 50;
        return ResponseEntity.ok(service.createGroup(resolvedCommunityId, createdBy, name, description,
                groupType, isPrivate, maxMembers));
    }

    @GetMapping({"/my", "/groups/my"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<SocialGroup>> myGroups(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long resolvedUserId = requireUserId(principal);
        AppUser viewer = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(compatibilityFacade.getMySocialGroups(
                viewer, () -> service.getMyGroups(resolvedUserId)));
    }

    @GetMapping({"/{id}", "/groups/{id}"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<SocialGroup> getGroup(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long currentUserId = requireUserId(principal);
        AppUser viewer = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(compatibilityFacade.getSocialGroupDetails(
                viewer, id, () -> service.getGroupById(id, currentUserId)));
    }

    @PostMapping({"/{id}/join", "/groups/{id}/join"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Boolean>> join(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long resolvedUserId = requireUserId(principal);
        service.joinGroup(id, resolvedUserId);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping({"/{id}/leave", "/groups/{id}/leave"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Boolean>> leave(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long resolvedUserId = requireUserId(principal);
        service.leaveGroup(id, resolvedUserId);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping({"/{id}/invite", "/groups/{id}/invite"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Boolean>> invite(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Long resolvedAdminId = requireUserId(principal);
        Long resolvedInviteeId = body != null && body.get("inviteeId") != null
                ? Long.valueOf(body.get("inviteeId").toString()) : null;
        if (resolvedInviteeId == null) {
            throw new IllegalArgumentException("inviteeId is required");
        }
        service.inviteMember(id, resolvedAdminId, resolvedInviteeId);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @GetMapping({"/{id}/messages", "/groups/{id}/messages"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Page<GroupMessage>> messages(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Long resolvedRequesterId = requireUserId(principal);
        return ResponseEntity.ok(service.getMessages(id, resolvedRequesterId,
                PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100))));
    }

    @PostMapping({"/{id}/messages", "/groups/{id}/messages"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<GroupMessage> sendMessage(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Long senderId = requireUserId(principal);
        String content = body.get("content") != null ? body.get("content").toString() : "";
        String type = body.get("type") != null ? body.get("type").toString() : "TEXT";
        return ResponseEntity.ok(service.sendMessage(id, senderId, content, type));
    }

    @GetMapping({"/{id}/events", "/groups/{id}/events"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<GroupEvent>> upcomingEvents(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long currentUserId = requireUserId(principal);
        return ResponseEntity.ok(service.getUpcomingEvents(id, currentUserId));
    }

    @PostMapping({"/{id}/events", "/groups/{id}/events"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<GroupEvent> createEvent(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Long createdBy = requireUserId(principal);
        String title = body.get("title") != null ? body.get("title").toString().trim() : "";
        if (title.isEmpty()) {
            throw new IllegalArgumentException("Event title is required");
        }
        String description = body.get("description") != null ? body.get("description").toString() : null;
        Object rawDate = body.get("eventDate") != null ? body.get("eventDate") : body.get("scheduledAt");
        OffsetDateTime eventDate = parseDateTime(rawDate);
        if (eventDate == null) {
            throw new IllegalArgumentException("eventDate or scheduledAt is required");
        }
        String location = body.get("location") != null ? body.get("location").toString() : null;
        OffsetDateTime rsvpDeadline = parseDateTime(body.get("rsvpDeadline"));
        return ResponseEntity.ok(service.createGroupEvent(id, createdBy, title, description,
                eventDate, location, rsvpDeadline));
    }

    @PostMapping({"/events/{id}/rsvp", "/{groupId}/events/{id}/rsvp", "/groups/{groupId}/events/{id}/rsvp"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Boolean>> rsvp(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String response,
            @RequestBody(required = false) Map<String, Object> body) {
        Long resolvedUserId = requireUserId(principal);
        String resolvedResponse = response;
        if ((resolvedResponse == null || resolvedResponse.isBlank()) && body != null) {
            Object statusObj = body.get("status") != null ? body.get("status") : body.get("response");
            if (statusObj != null) resolvedResponse = statusObj.toString();
        }
        if (resolvedResponse == null || resolvedResponse.isBlank()) {
            throw new IllegalArgumentException("RSVP response/status is required");
        }
        service.rsvpEvent(id, resolvedUserId, resolvedResponse);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @GetMapping({"/{id}/expenses", "/groups/{id}/expenses"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<GroupExpense>> expenses(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long currentUserId = requireUserId(principal);
        return ResponseEntity.ok(service.listExpenses(id, currentUserId));
    }

    @PostMapping({"/{id}/expenses", "/groups/{id}/expenses"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<GroupExpense> addExpense(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Long paidBy = requireUserId(principal);
        BigDecimal amount;
        try {
            amount = new BigDecimal(String.valueOf(body.get("amount")));
        } catch (Exception e) {
            throw new IllegalArgumentException("Valid expense amount is required");
        }
        String description = body.get("description") != null ? body.get("description").toString().trim() : "";
        if (description.isEmpty()) {
            throw new IllegalArgumentException("Expense description is required");
        }
        return ResponseEntity.ok(service.addExpense(id, paidBy, amount, description));
    }

    @PostMapping({"/expenses/{id}/settle", "/{groupId}/expenses/{id}/settle", "/groups/{groupId}/expenses/{id}/settle"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Boolean>> settle(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long resolvedMemberId = requireUserId(principal);
        service.settleExpense(id, resolvedMemberId);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @GetMapping({"/{id}/balance", "/groups/{id}/balance"})
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Object>> balance(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long resolvedUserId = requireUserId(principal);
        BigDecimal bal = service.getMyBalance(id, resolvedUserId);
        return ResponseEntity.ok(Map.of("groupId", id, "userId", resolvedUserId, "balance", bal));
    }
}
