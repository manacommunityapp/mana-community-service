package com.manacommunity.api.comm.controller;

import com.manacommunity.api.comm.dto.CommConversationDtos;
import com.manacommunity.api.comm.dto.CommMessageDtos;
import com.manacommunity.api.comm.dto.CommSafetyDtos;
import com.manacommunity.api.comm.dto.CommWsDtos;
import com.manacommunity.api.comm.enums.CommContextType;
import com.manacommunity.api.comm.service.CommEngineService;
import com.manacommunity.api.comm.service.CommMediaProcessorService;
import com.manacommunity.api.comm.service.CommSafetyService;
import com.manacommunity.api.comm.service.ContextualConversationService;
import com.manacommunity.api.common.response.ApiResponse;
import com.manacommunity.api.media.dto.MediaResponse;
import com.manacommunity.api.media.dto.PresignedUrlResponse;
import com.manacommunity.api.media.entity.MediaType;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Unified Communication Platform REST API covering personal, group, channel,
 * contextual module threads, safety/moderation, device sessions, and preferences.
 */
@RestController
@RequestMapping("/api/comm")
@RequiredArgsConstructor
public class CommController {

    private final CommEngineService commEngineService;
    private final CommSafetyService safetyService;
    private final CommMediaProcessorService mediaProcessorService;
    private final ContextualConversationService contextualConversationService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/conversations")
    public ResponseEntity<ApiResponse<List<CommConversationDtos.ConversationView>>> listConversations(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "ALL") String filter) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(commEngineService.listConversations(userId, filter)));
    }

    @PostMapping("/conversations")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> createConversation(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CommConversationDtos.CreateConversationRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(commEngineService.createConversation(userId, request)));
    }

    @PostMapping("/conversations/direct")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> startDirect(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Long> body) {
        Long userId = loggedInUserService.resolve(principal).getId();
        Long targetUserId = body != null ? body.get("targetUserId") : null;
        return ResponseEntity.ok(ApiResponse.success(commEngineService.createOrGetDirect(userId, targetUserId)));
    }

    @PostMapping("/conversations/saved-notes")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> getSavedNotes(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(commEngineService.getOrCreateSavedNotes(userId)));
    }

    @GetMapping("/conversations/{id}")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> getConversation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.getConversation(userId, convId)));
    }

    @PatchMapping("/conversations/{id}")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> updateConversation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestBody CommConversationDtos.UpdateConversationRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.updateConversation(userId, convId, request)));
    }

    @PatchMapping("/conversations/{id}/settings")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> updateMemberSettings(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestBody CommConversationDtos.UpdateMemberSettingsRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.updateMemberSettings(userId, convId, request)));
    }

    @PostMapping("/conversations/{id}/members")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> addMembers(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestBody CommConversationDtos.ManageMembersRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.addMembers(userId, convId, request)));
    }

    @DeleteMapping("/conversations/{id}/members/{targetUserId}")
    public ResponseEntity<ApiResponse<Void>> removeMember(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @PathVariable Long targetUserId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        commEngineService.removeMember(userId, convId, targetUserId);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PostMapping("/conversations/{id}/invites")
    public ResponseEntity<ApiResponse<CommConversationDtos.GroupInviteView>> createInvite(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestBody(required = false) CommConversationDtos.CreateInviteRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.createInvite(userId, convId, request)));
    }

    @PostMapping("/invites/join")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> joinByInvite(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, String> body) {
        Long userId = loggedInUserService.resolve(principal).getId();
        String code = body != null ? body.get("inviteCode") : null;
        return ResponseEntity.ok(ApiResponse.success(commEngineService.joinByInviteCode(userId, code)));
    }

    @GetMapping("/discover")
    public ResponseEntity<ApiResponse<List<CommConversationDtos.ConversationView>>> discoverGroups(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(commEngineService.discoverGroups(userId, communityId)));
    }

    @PostMapping("/conversations/{id}/join")
    public ResponseEntity<ApiResponse<Map<String, Object>>> joinGroup(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.joinDiscoverableGroup(userId, convId)));
    }

    @PostMapping("/conversations/{id}/acknowledge")
    public ResponseEntity<ApiResponse<Map<String, Object>>> acknowledgeAnnouncement(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.acknowledgeAnnouncement(userId, convId)));
    }

    @GetMapping("/announcements/acks")
    public ResponseEntity<ApiResponse<List<UUID>>> listAnnouncementAcks(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(commEngineService.listAcknowledgedAnnouncementIds(userId)));
    }

    @GetMapping("/conversations/{id}/messages")
    public ResponseEntity<ApiResponse<CommMessageDtos.MessagePageView>> getMessages(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestParam(required = false) Long beforeSeq,
            @RequestParam(required = false) Long afterSeq,
            @RequestParam(defaultValue = "40") int limit) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.getMessages(userId, convId, beforeSeq, afterSeq, limit)));
    }

    @PostMapping("/conversations/{id}/messages")
    public ResponseEntity<ApiResponse<CommMessageDtos.MessageView>> sendMessage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestBody CommMessageDtos.SendMessageRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.sendMessage(userId, convId, request)));
    }

    @GetMapping("/conversations/{id}/sync")
    public ResponseEntity<ApiResponse<CommWsDtos.SyncCompletePayload>> syncConversation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestParam(defaultValue = "0") long afterSeq) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.syncConversation(userId, convId, afterSeq)));
    }

    @PatchMapping("/conversations/{id}/messages/{messageId}")
    public ResponseEntity<ApiResponse<CommMessageDtos.MessageView>> editMessage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @PathVariable UUID messageId,
            @RequestBody CommMessageDtos.EditMessageRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(
                commEngineService.editMessage(userId, convId, messageId, request != null ? request.content() : null)));
    }

    @GetMapping("/conversations/{id}/messages/{messageId}/history")
    public ResponseEntity<ApiResponse<List<CommMessageDtos.EditHistoryView>>> getEditHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @PathVariable UUID messageId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.getEditHistory(userId, convId, messageId)));
    }

    @DeleteMapping("/conversations/{id}/messages/{messageId}")
    public ResponseEntity<ApiResponse<Void>> deleteMessage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @PathVariable UUID messageId,
            @RequestParam(defaultValue = "EVERYONE") String scope) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        commEngineService.deleteMessage(userId, convId, messageId, scope);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PostMapping("/conversations/{id}/messages/{messageId}/pin")
    public ResponseEntity<ApiResponse<CommMessageDtos.MessageView>> togglePin(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @PathVariable UUID messageId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.togglePin(userId, convId, messageId)));
    }

    @GetMapping("/conversations/{id}/pinned")
    public ResponseEntity<ApiResponse<List<CommMessageDtos.MessageView>>> listPinned(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.listPinnedMessages(userId, convId)));
    }

    @PostMapping("/messages/{messageId}/star")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> toggleStar(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID messageId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        boolean starred = commEngineService.toggleStar(userId, messageId);
        return ResponseEntity.ok(ApiResponse.success(Map.of("starred", starred)));
    }

    @GetMapping("/messages/starred")
    public ResponseEntity<ApiResponse<List<CommMessageDtos.MessageView>>> listStarred(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(commEngineService.listStarred(userId)));
    }

    @PostMapping("/messages/{messageId}/forward")
    public ResponseEntity<ApiResponse<List<CommMessageDtos.MessageView>>> forwardMessage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID messageId,
            @RequestBody CommMessageDtos.ForwardMessageRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(
                commEngineService.forwardMessage(userId, messageId, request != null ? request.targetConversationIds() : List.of())));
    }

    @PostMapping("/conversations/{id}/messages/{messageId}/reactions")
    public ResponseEntity<ApiResponse<CommMessageDtos.MessageView>> react(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @PathVariable UUID messageId,
            @RequestBody CommMessageDtos.ReactionRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(
                commEngineService.updateReaction(userId, convId, messageId, request != null ? request.emoji() : null, false, false)));
    }

    @PostMapping("/conversations/{id}/messages/{messageId}/poll/vote")
    public ResponseEntity<ApiResponse<CommMessageDtos.MessageView>> votePoll(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @PathVariable UUID messageId,
            @RequestBody CommMessageDtos.PollVoteRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(
                commEngineService.votePoll(userId, convId, messageId, request != null ? request.optionId() : null)));
    }

    @PostMapping("/conversations/{id}/read")
    public ResponseEntity<ApiResponse<Void>> markRead(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestBody(required = false) CommMessageDtos.ReadReceiptRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        commEngineService.markRead(userId, convId, request);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @GetMapping("/messages/search")
    public ResponseEntity<ApiResponse<List<CommMessageDtos.MessageView>>> searchMessages(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam String q,
            @RequestParam(required = false) String conversationId,
            @RequestParam(defaultValue = "30") int limit) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = conversationId != null && !conversationId.isBlank()
                ? commEngineService.resolveConversationUuid(conversationId) : null;
        return ResponseEntity.ok(ApiResponse.success(commEngineService.searchMessages(userId, convId, q, limit)));
    }

    @GetMapping("/conversations/{id}/media")
    public ResponseEntity<ApiResponse<List<CommMessageDtos.AttachmentView>>> getMediaGallery(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestParam(defaultValue = "60") int limit) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.listMediaGallery(userId, convId, limit)));
    }

    @GetMapping("/conversations/{id}/documents")
    public ResponseEntity<ApiResponse<List<CommMessageDtos.AttachmentView>>> getSharedDocuments(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestParam(defaultValue = "60") int limit) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(commEngineService.listSharedDocuments(userId, convId, limit)));
    }

    @GetMapping("/attachments/{attachmentId}")
    public ResponseEntity<ApiResponse<CommMessageDtos.AttachmentView>> getAttachmentUrl(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID attachmentId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(commEngineService.getAuthorizedAttachment(userId, attachmentId)));
    }

    @GetMapping("/attachments/{attachmentId}/download-url")
    public ResponseEntity<ApiResponse<Map<String, String>>> getAuthorizedDownloadUrl(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID attachmentId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(
                Map.of("url", mediaProcessorService.getAuthorizedDownloadUrl(userId, attachmentId))));
    }

    public record PresignChatMediaRequest(
            String conversationId,
            String fileName,
            String mimeType,
            long fileSize,
            MediaType mediaType
    ) {}

    @PostMapping("/attachments/presign")
    public ResponseEntity<ApiResponse<PresignedUrlResponse>> presignChatAttachment(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody PresignChatMediaRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(request.conversationId());
        return ResponseEntity.ok(ApiResponse.success(mediaProcessorService.createPresignedChatUpload(
                userId, convId, request.fileName(), request.mimeType(), request.fileSize(), request.mediaType())));
    }

    @PostMapping(value = "/conversations/{id}/attachments/upload", consumes = "multipart/form-data")
    public ResponseEntity<ApiResponse<MediaResponse>> uploadChatAttachment(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id,
            @RequestPart("file") MultipartFile file) {
        Long userId = loggedInUserService.resolve(principal).getId();
        UUID convId = commEngineService.resolveConversationUuid(id);
        return ResponseEntity.ok(ApiResponse.success(mediaProcessorService.uploadChatMediaDirect(userId, convId, file)));
    }

    public record OpenContextThreadRequest(
            CommContextType contextType,
            String contextId,
            String title,
            Long communityId,
            List<Long> participantUserIds
    ) {}

    @PostMapping("/context/open")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> openContextThread(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody OpenContextThreadRequest request) {
        var actor = loggedInUserService.resolve(principal);
        Long communityId = request.communityId() != null ? request.communityId()
                : (actor.getCommunity() != null ? actor.getCommunity().getId() : null);
        return ResponseEntity.ok(ApiResponse.success(contextualConversationService.openOrGetContextualThread(
                actor.getId(), request.contextType(), request.contextId(), request.title(),
                communityId, request.participantUserIds())));
    }

    @GetMapping("/context/{contextType}/{contextId}")
    public ResponseEntity<ApiResponse<CommConversationDtos.ConversationView>> getContextThread(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable CommContextType contextType,
            @PathVariable String contextId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(
                contextualConversationService.findExistingContextThread(userId, contextType, contextId).orElse(null)));
    }

    @GetMapping("/contacts")
    public ResponseEntity<ApiResponse<List<CommConversationDtos.MemberView>>> searchContacts(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String q) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(commEngineService.searchContacts(userId, communityId, q)));
    }

    @PostMapping("/blocks")
    public ResponseEntity<ApiResponse<CommSafetyDtos.BlockedUserView>> blockUser(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CommSafetyDtos.BlockUserRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(safetyService.blockUser(userId, request)));
    }

    @DeleteMapping("/blocks/{targetUserId}")
    public ResponseEntity<ApiResponse<Void>> unblockUser(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long targetUserId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        safetyService.unblockUser(userId, targetUserId);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @GetMapping("/blocks")
    public ResponseEntity<ApiResponse<List<CommSafetyDtos.BlockedUserView>>> listBlocked(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(safetyService.listBlockedUsers(userId)));
    }

    @PostMapping("/reports")
    public ResponseEntity<ApiResponse<CommSafetyDtos.MessageReportView>> reportMessage(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CommSafetyDtos.ReportMessageRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(safetyService.reportMessage(userId, request)));
    }

    @GetMapping("/preferences")
    public ResponseEntity<ApiResponse<CommSafetyDtos.UserPreferenceDto>> getPreferences(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(safetyService.getPreferences(userId)));
    }

    @PutMapping("/preferences")
    public ResponseEntity<ApiResponse<CommSafetyDtos.UserPreferenceDto>> updatePreferences(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CommSafetyDtos.UserPreferenceDto request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(safetyService.updatePreferences(userId, request)));
    }

    @PostMapping("/devices/register")
    public ResponseEntity<ApiResponse<CommSafetyDtos.DeviceSessionView>> registerDevice(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CommSafetyDtos.RegisterDeviceRequest request) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(safetyService.registerDevice(userId, request)));
    }

    @GetMapping("/devices")
    public ResponseEntity<ApiResponse<List<CommSafetyDtos.DeviceSessionView>>> listDevices(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        return ResponseEntity.ok(ApiResponse.success(safetyService.listDevices(userId)));
    }

    @DeleteMapping("/devices/{deviceId}")
    public ResponseEntity<ApiResponse<Void>> revokeDevice(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String deviceId) {
        Long userId = loggedInUserService.resolve(principal).getId();
        safetyService.revokeDevice(userId, deviceId);
        return ResponseEntity.ok(ApiResponse.success(null));
    }
}
