package com.manacommunity.api.comm.controller;

import com.manacommunity.api.comm.dto.CommConversationDtos;
import com.manacommunity.api.comm.dto.CommMessageDtos;
import com.manacommunity.api.comm.dto.CommSafetyDtos;
import com.manacommunity.api.comm.enums.CommConversationScope;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.enums.CommMessageType;
import com.manacommunity.api.comm.enums.CommReportStatus;
import com.manacommunity.api.comm.service.CommEngineService;
import com.manacommunity.api.comm.service.CommSafetyService;
import com.manacommunity.api.comm.util.UuidV7Generator;
import com.manacommunity.api.common.response.ApiResponse;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Admin Communication Governance & Broadcast Channel API.
 */
@RestController
@RequestMapping("/api/admin/communication")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')")
@RequiredArgsConstructor
public class CommAdminController {

    private final CommSafetyService safetyService;
    private final CommEngineService commEngineService;
    private final AppUserRepository userRepository;
    private final LoggedInUserService loggedInUserService;
    private final CommunityMembershipService membershipService;

    private Long resolveScopedCommunityId(AppUser admin, Long requestedCommunityId, boolean allCommunities) {
        boolean isSuper = admin.hasRole("SUPER_ADMIN");
        if (allCommunities) {
            if (!isSuper && requestedCommunityId == null) {
                return admin.getCommunity() != null ? admin.getCommunity().getId() : null;
            }
            if (isSuper && requestedCommunityId == null) {
                return null;
            }
        }
        Long target = requestedCommunityId != null
                ? requestedCommunityId
                : (admin.getCommunity() != null ? admin.getCommunity().getId() : null);
        if (target != null && !isSuper && !membershipService.isUserAuthorizedForCommunity(admin, target)) {
            throw new AccessDeniedException("Not authorized to manage communication for community " + target);
        }
        return target;
    }

    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<CommSafetyDtos.AdminCommOverview>> getOverview(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(defaultValue = "false") boolean allCommunities) {
        AppUser admin = loggedInUserService.resolve(principal);
        Long scopedCommunityId = resolveScopedCommunityId(admin, communityId, allCommunities);
        return ResponseEntity.ok(ApiResponse.success(safetyService.getAdminOverview(scopedCommunityId)));
    }

    @GetMapping("/reports")
    public ResponseEntity<ApiResponse<List<CommSafetyDtos.MessageReportView>>> listReports(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(defaultValue = "false") boolean allCommunities,
            @RequestParam(required = false) CommReportStatus status) {
        AppUser admin = loggedInUserService.resolve(principal);
        Long scopedCommunityId = resolveScopedCommunityId(admin, communityId, allCommunities);
        return ResponseEntity.ok(ApiResponse.success(safetyService.listReports(scopedCommunityId, status)));
    }

    @PatchMapping("/reports/{reportId}")
    public ResponseEntity<ApiResponse<CommSafetyDtos.MessageReportView>> reviewReport(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID reportId,
            @RequestBody CommSafetyDtos.ReviewReportRequest request) {
        Long adminId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(safetyService.reviewReport(adminId, reportId, request)));
    }

    @GetMapping("/conversations")
    public ResponseEntity<ApiResponse<List<CommSafetyDtos.AdminGroupView>>> listConversations(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(defaultValue = "false") boolean allCommunities,
            @RequestParam(required = false) String type) {
        AppUser admin = loggedInUserService.resolve(principal);
        Long scopedCommunityId = resolveScopedCommunityId(admin, communityId, allCommunities);
        return ResponseEntity.ok(ApiResponse.success(safetyService.listAdminConversations(scopedCommunityId, type)));
    }

    public record UpdateGovernanceRequest(
            Boolean broadcastOnly,
            Boolean isActive,
            Boolean requiresApproval,
            String approvalStatus,
            String visibility
    ) {}

    @PatchMapping("/conversations/{id}")
    public ResponseEntity<ApiResponse<CommSafetyDtos.AdminGroupView>> updateConversationGovernance(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestBody UpdateGovernanceRequest request) {
        Long adminId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(safetyService.updateAdminConversationGovernance(
                adminId, convId,
                request != null ? request.broadcastOnly() : null,
                request != null ? request.isActive() : null,
                request != null ? request.requiresApproval() : null,
                request != null ? request.approvalStatus() : null,
                request != null ? request.visibility() : null
        )));
    }

    @PostMapping("/join-requests/{memberId}")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> reviewJoinRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID memberId,
            @RequestBody Map<String, Boolean> body) {
        Long adminId = loggedInUserService.resolve(principal).getId();
        boolean approve = body != null && Boolean.TRUE.equals(body.get("approve"));
        safetyService.reviewPendingJoinRequest(adminId, memberId, approve);
        return ResponseEntity.ok(ApiResponse.success(Map.of("approved", approve)));
    }

    @GetMapping("/devices")
    public ResponseEntity<ApiResponse<List<CommSafetyDtos.AdminDeviceView>>> listDevices(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(defaultValue = "false") boolean allCommunities) {
        AppUser admin = loggedInUserService.resolve(principal);
        Long scopedCommunityId = resolveScopedCommunityId(admin, communityId, allCommunities);
        return ResponseEntity.ok(ApiResponse.success(safetyService.listAdminDevices(scopedCommunityId)));
    }

    @GetMapping("/audit")
    public ResponseEntity<ApiResponse<List<CommSafetyDtos.AdminAuditLogView>>> listChatAuditLogs(
            @RequestParam(defaultValue = "40") int limit) {
        return ResponseEntity.ok(ApiResponse.success(safetyService.listChatAuditLogs(limit)));
    }

    public record AdminBroadcastRequest(
            Long communityId,
            String channelTitle,
            String content,
            boolean interCommunity
    ) {}

    @PostMapping("/broadcast")
    public ResponseEntity<ApiResponse<CommMessageDtos.MessageView>> sendBroadcast(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody AdminBroadcastRequest request) {
        AppUser admin = loggedInUserService.resolve(principal);
        Long communityId = resolveScopedCommunityId(admin, request.communityId(), request.interCommunity());

        List<Long> memberIds = communityId != null
                ? userRepository.findByCommunityIdAndIsActiveTrue(communityId).stream().map(AppUser::getId).toList()
                : List.of();

        String title = (request.channelTitle() != null && !request.channelTitle().isBlank())
                ? request.channelTitle().trim()
                : "Community Announcements";

        CommConversationDtos.ConversationView channel = commEngineService.createConversation(
                admin.getId(),
                new CommConversationDtos.CreateConversationRequest(
                        CommConversationType.ADMIN_BROADCAST,
                        request.interCommunity() ? CommConversationScope.INTER_COMMUNITY : CommConversationScope.SINGLE_COMMUNITY,
                        title,
                        "Official community announcement channel",
                        communityId,
                        "ADMIN_BROADCAST",
                        (communityId != null ? communityId : "GLOBAL") + ":" + title.toLowerCase().replaceAll("\\s+", "-"),
                        true,
                        false,
                        memberIds
                )
        );

        CommMessageDtos.MessageView sent = commEngineService.sendMessage(
                admin.getId(),
                channel.id(),
                new CommMessageDtos.SendMessageRequest(
                        UuidV7Generator.next(),
                        CommMessageType.TEXT,
                        request.content(),
                        java.util.Map.of("announcement", true),
                        null,
                        List.of()
                )
        );
        return ResponseEntity.ok(ApiResponse.success(sent));
    }
}
