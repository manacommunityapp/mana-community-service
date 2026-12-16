package com.manacommunity.api.comm.service;

import com.manacommunity.api.comm.dto.CommSafetyDtos;
import com.manacommunity.api.comm.entity.*;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.enums.CommReportStatus;
import com.manacommunity.api.comm.repository.*;
import com.manacommunity.api.comm.util.UuidV7Generator;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.util.HtmlSanitizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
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
        long broadcastChannels = communityId != null
                ? conversationRepository.findByCommunityIdAndTypeAndIsActiveTrueOrderByLastMessageAtDesc(
                        communityId, CommConversationType.ADMIN_BROADCAST).size()
                : conversationRepository.findAll().stream()
                        .filter(c -> Boolean.TRUE.equals(c.getIsActive()) && c.getType() == CommConversationType.ADMIN_BROADCAST)
                        .count();
        long openReports = communityId != null
                ? reportRepository.countByCommunityIdAndStatus(communityId, CommReportStatus.OPEN)
                : reportRepository.countByStatus(CommReportStatus.OPEN);
        long activeConnections = redisStateService.countActiveDeviceConnections();
        long activeDevices = deviceSessionRepository.findAll().stream()
                .filter(d -> Boolean.TRUE.equals(d.getIsActive()))
                .count();
        List<CommSafetyDtos.MessageReportView> recent = listReports(communityId, null).stream().limit(25).toList();
        return new CommSafetyDtos.AdminCommOverview(totalConversations, broadcastChannels, openReports, activeConnections, activeDevices, recent);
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
