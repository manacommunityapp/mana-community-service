package com.manacommunity.api.comm.dto;

import com.manacommunity.api.comm.enums.CommReportStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class CommSafetyDtos {
    private CommSafetyDtos() {}

    public record BlockUserRequest(Long targetUserId, String reason) {}

    public record BlockedUserView(
            UUID id,
            Long blockedUserId,
            String fullName,
            String reason,
            LocalDateTime createdAt
    ) {}

    public record ReportMessageRequest(UUID messageId, String reasonCode, String details) {}

    public record ReviewReportRequest(CommReportStatus status, String resolutionNotes, Boolean deleteMessage) {}

    public record MessageReportView(
            UUID id,
            UUID messageId,
            UUID conversationId,
            Long communityId,
            Long reporterUserId,
            String reporterName,
            String messageContent,
            Long senderId,
            String reasonCode,
            String details,
            CommReportStatus status,
            Long reviewedBy,
            LocalDateTime reviewedAt,
            String resolutionNotes,
            LocalDateTime createdAt
    ) {}

    public record UserPreferenceDto(
            boolean showOnlineStatus,
            boolean showLastSeen,
            boolean sendReadReceipts,
            boolean mediaAutoDownload,
            boolean enterToSend,
            boolean quietHoursEnabled,
            String quietStart,
            String quietEnd,
            boolean allowNonContactDm
    ) {}

    public record RegisterDeviceRequest(
            String deviceId,
            String platform,
            String pushProvider,
            String pushToken,
            String appVersion
    ) {}

    public record DeviceSessionView(
            UUID id,
            String deviceId,
            String platform,
            String pushProvider,
            String appVersion,
            boolean isActive,
            LocalDateTime lastSeenAt
    ) {}

    public record DailyActivityPoint(
            String day,
            String date,
            long messageCount
    ) {}

    public record AdminGroupView(
            UUID id,
            Long communityId,
            String title,
            String description,
            String type,
            String scope,
            String visibility,
            String approvalStatus,
            boolean broadcastOnly,
            boolean requiresApproval,
            boolean isActive,
            long memberCount,
            LocalDateTime lastMessageAt,
            LocalDateTime createdAt
    ) {}

    public record PendingJoinRequestView(
            UUID memberId,
            UUID conversationId,
            String groupTitle,
            Long userId,
            String userName,
            String flatNo,
            LocalDateTime requestedAt
    ) {}

    public record AdminDeviceView(
            UUID id,
            Long userId,
            String userName,
            String platform,
            String pushProvider,
            String appVersion,
            boolean isActive,
            LocalDateTime lastSeenAt
    ) {}

    public record AdminAuditLogView(
            Long id,
            Long userId,
            String action,
            String module,
            String entityName,
            String entityId,
            String oldValue,
            String newValue,
            LocalDateTime createdAt
    ) {}

    public record AdminCommOverview(
            long totalConversations,
            long activeBroadcastChannels,
            long openReports,
            long activeWsConnections,
            long activeDevices,
            List<MessageReportView> recentReports,
            long messagesToday,
            long activeGroupsCount,
            long totalMembersCount,
            long pendingApprovalsCount,
            List<DailyActivityPoint> dailyActivity,
            List<PendingJoinRequestView> pendingJoinRequests
    ) {
        public AdminCommOverview(
                long totalConversations,
                long activeBroadcastChannels,
                long openReports,
                long activeWsConnections,
                long activeDevices,
                List<MessageReportView> recentReports) {
            this(totalConversations, activeBroadcastChannels, openReports, activeWsConnections, activeDevices, recentReports,
                    0L, 0L, 0L, 0L, List.of(), List.of());
        }
    }
}
