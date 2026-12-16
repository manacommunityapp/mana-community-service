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
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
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

    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<CommSafetyDtos.AdminCommOverview>> getOverview(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        AppUser admin = loggedInUserService.resolve(principal);
        Long scopedCommunityId = communityId != null ? communityId
                : (admin.getCommunity() != null ? admin.getCommunity().getId() : null);
        return ResponseEntity.ok(ApiResponse.success(safetyService.getAdminOverview(scopedCommunityId)));
    }

    @GetMapping("/reports")
    public ResponseEntity<ApiResponse<List<CommSafetyDtos.MessageReportView>>> listReports(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) CommReportStatus status) {
        return ResponseEntity.ok(ApiResponse.success(safetyService.listReports(communityId, status)));
    }

    @PatchMapping("/reports/{reportId}")
    public ResponseEntity<ApiResponse<CommSafetyDtos.MessageReportView>> reviewReport(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID reportId,
            @RequestBody CommSafetyDtos.ReviewReportRequest request) {
        Long adminId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(safetyService.reviewReport(adminId, reportId, request)));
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
        Long communityId = request.communityId() != null ? request.communityId()
                : (admin.getCommunity() != null ? admin.getCommunity().getId() : null);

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
