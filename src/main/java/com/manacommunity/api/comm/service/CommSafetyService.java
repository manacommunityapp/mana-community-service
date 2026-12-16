package com.manacommunity.api.comm.service;

import com.manacommunity.api.comm.dto.CommSafetyDtos;
import com.manacommunity.api.comm.entity.*;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.enums.CommReportStatus;
import com.manacommunity.api.comm.repository.*;
import com.manacommunity.api.comm.util.UuidV7Generator;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.repository.AuditLogRepository;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.util.HtmlSanitizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Safety, moderation, privacy preference, push device session, and admin governance service
 * for the unified communication platform.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommSafetyService {

    private final CommBlockedUserRepository blockedUserRepository;
    private final CommMessageReportRepository reportRepository;
    private final CommMessageRepository messageRepository;
    private final CommConversationRepository conversationRepository;
    private final CommConversationMemberRepository memberRepository;
    private final CommUserPreferenceRepository preferenceRepository;
    private final CommDeviceSessionRepository deviceSessionRepository;
    private final AppUserRepository userRepository;
    private final CommRedisStateService redisStateService;
    private final AuditService auditService;

    @Autowired(required = false)
    private AuditLogRepository auditLogRepository;

    @Transactional
    public CommSafetyDtos.BlockedUserView blockUser(Long actorUserId, CommSafetyDtos.BlockUserRequest req) {
        if (req == null || req.targetUserId() == null) {
            throw new InvalidInputException("targetUserId is required");
        }
        if (Objects.equals(actorUserId, req.targetUserId())) {
            throw new InvalidInputException("You cannot block yourself");
        }
        AppUser target = userRepository.findById(req.targetUserId())
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", req.targetUserId()));

        CommBlockedUser blocked = blockedUserRepository
                .findByBlockerUserIdAndBlockedUserId(actorUserId, req.targetUserId())
                .orElseGet(() -> CommBlockedUser.builder()
                        .id(UuidV7Generator.next())
                        .blockerUserId(actorUserId)
                        .blockedUserId(req.targetUserId())
                        .communityId(target.getCommunity() != null ? target.getCommunity().getId() : null)
                        .build());

        blocked.setReason(HtmlSanitizer.sanitizePlainText(req.reason()));
        CommBlockedUser saved = blockedUserRepository.save(blocked);
        auditService.record(AuditAction.COMM_USER_BLOCKED, AuditModule.CHAT, "CommBlockedUser",
                saved.getId().toString(), null, "blocked=" + req.targetUserId());
        return new CommSafetyDtos.BlockedUserView(saved.getId(), target.getId(), target.getFullName(), saved.getReason(), saved.getCreatedAt());
    }

    @Transactional
    public void unblockUser(Long actorUserId, Long targetUserId) {
        blockedUserRepository.findByBlockerUserIdAndBlockedUserId(actorUserId, targetUserId)
                .ifPresent(entry -> {
                    blockedUserRepository.delete(entry);
                    auditService.record(AuditAction.COMM_USER_UNBLOCKED, AuditModule.CHAT, "CommBlockedUser",
                            entry.getId().toString(), "blocked=" + targetUserId, null);
                });
    }

    @Transactional(readOnly = true)
    public List<CommSafetyDtos.BlockedUserView> listBlockedUsers(Long actorUserId) {
        List<CommBlockedUser> rows = blockedUserRepository.findByBlockerUserIdOrderByCreatedAtDesc(actorUserId);
        Set<Long> targetIds = rows.stream().map(CommBlockedUser::getBlockedUserId).collect(Collectors.toSet());
        Map<Long, AppUser> users = userRepository.findAllById(targetIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        return rows.stream().map(r -> {
            AppUser u = users.get(r.getBlockedUserId());
            return new CommSafetyDtos.BlockedUserView(
                    r.getId(),
                    r.getBlockedUserId(),
                    u != null ? u.getFullName() : ("User #" + r.getBlockedUserId()),
                    r.getReason(),
                    r.getCreatedAt()
            );
        }).toList();
    }

    @Transactional
    public CommSafetyDtos.MessageReportView reportMessage(Long reporterUserId, CommSafetyDtos.ReportMessageRequest req) {
        if (req == null || req.messageId() == null || req.reasonCode() == null || req.reasonCode().isBlank()) {
            throw new InvalidInputException("messageId and reasonCode are required");
        }
        CommMessage msg = messageRepository.findFirstById(req.messageId())
                .orElseThrow(() -> new ResourceNotFoundException("CommMessage", req.messageId().toString()));
        if (!memberRepository.findByConversationIdAndUserId(msg.getConversationId(), reporterUserId)
                .map(CommConversationMember::getIsActive).orElse(false)) {
            throw new AccessDeniedException("Only active conversation members can report a message");
        }
        CommConversation conv = conversationRepository.findById(msg.getConversationId())
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", msg.getConversationId().toString()));

        CommMessageReport report = CommMessageReport.builder()
                .id(UuidV7Generator.next())
                .messageId(msg.getId())
                .conversationId(msg.getConversationId())
                .communityId(conv.getCommunityId())
                .reporterUserId(reporterUserId)
                .reasonCode(req.reasonCode().trim().toUpperCase())
                .details(HtmlSanitizer.sanitizePlainText(req.details()))
                .status(CommReportStatus.OPEN)
                .build();
        CommMessageReport saved = reportRepository.save(report);
        auditService.record(AuditAction.COMM_MESSAGE_REPORTED, AuditModule.CHAT, "CommMessageReport",
                saved.getId().toString(), null, saved.getReasonCode());
        return toReportView(saved);
    }

    @Transactional(readOnly = true)
    public List<CommSafetyDtos.MessageReportView> listReports(Long communityId, CommReportStatus status) {
        List<CommMessageReport> reports;
        if (communityId != null && status != null) {
            reports = reportRepository.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, status);
        } else if (communityId != null) {
            reports = reportRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);
        } else {
            reports = reportRepository.findAllByOrderByCreatedAtDesc();
            if (status != null) {
                reports = reports.stream().filter(r -> r.getStatus() == status).toList();
            }
        }
        return reports.stream().map(this::toReportView).toList();
    }

    @Transactional
    public CommSafetyDtos.MessageReportView reviewReport(Long adminUserId, UUID reportId, CommSafetyDtos.ReviewReportRequest req) {
        if (req == null || req.status() == null) {
            throw new InvalidInputException("status is required");
        }
        CommMessageReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new ResourceNotFoundException("CommMessageReport", reportId.toString()));
        report.setStatus(req.status());
        report.setReviewedBy(adminUserId);
        report.setReviewedAt(LocalDateTime.now());
        report.setResolutionNotes(HtmlSanitizer.sanitizePlainText(req.resolutionNotes()));

        if (Boolean.TRUE.equals(req.deleteMessage())) {
            messageRepository.findFirstById(report.getMessageId()).ifPresent(msg -> {
                msg.setIsDeleted(true);
                msg.setDeletedScope("MODERATED");
                msg.setDeletedBy(adminUserId);
                msg.setDeletedAt(LocalDateTime.now());
                msg.setContent("This message was removed by moderation.");
                messageRepository.save(msg);
            });
        }

        CommMessageReport saved = reportRepository.save(report);
        auditService.record(AuditAction.COMM_REPORT_REVIEWED, AuditModule.CHAT, "CommMessageReport",
                saved.getId().toString(), null, saved.getStatus().name());
        return toReportView(saved);
    }

    @Transactional(readOnly = true)
    public CommSafetyDtos.UserPreferenceDto getPreferences(Long userId) {
        return preferenceRepository.findById(userId)
                .map(this::toPreferenceDto)
                .orElse(new CommSafetyDtos.UserPreferenceDto(true, true, true, true, true, false, "22:00", "07:00", true));
    }

    @Transactional
    public CommSafetyDtos.UserPreferenceDto updatePreferences(Long userId, CommSafetyDtos.UserPreferenceDto dto) {
        if (dto == null) throw new InvalidInputException("Preference payload is required");
        CommUserPreference pref = preferenceRepository.findById(userId)
                .orElseGet(() -> CommUserPreference.builder().userId(userId).build());
        pref.setShowOnlineStatus(dto.showOnlineStatus());
        pref.setShowLastSeen(dto.showLastSeen());
        pref.setSendReadReceipts(dto.sendReadReceipts());
        pref.setMediaAutoDownload(dto.mediaAutoDownload());
        pref.setEnterToSend(dto.enterToSend());
        pref.setQuietHoursEnabled(dto.quietHoursEnabled());
        pref.setQuietStart(dto.quietStart());
        pref.setQuietEnd(dto.quietEnd());
        pref.setAllowNonContactDm(dto.allowNonContactDm());
        return toPreferenceDto(preferenceRepository.save(pref));
    }

    @Transactional
    public CommSafetyDtos.DeviceSessionView registerDevice(Long userId, CommSafetyDtos.RegisterDeviceRequest req) {
        if (req == null || req.deviceId() == null || req.deviceId().isBlank()) {
            throw new InvalidInputException("deviceId is required");
        }
        String cleanDeviceId = req.deviceId().trim();
        CommDeviceSession session = deviceSessionRepository.findByUserIdAndDeviceId(userId, cleanDeviceId)
                .orElseGet(() -> CommDeviceSession.builder()
                        .id(UuidV7Generator.next())
                        .userId(userId)
                        .deviceId(cleanDeviceId)
                        .build());
        session.setPlatform(req.platform() != null ? req.platform().trim().toUpperCase() : "WEB");
        session.setPushProvider(req.pushProvider() != null ? req.pushProvider().trim().toUpperCase() : "EXPO");
        session.setPushToken(req.pushToken());
        session.setAppVersion(req.appVersion());
        session.setIsActive(true);
        session.setRevokedAt(null);
        session.setLastSeenAt(LocalDateTime.now());
        CommDeviceSession saved = deviceSessionRepository.save(session);
        redisStateService.recordDeviceHeartbeat(userId, cleanDeviceId, null);
        auditService.record(AuditAction.COMM_DEVICE_REGISTERED, AuditModule.CHAT, "CommDeviceSession", saved.getId().toString());
        return toDeviceView(saved);
    }

    @Transactional
    public void revokeDevice(Long userId, String deviceId) {
        deviceSessionRepository.findByUserIdAndDeviceId(userId, deviceId).ifPresent(session -> {
            session.setIsActive(false);
            session.setPushToken(null);
            session.setRevokedAt(LocalDateTime.now());
            deviceSessionRepository.save(session);
            redisStateService.clearDeviceHeartbeat(userId, deviceId);
            auditService.record(AuditAction.COMM_DEVICE_REVOKED, AuditModule.CHAT, "CommDeviceSession", session.getId().toString());
        });
    }

    @Transactional(readOnly = true)
    public List<CommSafetyDtos.DeviceSessionView> listDevices(Long userId) {
        return deviceSessionRepository.findByUserIdAndIsActiveTrue(userId).stream()
                .map(this::toDeviceView)
                .toList();
    }

    @Transactional(readOnly = true)
    public CommSafetyDtos.AdminCommOverview getAdminOverview(Long communityId) {
        long totalConversations = communityId != null
                ? conversationRepository.countByCommunityIdAndIsActiveTrue(communityId)
                : conversationRepository.count();
        List<CommConversation> adminConvs = conversationRepository.findAllGroupsAndChannelsForAdmin(communityId);
        long broadcastChannels = adminConvs.stream()
                .filter(c -> Boolean.TRUE.equals(c.getIsActive()) && c.getType() == CommConversationType.ADMIN_BROADCAST)
                .count();
        long activeGroupsCount = adminConvs.stream()
                .filter(c -> Boolean.TRUE.equals(c.getIsActive()) && c.getType() != CommConversationType.ADMIN_BROADCAST)
                .count();
        long openReports = communityId != null
                ? reportRepository.countByCommunityIdAndStatus(communityId, CommReportStatus.OPEN)
                : reportRepository.countByStatus(CommReportStatus.OPEN);
        long activeConnections = redisStateService.countActiveDeviceConnections();

        List<CommDeviceSession> activeDeviceRows = deviceSessionRepository.findAll().stream()
                .filter(d -> Boolean.TRUE.equals(d.getIsActive()))
                .toList();
        if (communityId != null && !activeDeviceRows.isEmpty()) {
            Set<Long> devUserIds = activeDeviceRows.stream().map(CommDeviceSession::getUserId).collect(Collectors.toSet());
            Map<Long, AppUser> devUsers = userRepository.findAllById(devUserIds).stream()
                    .collect(Collectors.toMap(AppUser::getId, Function.identity()));
            activeDeviceRows = activeDeviceRows.stream()
                    .filter(d -> {
                        AppUser u = devUsers.get(d.getUserId());
                        return u != null && u.getCommunity() != null && Objects.equals(u.getCommunity().getId(), communityId);
                    })
                    .toList();
        }
        long activeDevices = activeDeviceRows.size();
        long totalMembersCount = memberRepository.countDistinctActiveUsersByCommunity(communityId);

        List<CommSafetyDtos.DailyActivityPoint> dailyActivity = buildLast7DaysActivity(communityId);
        long messagesToday = dailyActivity.isEmpty() ? 0L : dailyActivity.get(dailyActivity.size() - 1).messageCount();

        List<CommSafetyDtos.PendingJoinRequestView> pendingJoinRequests = listPendingJoinRequests(communityId);
        long pendingApprovalsCount = pendingJoinRequests.size()
                + adminConvs.stream().filter(c -> "PENDING".equalsIgnoreCase(c.getApprovalStatus())).count();

        List<CommSafetyDtos.MessageReportView> recent = listReports(communityId, null).stream().limit(25).toList();
        return new CommSafetyDtos.AdminCommOverview(
                totalConversations,
                broadcastChannels,
                openReports,
                activeConnections,
                activeDevices,
                recent,
                messagesToday,
                activeGroupsCount,
                totalMembersCount,
                pendingApprovalsCount,
                dailyActivity,
                pendingJoinRequests
        );
    }

    private List<CommSafetyDtos.DailyActivityPoint> buildLast7DaysActivity(Long communityId) {
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(6);
        Map<LocalDate, Long> countsByDay = new HashMap<>();
        try {
            List<Object[]> rows = messageRepository.countDailyMessagesSince(communityId, startDate.atStartOfDay());
            if (rows != null) {
                for (Object[] row : rows) {
                    if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                        LocalDate day = row[0] instanceof java.sql.Date sqlDate
                                ? sqlDate.toLocalDate()
                                : LocalDate.parse(row[0].toString());
                        long cnt = ((Number) row[1]).longValue();
                        countsByDay.put(day, cnt);
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Daily activity aggregation skipped: {}", e.getMessage());
        }
        List<CommSafetyDtos.DailyActivityPoint> points = new ArrayList<>(7);
        for (int i = 0; i < 7; i++) {
            LocalDate d = startDate.plusDays(i);
            String label = d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
            points.add(new CommSafetyDtos.DailyActivityPoint(label, d.toString(), countsByDay.getOrDefault(d, 0L)));
        }
        return points;
    }

    @Transactional(readOnly = true)
    public List<CommSafetyDtos.PendingJoinRequestView> listPendingJoinRequests(Long communityId) {
        List<CommConversationMember> pending = memberRepository.findPendingMemberApprovals(communityId);
        if (pending.isEmpty()) return List.of();
        Set<UUID> convIds = pending.stream().map(CommConversationMember::getConversationId).collect(Collectors.toSet());
        Set<Long> userIds = pending.stream().map(CommConversationMember::getUserId).collect(Collectors.toSet());
        Map<UUID, CommConversation> convs = conversationRepository.findAllById(convIds).stream()
                .collect(Collectors.toMap(CommConversation::getId, Function.identity()));
        Map<Long, AppUser> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        return pending.stream().map(m -> {
            CommConversation conv = convs.get(m.getConversationId());
            AppUser u = users.get(m.getUserId());
            return new CommSafetyDtos.PendingJoinRequestView(
                    m.getId(),
                    m.getConversationId(),
                    conv != null && conv.getTitle() != null ? conv.getTitle() : "Community Group",
                    m.getUserId(),
                    u != null ? u.getFullName() : ("User #" + m.getUserId()),
                    u != null ? u.getFlatNo() : null,
                    m.getJoinedAt()
            );
        }).toList();
    }

    @Transactional
    public void reviewPendingJoinRequest(Long adminUserId, UUID memberId, boolean approve) {
        CommConversationMember member = memberRepository.findById(memberId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversationMember", memberId.toString()));
        member.setApprovalStatus(approve ? "APPROVED" : "REJECTED");
        member.setIsActive(approve);
        if (!approve) {
            member.setLeftAt(LocalDateTime.now());
        }
        memberRepository.save(member);
        redisStateService.evictMembershipCache(member.getConversationId());
        auditService.record(AuditAction.COMM_MEMBER_UPDATED, AuditModule.CHAT, "CommConversationMember",
                memberId.toString(), "PENDING", member.getApprovalStatus());
    }

    @Transactional(readOnly = true)
    public List<CommSafetyDtos.AdminGroupView> listAdminConversations(Long communityId, String type) {
        List<CommConversation> rows = conversationRepository.findAllGroupsAndChannelsForAdmin(communityId);
        if (type != null && !type.isBlank() && !"ALL".equalsIgnoreCase(type)) {
            String normalized = type.trim().toUpperCase(Locale.ROOT);
            rows = rows.stream().filter(c -> {
                if ("CHANNELS".equals(normalized)) {
                    return Boolean.TRUE.equals(c.getBroadcastOnly()) || c.getType() == CommConversationType.ADMIN_BROADCAST;
                }
                if ("GROUPS".equals(normalized)) {
                    return !Boolean.TRUE.equals(c.getBroadcastOnly()) && c.getType() != CommConversationType.ADMIN_BROADCAST;
                }
                return c.getType().name().equalsIgnoreCase(normalized);
            }).toList();
        }
        return rows.stream().map(c -> toAdminGroupView(c)).toList();
    }

    @Transactional
    public CommSafetyDtos.AdminGroupView updateAdminConversationGovernance(
            Long adminUserId,
            UUID conversationId,
            Boolean broadcastOnly,
            Boolean isActive,
            Boolean requiresApproval,
            String approvalStatus,
            String visibility) {
        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));
        if (broadcastOnly != null) conv.setBroadcastOnly(broadcastOnly);
        if (isActive != null) conv.setIsActive(isActive);
        if (requiresApproval != null) conv.setRequiresApproval(requiresApproval);
        if (approvalStatus != null && !approvalStatus.isBlank()) {
            conv.setApprovalStatus(approvalStatus.trim().toUpperCase(Locale.ROOT));
            conv.setReviewedBy(adminUserId);
            conv.setReviewedAt(LocalDateTime.now());
        }
        if (visibility != null && !visibility.isBlank()) {
            conv.setVisibility(visibility.trim().toUpperCase(Locale.ROOT));
        }
        conv.setUpdatedAt(LocalDateTime.now());
        CommConversation saved = conversationRepository.save(conv);
        redisStateService.evictMembershipCache(conversationId);
        auditService.record(AuditAction.COMM_CONVERSATION_UPDATED, AuditModule.CHAT, "CommConversation",
                conversationId.toString(), null, "adminGovernanceUpdated");
        return toAdminGroupView(saved);
    }

    @Transactional(readOnly = true)
    public List<CommSafetyDtos.AdminDeviceView> listAdminDevices(Long communityId) {
        List<CommDeviceSession> sessions = deviceSessionRepository.findAll().stream()
                .filter(d -> Boolean.TRUE.equals(d.getIsActive()))
                .toList();
        if (sessions.isEmpty()) return List.of();
        Set<Long> userIds = sessions.stream().map(CommDeviceSession::getUserId).collect(Collectors.toSet());
        Map<Long, AppUser> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        return sessions.stream()
                .filter(d -> {
                    if (communityId == null) return true;
                    AppUser u = users.get(d.getUserId());
                    return u != null && u.getCommunity() != null && Objects.equals(u.getCommunity().getId(), communityId);
                })
                .sorted(Comparator.comparing(CommDeviceSession::getLastSeenAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(d -> {
                    AppUser u = users.get(d.getUserId());
                    return new CommSafetyDtos.AdminDeviceView(
                            d.getId(),
                            d.getUserId(),
                            u != null ? u.getFullName() : ("User #" + d.getUserId()),
                            d.getPlatform(),
                            d.getPushProvider(),
                            d.getAppVersion(),
                            Boolean.TRUE.equals(d.getIsActive()),
                            d.getLastSeenAt()
                    );
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CommSafetyDtos.AdminAuditLogView> listChatAuditLogs(int limit) {
        if (auditLogRepository == null) return List.of();
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        return auditLogRepository.search(AuditModule.CHAT.name(), null, null, PageRequest.of(0, safeLimit))
                .getContent()
                .stream()
                .map(a -> new CommSafetyDtos.AdminAuditLogView(
                        a.getId(), a.getUserId(), a.getAction(), a.getModule(),
                        a.getEntityName(), a.getEntityId(), a.getOldValue(), a.getNewValue(), a.getCreatedAt()
                ))
                .toList();
    }

    private CommSafetyDtos.AdminGroupView toAdminGroupView(CommConversation c) {
        long memberCount = memberRepository.countByConversationIdAndIsActiveTrue(c.getId());
        return new CommSafetyDtos.AdminGroupView(
                c.getId(),
                c.getCommunityId(),
                c.getTitle(),
                c.getDescription(),
                c.getType().name(),
                c.getScope().name(),
                c.getVisibility() != null ? c.getVisibility() : "COMMUNITY_PUBLIC",
                c.getApprovalStatus() != null ? c.getApprovalStatus() : "APPROVED",
                Boolean.TRUE.equals(c.getBroadcastOnly()),
                Boolean.TRUE.equals(c.getRequiresApproval()),
                Boolean.TRUE.equals(c.getIsActive()),
                memberCount,
                c.getLastMessageAt(),
                c.getCreatedAt()
        );
    }

    private CommSafetyDtos.UserPreferenceDto toPreferenceDto(CommUserPreference p) {
        return new CommSafetyDtos.UserPreferenceDto(
                Boolean.TRUE.equals(p.getShowOnlineStatus()),
                Boolean.TRUE.equals(p.getShowLastSeen()),
                Boolean.TRUE.equals(p.getSendReadReceipts()),
                Boolean.TRUE.equals(p.getMediaAutoDownload()),
                Boolean.TRUE.equals(p.getEnterToSend()),
                Boolean.TRUE.equals(p.getQuietHoursEnabled()),
                p.getQuietStart(),
                p.getQuietEnd(),
                Boolean.TRUE.equals(p.getAllowNonContactDm())
        );
    }

    private CommSafetyDtos.DeviceSessionView toDeviceView(CommDeviceSession s) {
        return new CommSafetyDtos.DeviceSessionView(
                s.getId(), s.getDeviceId(), s.getPlatform(), s.getPushProvider(),
                s.getAppVersion(), Boolean.TRUE.equals(s.getIsActive()), s.getLastSeenAt()
        );
    }

    private CommSafetyDtos.MessageReportView toReportView(CommMessageReport r) {
        String reporterName = userRepository.findById(r.getReporterUserId()).map(AppUser::getFullName)
                .orElse("User #" + r.getReporterUserId());
        CommMessage msg = messageRepository.findFirstById(r.getMessageId()).orElse(null);
        return new CommSafetyDtos.MessageReportView(
                r.getId(), r.getMessageId(), r.getConversationId(), r.getCommunityId(),
                r.getReporterUserId(), reporterName,
                msg != null ? msg.getContent() : null,
                msg != null ? msg.getSenderId() : null,
                r.getReasonCode(), r.getDetails(), r.getStatus(),
                r.getReviewedBy(), r.getReviewedAt(), r.getResolutionNotes(), r.getCreatedAt()
        );
    }
}
