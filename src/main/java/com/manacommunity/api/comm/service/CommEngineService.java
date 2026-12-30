package com.manacommunity.api.comm.service;

import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.chat.engine.ChatModerationEngine;
import com.manacommunity.api.comm.dto.CommConversationDtos;
import com.manacommunity.api.comm.dto.CommMessageDtos;
import com.manacommunity.api.comm.dto.CommWsDtos;
import com.manacommunity.api.comm.entity.*;
import com.manacommunity.api.comm.enums.*;
import com.manacommunity.api.comm.event.CommMessageCommittedEvent;
import com.manacommunity.api.comm.repository.*;
import com.manacommunity.api.comm.util.UuidV7Generator;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.util.HtmlSanitizer;
import com.manacommunity.platform.websocket.ChatEventRedisPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Centralized Communication Engine powering all WhatsApp-like real-time chat,
 * group channels, contextual business module threads, and legacy bridge operations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommEngineService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final CommConversationRepository conversationRepository;
    private final CommConversationMemberRepository memberRepository;
    private final CommConversationSequenceRepository sequenceRepository;
    private final CommMessageRepository messageRepository;
    private final CommAttachmentRepository attachmentRepository;
    private final CommMessageEditHistoryRepository editHistoryRepository;
    private final CommMessageReactionRepository reactionRepository;
    private final CommMessageDeliveryReceiptRepository deliveryReceiptRepository;
    private final CommMessageReadReceiptRepository readReceiptRepository;
    private final CommMessageMentionRepository mentionRepository;
    private final CommGroupInvitationRepository invitationRepository;
    private final CommStarredMessageRepository starredRepository;
    private final CommBlockedUserRepository blockedUserRepository;
    private final CommUserPreferenceRepository preferenceRepository;
    private final CommPollVoteRepository pollVoteRepository;
    private final AppUserRepository userRepository;
    private final CommRedisStateService redisStateService;
    private final CommOutboxService outboxService;
    private final CommViewAssembler viewAssembler;
    private final ChatModerationEngine moderationEngine;
    private final CommunityMembershipService membershipService;
    private final ChatEventRedisPublisher eventPublisher;
    private final ApplicationEventPublisher domainEventPublisher;
    private final AuditService auditService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CommAnnouncementAckRepository announcementAckRepository;

    public UUID resolveConversationUuid(String idOrLegacy) {
        if (idOrLegacy == null || idOrLegacy.isBlank()) {
            throw new InvalidInputException("Conversation id is required");
        }
        try {
            return UUID.fromString(idOrLegacy.trim());
        } catch (IllegalArgumentException ignored) {
            try {
                long legacyId = Long.parseLong(idOrLegacy.trim());
                return conversationRepository.findByLegacyId(legacyId)
                        .map(CommConversation::getId)
                        .orElseThrow(() -> new ResourceNotFoundException("CommConversation", idOrLegacy));
            } catch (NumberFormatException nfe) {
                throw new InvalidInputException("Invalid conversation identifier: " + idOrLegacy);
            }
        }
    }

    @Transactional
    public CommConversationDtos.ConversationView createOrGetDirect(Long userId, Long targetUserId) {
        if (targetUserId == null) {
            throw new InvalidInputException("targetUserId is required");
        }
        if (Objects.equals(userId, targetUserId)) {
            return getOrCreateSavedNotes(userId);
        }
        if (blockedUserRepository.isBlockedEitherWay(userId, targetUserId)) {
            throw new AccessDeniedException("Cannot start direct conversation with blocked user");
        }
        AppUser actor = userRepository.findByIdWithCommunity(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", userId));
        AppUser target = userRepository.findByIdWithCommunity(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", targetUserId));

        CommUserPreference targetPref = preferenceRepository.findById(targetUserId).orElse(null);
        if (targetPref != null && !Boolean.TRUE.equals(targetPref.getAllowNonContactDm())) {
            Long c1 = actor.getCommunity() != null ? actor.getCommunity().getId() : null;
            Long c2 = target.getCommunity() != null ? target.getCommunity().getId() : null;
            if (!Objects.equals(c1, c2)) {
                throw new AccessDeniedException("User has disabled DMs outside their community");
            }
        }

        List<UUID> existingIds = conversationRepository.findDirectConversationIds(userId, targetUserId);
        if (!existingIds.isEmpty()) {
            CommConversation existing = conversationRepository.findById(existingIds.get(0)).orElseThrow();
            CommConversationMember me = requireActiveMembership(existing.getId(), userId);
            return viewAssembler.toConversationView(existing, me, userId);
        }

        Long c1 = actor.getCommunity() != null ? actor.getCommunity().getId() : null;
        Long c2 = target.getCommunity() != null ? target.getCommunity().getId() : null;
        CommConversationScope scope = (c1 != null && c1.equals(c2))
                ? CommConversationScope.SINGLE_COMMUNITY
                : CommConversationScope.INTER_COMMUNITY;

        CommConversationDtos.CreateConversationRequest req = new CommConversationDtos.CreateConversationRequest(
                CommConversationType.DIRECT,
                scope,
                null,
                null,
                c1,
                null,
                null,
                false,
                false,
                List.of(targetUserId)
        );
        return createConversation(userId, req);
    }

    @Transactional
    public CommConversationDtos.ConversationView getOrCreateSavedNotes(Long userId) {
        Optional<CommConversation> existing = conversationRepository.findSavedNotesConversation(userId);
        if (existing.isPresent()) {
            CommConversation conv = existing.get();
            CommConversationMember me = requireActiveMembership(conv.getId(), userId);
            return viewAssembler.toConversationView(conv, me, userId);
        }
        AppUser actor = userRepository.findByIdWithCommunity(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", userId));
        CommConversationDtos.CreateConversationRequest req = new CommConversationDtos.CreateConversationRequest(
                CommConversationType.SAVED_NOTES,
                CommConversationScope.SINGLE_COMMUNITY,
                "Saved Messages",
                "Personal encrypted-ready notebook and pinned bookmarks",
                actor.getCommunity() != null ? actor.getCommunity().getId() : null,
                "SAVED_NOTES",
                String.valueOf(userId),
                false,
                false,
                List.of()
        );
        return createConversation(userId, req);
    }

    @Transactional
    public CommConversationDtos.ConversationView createConversation(
            Long creatorId,
            CommConversationDtos.CreateConversationRequest req) {
        if (req == null) {
            throw new InvalidInputException("Request payload is required");
        }
        CommConversationType type = req.type() != null ? req.type() : CommConversationType.GROUP;
        AppUser creator = userRepository.findByIdWithCommunity(creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", creatorId));

        Long communityId = req.communityId() != null
                ? req.communityId()
                : (creator.getCommunity() != null ? creator.getCommunity().getId() : null);

        CommConversationScope scope = req.scope() != null
                ? req.scope()
                : (type == CommConversationType.INTER_COMMUNITY
                        ? CommConversationScope.INTER_COMMUNITY
                        : CommConversationScope.SINGLE_COMMUNITY);

        if (scope == CommConversationScope.SINGLE_COMMUNITY && communityId != null
                && !membershipService.isUserAuthorizedForCommunity(creatorId, communityId)) {
            throw new AccessDeniedException("User is not authorized in community " + communityId);
        }

        // Idempotent reuse for contextual threads
        if (req.contextType() != null && !req.contextType().isBlank()
                && req.contextId() != null && !req.contextId().isBlank()) {
            Optional<CommConversation> existingCtx = conversationRepository
                    .findFirstByContextTypeAndContextIdAndIsActiveTrue(req.contextType().trim(), req.contextId().trim());
            if (existingCtx.isPresent()) {
                CommConversation conv = existingCtx.get();
                ensureMembersAdded(conv.getId(), req.memberUserIds(), CommMemberRole.MEMBER);
                CommConversationMember me = ensureSingleMember(conv.getId(), creatorId, CommMemberRole.MEMBER);
                return viewAssembler.toConversationView(conv, me, creatorId);
            }
        }

        // Idempotent reuse for named sports/group chats created concurrently
        String cleanTitle = HtmlSanitizer.sanitizePlainText(req.title());
        if ((type == CommConversationType.GROUP || type == CommConversationType.SPORTS_GROUP || type == CommConversationType.EVENT_GROUP)
                && cleanTitle != null && !cleanTitle.isBlank()) {
            List<CommConversation> matches = conversationRepository.findByTypeAndTitleAndCommunity(type, cleanTitle, communityId);
            if (!matches.isEmpty()) {
                CommConversation conv = matches.get(0);
                ensureMembersAdded(conv.getId(), req.memberUserIds(), CommMemberRole.MEMBER);
                CommConversationMember me = ensureSingleMember(conv.getId(), creatorId, CommMemberRole.MEMBER);
                return viewAssembler.toConversationView(conv, me, creatorId);
            }
        }

        UUID convId = UuidV7Generator.next();
        LocalDateTime now = LocalDateTime.now();
        CommConversation conv = CommConversation.builder()
                .id(convId)
                .communityId(communityId)
                .scope(scope)
                .type(type)
                .title(cleanTitle)
                .description(HtmlSanitizer.sanitizePlainText(req.description()))
                .contextType(req.contextType() != null ? req.contextType().trim().toUpperCase() : null)
                .contextId(req.contextId() != null ? req.contextId().trim() : null)
                .broadcastOnly(Boolean.TRUE.equals(req.broadcastOnly()) || type == CommConversationType.ADMIN_BROADCAST)
                .isEncrypted(Boolean.TRUE.equals(req.isEncrypted()))
                .isActive(true)
                .createdBy(creatorId)
                .lastMessageSeq(0L)
                .lastMessageAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();
        conversationRepository.save(conv);

        CommConversationSequence sequence = CommConversationSequence.builder()
                .conversationId(convId)
                .nextSeq(0L)
                .updatedAt(now)
                .build();
        sequenceRepository.save(sequence);

        CommMemberRole creatorRole = (type == CommConversationType.DIRECT || type == CommConversationType.SAVED_NOTES)
                ? CommMemberRole.MEMBER
                : CommMemberRole.OWNER;
        CommConversationMember creatorMember = ensureSingleMember(convId, creatorId, creatorRole);

        List<Long> additionalIds = req.memberUserIds() != null ? req.memberUserIds() : List.of();
        ensureMembersAdded(convId, additionalIds, CommMemberRole.MEMBER);

        Set<Long> allMemberIds = new LinkedHashSet<>();
        allMemberIds.add(creatorId);
        allMemberIds.addAll(additionalIds);
        redisStateService.cacheMembers(convId, allMemberIds);

        auditService.record(AuditAction.COMM_CONVERSATION_CREATED, AuditModule.CHAT, "CommConversation",
                convId.toString(), null, type.name());

        return viewAssembler.toConversationView(conv, creatorMember, creatorId);
    }

    @Transactional(readOnly = true)
    public List<CommConversationDtos.ConversationView> listConversations(Long userId, String filter) {
        List<CommConversationMember> memberships = memberRepository.findActiveMembershipsOrdered(userId);
        if (memberships.isEmpty()) return List.of();

        List<UUID> convIds = memberships.stream().map(CommConversationMember::getConversationId).toList();
        Map<UUID, CommConversationMember> memberByConv = memberships.stream()
                .collect(Collectors.toMap(CommConversationMember::getConversationId, Function.identity(), (a, b) -> a));

        Map<UUID, CommConversation> convById = conversationRepository.findAllById(convIds).stream()
                .filter(c -> Boolean.TRUE.equals(c.getIsActive()))
                .collect(Collectors.toMap(CommConversation::getId, Function.identity()));

        List<CommConversation> orderedConvs = convIds.stream()
                .map(convById::get)
                .filter(Objects::nonNull)
                .toList();

        List<CommConversationDtos.ConversationView> views = viewAssembler.toConversationViews(orderedConvs, memberByConv, userId);
        String normalizedFilter = filter != null ? filter.trim().toUpperCase() : "ALL";
        return switch (normalizedFilter) {
            case "ARCHIVED" -> views.stream().filter(CommConversationDtos.ConversationView::isArchived).toList();
            case "UNREAD" -> views.stream().filter(v -> !v.isArchived() && v.unreadCount() > 0).toList();
            case "DIRECT" -> views.stream().filter(v -> !v.isArchived() && v.type() == CommConversationType.DIRECT).toList();
            case "GROUPS" -> views.stream().filter(v -> !v.isArchived() && v.isGroup() && v.type() != CommConversationType.ADMIN_BROADCAST).toList();
            case "CHANNELS" -> views.stream().filter(v -> !v.isArchived() && v.type() == CommConversationType.ADMIN_BROADCAST).toList();
            default -> views.stream().filter(v -> !v.isArchived()).toList();
        };
    }

    @Transactional(readOnly = true)
    public CommConversationDtos.ConversationView getConversation(Long userId, UUID conversationId) {
        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));
        CommConversationMember me = requireActiveMembership(conversationId, userId);
        return viewAssembler.toConversationView(conv, me, userId);
    }

    @Transactional
    public CommConversationDtos.ConversationView updateConversation(
            Long actorUserId,
            UUID conversationId,
            CommConversationDtos.UpdateConversationRequest req) {
        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));
        CommConversationMember me = requireAdminOrOwner(conversationId, actorUserId);

        if (req.title() != null) conv.setTitle(HtmlSanitizer.sanitizePlainText(req.title()));
        if (req.description() != null) conv.setDescription(HtmlSanitizer.sanitizePlainText(req.description()));
        if (req.avatarMediaId() != null) conv.setAvatarMediaId(req.avatarMediaId());
        if (req.broadcastOnly() != null) conv.setBroadcastOnly(req.broadcastOnly());
        conv.setUpdatedAt(LocalDateTime.now());
        conversationRepository.save(conv);
        auditService.record(AuditAction.COMM_CONVERSATION_UPDATED, AuditModule.CHAT, "CommConversation", conversationId.toString());
        return viewAssembler.toConversationView(conv, me, actorUserId);
    }

    @Transactional
    public CommConversationDtos.ConversationView updateMemberSettings(
            Long userId,
            UUID conversationId,
            CommConversationDtos.UpdateMemberSettingsRequest req) {
        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));
        CommConversationMember me = requireActiveMembership(conversationId, userId);

        if (req.isMuted() != null) me.setIsMuted(req.isMuted());
        if (req.mutedUntil() != null) me.setMutedUntil(req.mutedUntil());
        if (req.isArchived() != null) me.setIsArchived(req.isArchived());
        if (req.isPinned() != null) me.setIsPinned(req.isPinned());
        memberRepository.save(me);
        return viewAssembler.toConversationView(conv, me, userId);
    }

    @Transactional
    public CommConversationDtos.ConversationView addMembers(
            Long actorUserId,
            UUID conversationId,
            CommConversationDtos.ManageMembersRequest req) {
        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));
        CommConversationMember me = requireAdminOrOwner(conversationId, actorUserId);
        CommMemberRole role = req.role() != null ? req.role() : CommMemberRole.MEMBER;
        ensureMembersAdded(conversationId, req.userIds(), role);
        redisStateService.evictMembershipCache(conversationId);
        auditService.record(AuditAction.COMM_MEMBER_UPDATED, AuditModule.CHAT, "CommConversation",
                conversationId.toString(), null, "added=" + (req.userIds() != null ? req.userIds().size() : 0));
        return viewAssembler.toConversationView(conv, me, actorUserId);
    }

    @Transactional
    public void removeMember(Long actorUserId, UUID conversationId, Long targetUserId) {
        if (!Objects.equals(actorUserId, targetUserId)) {
            requireAdminOrOwner(conversationId, actorUserId);
        } else {
            requireActiveMembership(conversationId, actorUserId);
        }
        memberRepository.findByConversationIdAndUserId(conversationId, targetUserId).ifPresent(member -> {
            member.setIsActive(false);
            member.setLeftAt(LocalDateTime.now());
            memberRepository.save(member);
        });
        redisStateService.evictMembershipCache(conversationId);
        auditService.record(AuditAction.COMM_MEMBER_UPDATED, AuditModule.CHAT, "CommConversation",
                conversationId.toString(), null, "removed=" + targetUserId);
    }

    @Transactional
    public CommConversationDtos.GroupInviteView createInvite(
            Long actorUserId,
            UUID conversationId,
            CommConversationDtos.CreateInviteRequest req) {
        requireAdminOrOwner(conversationId, actorUserId);
        String rawCode = generateInviteCode();
        String hash = sha256(rawCode);
        int hours = req != null && req.expiresInHours() != null && req.expiresInHours() > 0
                ? req.expiresInHours() : 72;
        CommGroupInvitation inv = CommGroupInvitation.builder()
                .id(UuidV7Generator.next())
                .conversationId(conversationId)
                .tokenHash(hash)
                .invitedBy(actorUserId)
                .invitedUserId(req != null ? req.invitedUserId() : null)
                .maxUses(req != null ? req.maxUses() : 50)
                .expiresAt(LocalDateTime.now().plusHours(hours))
                .status("ACTIVE")
                .build();
        CommGroupInvitation saved = invitationRepository.save(inv);
        return new CommConversationDtos.GroupInviteView(
                saved.getId(), conversationId, rawCode, saved.getStatus(),
                saved.getMaxUses(), saved.getUseCount(), saved.getExpiresAt(), saved.getCreatedAt()
        );
    }

    @Transactional
    public CommConversationDtos.ConversationView joinByInviteCode(Long userId, String inviteCode) {
        if (inviteCode == null || inviteCode.isBlank()) {
            throw new InvalidInputException("inviteCode is required");
        }
        CommGroupInvitation inv = invitationRepository.findByTokenHash(sha256(inviteCode.trim()))
                .orElseThrow(() -> new ResourceNotFoundException("GroupInvitation", "inviteCode"));
        if (!"ACTIVE".equalsIgnoreCase(inv.getStatus())) {
            throw new InvalidInputException("Invitation is no longer active");
        }
        if (inv.getExpiresAt() != null && inv.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new InvalidInputException("Invitation has expired");
        }
        if (inv.getMaxUses() != null && inv.getUseCount() >= inv.getMaxUses()) {
            throw new InvalidInputException("Invitation usage limit reached");
        }
        if (inv.getInvitedUserId() != null && !Objects.equals(inv.getInvitedUserId(), userId)) {
            throw new AccessDeniedException("This invitation belongs to another user");
        }

        CommConversation conv = conversationRepository.findById(inv.getConversationId())
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", inv.getConversationId().toString()));
        CommConversationMember me = ensureSingleMember(conv.getId(), userId, CommMemberRole.MEMBER);
        inv.setUseCount(inv.getUseCount() + 1);
        invitationRepository.save(inv);
        redisStateService.evictMembershipCache(conv.getId());
        return viewAssembler.toConversationView(conv, me, userId);
    }

    @Transactional(readOnly = true)
    public List<CommConversationDtos.ConversationView> discoverGroups(Long userId, Long requestedCommunityId) {
        AppUser actor = userRepository.findByIdWithCommunity(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", userId));
        Long communityId = requestedCommunityId != null
                ? requestedCommunityId
                : (actor.getCommunity() != null ? actor.getCommunity().getId() : null);
        if (communityId != null && !actor.hasRole("SUPER_ADMIN")
                && !membershipService.isUserAuthorizedForCommunity(userId, communityId)) {
            throw new AccessDeniedException("Not authorized to browse groups in community " + communityId);
        }
        List<CommConversation> candidates = conversationRepository.findDiscoverableGroups(communityId);
        if (candidates.isEmpty()) return List.of();
        Map<UUID, CommConversationMember> memberships = memberRepository.findActiveMembershipsOrdered(userId).stream()
                .collect(Collectors.toMap(CommConversationMember::getConversationId, Function.identity(), (a, b) -> a));
        return viewAssembler.toConversationViews(candidates, memberships, userId);
    }

    @Transactional
    public Map<String, Object> joinDiscoverableGroup(Long userId, UUID conversationId) {
        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));
        if (!Boolean.TRUE.equals(conv.getIsActive())) {
            throw new InvalidInputException("Group is no longer active");
        }
        if ("INVITE_ONLY".equalsIgnoreCase(conv.getVisibility())) {
            throw new AccessDeniedException("This group requires an invitation code");
        }
        AppUser actor = userRepository.findByIdWithCommunity(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", userId));
        if (conv.getScope() == CommConversationScope.SINGLE_COMMUNITY && conv.getCommunityId() != null
                && !actor.hasRole("SUPER_ADMIN")
                && !membershipService.isUserAuthorizedForCommunity(userId, conv.getCommunityId())) {
            throw new AccessDeniedException("User is not a member of this group's community");
        }

        Optional<CommConversationMember> existingOpt = memberRepository.findByConversationIdAndUserId(conversationId, userId);
        if (existingOpt.isPresent() && Boolean.TRUE.equals(existingOpt.get().getIsActive())) {
            return Map.of(
                    "status", "JOINED",
                    "conversation", viewAssembler.toConversationView(conv, existingOpt.get(), userId)
            );
        }

        boolean needsApproval = Boolean.TRUE.equals(conv.getRequiresApproval()) || "PRIVATE".equalsIgnoreCase(conv.getVisibility());
        if (needsApproval) {
            CommConversationMember pending = existingOpt.orElseGet(() -> CommConversationMember.builder()
                    .id(UuidV7Generator.next())
                    .conversationId(conversationId)
                    .userId(userId)
                    .role(CommMemberRole.MEMBER)
                    .build());
            pending.setIsActive(false);
            pending.setApprovalStatus("PENDING");
            pending.setLeftAt(null);
            memberRepository.save(pending);
            return Map.of("status", "PENDING_APPROVAL");
        }

        CommConversationMember joined = ensureSingleMember(conversationId, userId, CommMemberRole.MEMBER);
        joined.setApprovalStatus("APPROVED");
        memberRepository.save(joined);
        redisStateService.evictMembershipCache(conversationId);
        auditService.record(AuditAction.COMM_MEMBER_UPDATED, AuditModule.CHAT, "CommConversation",
                conversationId.toString(), null, "joined=" + userId);
        return Map.of(
                "status", "JOINED",
                "conversation", viewAssembler.toConversationView(conv, joined, userId)
        );
    }

    @Transactional
    public Map<String, Object> acknowledgeAnnouncement(Long userId, UUID conversationId) {
        if (announcementAckRepository == null) {
            return Map.of("acknowledged", true, "ackCount", 1L);
        }
        if (announcementAckRepository.findByConversationIdAndUserId(conversationId, userId).isEmpty()) {
            announcementAckRepository.save(CommAnnouncementAck.builder()
                    .id(UuidV7Generator.next())
                    .conversationId(conversationId)
                    .userId(userId)
                    .build());
        }
        long count = announcementAckRepository.countByConversationId(conversationId);
        return Map.of("acknowledged", true, "ackCount", count);
    }

    @Transactional(readOnly = true)
    public List<UUID> listAcknowledgedAnnouncementIds(Long userId) {
        if (announcementAckRepository == null) return List.of();
        return announcementAckRepository.findByUserId(userId).stream()
                .map(CommAnnouncementAck::getConversationId)
                .toList();
    }

    @Transactional
    public CommMessageDtos.MessageView sendMessage(
            Long senderId,
            UUID conversationId,
            CommMessageDtos.SendMessageRequest req) {
        if (req == null) {
            throw new InvalidInputException("Message payload is required");
        }
        if (!redisStateService.allowRate("msg", senderId, 60, Duration.ofMinutes(1))) {
            throw new InvalidInputException("Rate limit exceeded. Please slow down.");
        }

        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));
        CommConversationMember senderMember = requireActiveMembership(conversationId, senderId);

        if (Boolean.TRUE.equals(conv.getBroadcastOnly()) && !isPrivilegedMember(senderMember.getRole())) {
            throw new AccessDeniedException("Only channel admins or moderators can post in broadcast channels");
        }

        List<CommConversationMember> members = memberRepository.findByConversationIdAndIsActiveTrue(conversationId);
        if (conv.getType() == CommConversationType.DIRECT) {
            for (CommConversationMember m : members) {
                if (!Objects.equals(m.getUserId(), senderId) && blockedUserRepository.isBlockedEitherWay(senderId, m.getUserId())) {
                    throw new AccessDeniedException("Messaging blocked between users");
                }
            }
        }

        CommMessageType messageType = req.messageType() != null ? req.messageType() : CommMessageType.TEXT;
        boolean hasAttachments = req.attachments() != null && !req.attachments().isEmpty();
        if (messageType == CommMessageType.TEXT && (req.content() == null || req.content().isBlank()) && !hasAttachments) {
            throw new InvalidInputException("Message content or attachment is required");
        }

        // Acquire row lock on conversation sequence so seqNo ordering + idempotency check are atomic
        CommConversationSequence sequence = sequenceRepository.findForUpdateByConversationId(conversationId)
                .orElseGet(() -> sequenceRepository.save(CommConversationSequence.builder()
                        .conversationId(conversationId)
                        .nextSeq(conv.getLastMessageSeq() != null ? conv.getLastMessageSeq() : 0L)
                        .updatedAt(LocalDateTime.now())
                        .build()));

        if (req.clientMessageId() != null) {
            Optional<CommMessage> existing = messageRepository.findFirstByConversationIdAndSenderIdAndClientMessageId(
                    conversationId, senderId, req.clientMessageId());
            if (existing.isPresent()) {
                CommMessage dup = existing.get();
                CommMessageDtos.MessageView dupView = viewAssembler.toMessageView(dup, senderId);
                scheduleAckAfterCommit(senderId, dup.getClientMessageId(), dup.getId(), conversationId, dup.getSeqNo(), true);
                return dupView;
            }
        }

        String sanitized = HtmlSanitizer.sanitizePlainText(req.content());
        sanitized = moderationEngine.maskSensitiveInfo(sanitized);

        long nextSeq = sequence.getNextSeq() + 1L;
        sequence.setNextSeq(nextSeq);
        sequenceRepository.save(sequence);

        UUID msgId = UuidV7Generator.next();
        LocalDateTime now = LocalDateTime.now();
        CommMessage message = CommMessage.builder()
                .id(msgId)
                .createdAt(now)
                .conversationId(conversationId)
                .seqNo(nextSeq)
                .senderId(senderId)
                .clientMessageId(req.clientMessageId())
                .messageType(messageType)
                .content(sanitized)
                .metadataJson(viewAssembler.writeMetadata(req.metadata()))
                .replyToMessageId(req.replyToMessageId())
                .build();
        messageRepository.save(message);

        if (hasAttachments) {
            for (CommMessageDtos.AttachmentInput a : req.attachments()) {
                CommAttachment attachment = CommAttachment.builder()
                        .id(UuidV7Generator.next())
                        .messageId(msgId)
                        .messageCreatedAt(now)
                        .conversationId(conversationId)
                        .mediaObjectId(a.mediaObjectId())
                        .storageKey(a.storageKey() != null ? a.storageKey() : ("comm/" + conversationId + "/" + msgId))
                        .thumbnailKey(a.thumbnailKey())
                        .compressedKey(a.compressedKey())
                        .fileName(HtmlSanitizer.sanitizePlainText(a.fileName()))
                        .mimeType(a.mimeType() != null ? a.mimeType() : "application/octet-stream")
                        .sizeBytes(a.sizeBytes() != null ? a.sizeBytes() : 0L)
                        .durationMs(a.durationMs())
                        .width(a.width())
                        .height(a.height())
                        .waveformJson(a.waveformJson())
                        .scanStatus("CLEAN")
                        .createdAt(now)
                        .build();
                attachmentRepository.save(attachment);
            }
        }

        List<Long> mentionedIds = persistMentions(msgId, conversationId, sanitized, req.metadata(), members);

        conv.setLastMessageId(msgId);
        conv.setLastMessageSeq(nextSeq);
        conv.setLastMessagePreview(buildPreview(messageType, sanitized));
        conv.setLastMessageAt(now);
        conv.setUpdatedAt(now);
        conversationRepository.save(conv);

        senderMember.setLastReadSeq(Math.max(senderMember.getLastReadSeq(), nextSeq));
        senderMember.setLastDeliveredSeq(Math.max(senderMember.getLastDeliveredSeq(), nextSeq));
        memberRepository.save(senderMember);

        List<Long> recipientIds = new ArrayList<>();
        for (CommConversationMember member : members) {
            if (!Objects.equals(member.getUserId(), senderId)) {
                recipientIds.add(member.getUserId());
                if (!redisStateService.isUserActivelyViewingConversation(member.getUserId(), conversationId)) {
                    redisStateService.incrementUnread(member.getUserId(), conversationId);
                }
            }
        }

        CommMessageDtos.MessageView view = viewAssembler.toMessageView(message, senderId);
        CommWsDtos.CommWsEnvelope newEvent = new CommWsDtos.CommWsEnvelope(
                CommWsEventType.MESSAGE_NEW, UuidV7Generator.next(), conversationId, msgId,
                req.clientMessageId(), nextSeq, senderId, Instant.now(), view
        );
        CommOutboxEvent outbox = outboxService.enqueue(conversationId, CommWsEventType.MESSAGE_NEW.name(), newEvent);

        AppUser senderUser = userRepository.findById(senderId).orElse(null);
        final String senderName = senderUser != null ? senderUser.getFullName() : ("User #" + senderId);
        final String finalSanitized = sanitized;

        outboxService.runAfterCommit(() -> {
            if (req.clientMessageId() != null) {
                CommWsDtos.CommWsEnvelope ack = new CommWsDtos.CommWsEnvelope(
                        CommWsEventType.MESSAGE_ACK, UuidV7Generator.next(), conversationId, msgId,
                        req.clientMessageId(), nextSeq, senderId, Instant.now(),
                        new CommWsDtos.MessageAckPayload(req.clientMessageId(), msgId, conversationId, nextSeq, false)
                );
                eventPublisher.publish("/topic/comm/user/" + senderId, ack);
            }
            eventPublisher.publish("/topic/comm/conversation/" + conversationId, newEvent);
            for (Long recipientId : recipientIds) {
                eventPublisher.publish("/topic/comm/user/" + recipientId, newEvent);
            }
            outboxService.markPublishedSafe(outbox.getId(), outbox.getCreatedAt());
            domainEventPublisher.publishEvent(new CommMessageCommittedEvent(
                    this, msgId, conversationId, conv.getCommunityId(), senderId, senderName,
                    messageType, finalSanitized, Boolean.TRUE.equals(conv.getBroadcastOnly()), recipientIds, mentionedIds
            ));
        });

        return view;
    }

    @Transactional(readOnly = true)
    public CommMessageDtos.MessagePageView getMessages(
            Long userId, UUID conversationId, Long beforeSeq, Long afterSeq, int limit) {
        requireActiveMembership(conversationId, userId);
        int bounded = Math.max(1, Math.min(limit, 100));
        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));

        List<CommMessage> rows;
        boolean hasMore = false;
        if (afterSeq != null) {
            rows = messageRepository.findCursorAfter(conversationId, afterSeq, PageRequest.of(0, bounded + 1));
            if (rows.size() > bounded) {
                hasMore = true;
                rows = new ArrayList<>(rows.subList(0, bounded));
            }
        } else {
            rows = messageRepository.findCursorBefore(conversationId, beforeSeq, PageRequest.of(0, bounded + 1));
            if (rows.size() > bounded) {
                hasMore = true;
                rows = new ArrayList<>(rows.subList(0, bounded));
            }
            Collections.reverse(rows);
        }

        List<CommMessageDtos.MessageView> views = viewAssembler.toMessageViews(rows, userId);
        Long nextBeforeSeq = views.isEmpty() ? null : views.get(0).seqNo();
        long latestSeq = conv.getLastMessageSeq() != null ? conv.getLastMessageSeq() : 0L;
        return new CommMessageDtos.MessagePageView(views, nextBeforeSeq, latestSeq, hasMore);
    }

    @Transactional(readOnly = true)
    public CommWsDtos.SyncCompletePayload syncConversation(Long userId, UUID conversationId, long afterSeq) {
        CommMessageDtos.MessagePageView page = getMessages(userId, conversationId, null, afterSeq, 100);
        return new CommWsDtos.SyncCompletePayload(
                conversationId, afterSeq, page.latestSeq(), page.messages().size(), page.messages()
        );
    }

    @Transactional
    public CommMessageDtos.MessageView editMessage(Long userId, UUID conversationId, UUID messageId, String newContent) {
        requireActiveMembership(conversationId, userId);
        CommMessage msg = messageRepository.findFirstById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException("CommMessage", messageId.toString()));
        if (!Objects.equals(msg.getConversationId(), conversationId)) {
            throw new InvalidInputException("Message does not belong to conversation");
        }
        if (!Objects.equals(msg.getSenderId(), userId)) {
            throw new AccessDeniedException("Only sender can edit message");
        }
        if (Boolean.TRUE.equals(msg.getIsDeleted())) {
            throw new InvalidInputException("Deleted message cannot be edited");
        }
        String sanitized = moderationEngine.maskSensitiveInfo(HtmlSanitizer.sanitizePlainText(newContent));
        if (sanitized == null || sanitized.isBlank()) {
            throw new InvalidInputException("Edited content cannot be empty");
        }

        editHistoryRepository.save(CommMessageEditHistory.builder()
                .id(UuidV7Generator.next())
                .messageId(msg.getId())
                .conversationId(conversationId)
                .previousContent(msg.getContent())
                .editedBy(userId)
                .editedAt(LocalDateTime.now())
                .build());

        msg.setContent(sanitized);
        msg.setIsEdited(true);
        msg.setEditedAt(LocalDateTime.now());
        messageRepository.save(msg);

        CommMessageDtos.MessageView view = viewAssembler.toMessageView(msg, userId);
        publishWsAfterCommit(conversationId, CommWsEventType.MESSAGE_EDIT, msg.getId(), msg.getSeqNo(), userId, view);
        return view;
    }

    @Transactional(readOnly = true)
    public List<CommMessageDtos.EditHistoryView> getEditHistory(Long userId, UUID conversationId, UUID messageId) {
        requireActiveMembership(conversationId, userId);
        return editHistoryRepository.findByMessageIdOrderByEditedAtDesc(messageId).stream()
                .map(h -> new CommMessageDtos.EditHistoryView(h.getId(), h.getPreviousContent(), h.getEditedBy(), h.getEditedAt()))
                .toList();
    }

    @Transactional
    public void deleteMessage(Long userId, UUID conversationId, UUID messageId, String scope) {
        CommConversationMember member = requireActiveMembership(conversationId, userId);
        CommMessage msg = messageRepository.findFirstById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException("CommMessage", messageId.toString()));
        if (!Objects.equals(msg.getConversationId(), conversationId)) {
            throw new InvalidInputException("Message does not belong to conversation");
        }

        String cleanScope = scope != null && scope.equalsIgnoreCase("FOR_ME") ? "FOR_ME" : "EVERYONE";
        if ("FOR_ME".equals(cleanScope)) {
            Map<String, Object> meta = viewAssembler.parseMetadata(msg.getMetadataJson());
            @SuppressWarnings("unchecked")
            List<Number> hiddenFor = (List<Number>) meta.getOrDefault("hiddenForUserIds", new ArrayList<>());
            Set<Long> set = hiddenFor.stream().map(Number::longValue).collect(Collectors.toCollection(LinkedHashSet::new));
            set.add(userId);
            meta.put("hiddenForUserIds", set);
            msg.setMetadataJson(viewAssembler.writeMetadata(meta));
            messageRepository.save(msg);
            return;
        }

        if (!Objects.equals(msg.getSenderId(), userId) && !isPrivilegedMember(member.getRole())) {
            throw new AccessDeniedException("Only sender or group admin can delete for everyone");
        }
        msg.setIsDeleted(true);
        msg.setDeletedScope("EVERYONE");
        msg.setDeletedBy(userId);
        msg.setDeletedAt(LocalDateTime.now());
        msg.setContent("This message was deleted");
        messageRepository.save(msg);

        publishWsAfterCommit(conversationId, CommWsEventType.MESSAGE_DELETE, msg.getId(), msg.getSeqNo(), userId,
                new CommWsDtos.DeleteEventPayload(conversationId, messageId, userId, "EVERYONE"));
    }

    @Transactional
    public CommMessageDtos.MessageView togglePin(Long userId, UUID conversationId, UUID messageId) {
        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));
        CommConversationMember member = requireActiveMembership(conversationId, userId);
        if (conv.getType() != CommConversationType.DIRECT && conv.getType() != CommConversationType.SAVED_NOTES
                && !isPrivilegedMember(member.getRole())) {
            throw new AccessDeniedException("Only admins or moderators can pin messages in groups");
        }
        CommMessage msg = messageRepository.findFirstById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException("CommMessage", messageId.toString()));
        boolean next = !Boolean.TRUE.equals(msg.getIsPinned());
        msg.setIsPinned(next);
        msg.setPinnedBy(next ? userId : null);
        msg.setPinnedAt(next ? LocalDateTime.now() : null);
        messageRepository.save(msg);
        CommMessageDtos.MessageView view = viewAssembler.toMessageView(msg, userId);
        publishWsAfterCommit(conversationId, CommWsEventType.MESSAGE_EDIT, msg.getId(), msg.getSeqNo(), userId, view);
        return view;
    }

    @Transactional(readOnly = true)
    public List<CommMessageDtos.MessageView> listPinnedMessages(Long userId, UUID conversationId) {
        requireActiveMembership(conversationId, userId);
        return viewAssembler.toMessageViews(
                messageRepository.findByConversationIdAndIsPinnedTrueAndIsDeletedFalseOrderBySeqNoDesc(conversationId),
                userId);
    }

    @Transactional
    public boolean toggleStar(Long userId, UUID messageId) {
        CommMessage msg = messageRepository.findFirstById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException("CommMessage", messageId.toString()));
        requireActiveMembership(msg.getConversationId(), userId);
        Optional<CommStarredMessage> existing = starredRepository.findByUserIdAndMessageId(userId, messageId);
        if (existing.isPresent()) {
            starredRepository.delete(existing.get());
            return false;
        }
        starredRepository.save(CommStarredMessage.builder()
                .id(UuidV7Generator.next())
                .userId(userId)
                .messageId(messageId)
                .conversationId(msg.getConversationId())
                .build());
        return true;
    }

    @Transactional(readOnly = true)
    public List<CommMessageDtos.MessageView> listStarred(Long userId) {
        List<CommStarredMessage> entries = starredRepository.findByUserIdOrderByCreatedAtDesc(userId);
        if (entries.isEmpty()) return List.of();
        List<CommMessage> msgs = entries.stream()
                .map(s -> messageRepository.findFirstById(s.getMessageId()).orElse(null))
                .filter(Objects::nonNull)
                .toList();
        return viewAssembler.toMessageViews(msgs, userId);
    }

    @Transactional
    public List<CommMessageDtos.MessageView> forwardMessage(
            Long userId, UUID sourceMessageId, List<UUID> targetConversationIds) {
        if (targetConversationIds == null || targetConversationIds.isEmpty()) {
            throw new InvalidInputException("targetConversationIds cannot be empty");
        }
        CommMessage source = messageRepository.findFirstById(sourceMessageId)
                .orElseThrow(() -> new ResourceNotFoundException("CommMessage", sourceMessageId.toString()));
        requireActiveMembership(source.getConversationId(), userId);

        List<CommAttachment> sourceAttachments = attachmentRepository.findByMessageId(sourceMessageId);
        List<CommMessageDtos.AttachmentInput> inputs = sourceAttachments.stream()
                .map(a -> new CommMessageDtos.AttachmentInput(
                        a.getMediaObjectId(), a.getStorageKey(), a.getThumbnailKey(), a.getCompressedKey(),
                        a.getFileName(), a.getMimeType(), a.getSizeBytes(), a.getDurationMs(),
                        a.getWidth(), a.getHeight(), a.getWaveformJson()))
                .toList();

        List<CommMessageDtos.MessageView> forwarded = new ArrayList<>();
        for (UUID targetId : targetConversationIds) {
            CommMessageDtos.SendMessageRequest fwdReq = new CommMessageDtos.SendMessageRequest(
                    UuidV7Generator.next(), source.getMessageType(), source.getContent(),
                    viewAssembler.parseMetadata(source.getMetadataJson()), null, inputs
            );
            CommMessageDtos.MessageView sent = sendMessage(userId, targetId, fwdReq);
            messageRepository.findFirstById(sent.id()).ifPresent(m -> {
                m.setForwardedFromMessageId(sourceMessageId);
                messageRepository.save(m);
            });
            forwarded.add(sent);
        }
        return forwarded;
    }

    @Transactional
    public CommMessageDtos.MessageView updateReaction(
            Long userId, UUID conversationId, UUID messageId, String emoji, boolean addOnly, boolean removeOnly) {
        requireActiveMembership(conversationId, userId);
        if (emoji == null || emoji.isBlank()) throw new InvalidInputException("emoji is required");
        CommMessage msg = messageRepository.findFirstById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException("CommMessage", messageId.toString()));

        String cleanEmoji = emoji.trim();
        Optional<CommMessageReaction> existing = reactionRepository.findByMessageIdAndUserIdAndEmoji(messageId, userId, cleanEmoji);
        boolean added;
        if (removeOnly) {
            existing.ifPresent(reactionRepository::delete);
            added = false;
        } else if (addOnly) {
            if (existing.isEmpty()) {
                reactionRepository.save(CommMessageReaction.builder()
                        .id(UuidV7Generator.next()).messageId(messageId).conversationId(conversationId)
                        .userId(userId).emoji(cleanEmoji).build());
            }
            added = true;
        } else {
            if (existing.isPresent()) {
                reactionRepository.delete(existing.get());
                added = false;
            } else {
                reactionRepository.save(CommMessageReaction.builder()
                        .id(UuidV7Generator.next()).messageId(messageId).conversationId(conversationId)
                        .userId(userId).emoji(cleanEmoji).build());
                added = true;
            }
        }

        CommWsEventType evt = added ? CommWsEventType.REACTION_ADD : CommWsEventType.REACTION_REMOVE;
        publishWsAfterCommit(conversationId, evt, messageId, msg.getSeqNo(), userId,
                new CommWsDtos.ReactionEventPayload(conversationId, messageId, userId, cleanEmoji, added));
        return viewAssembler.toMessageView(msg, userId);
    }

    @Transactional
    public CommMessageDtos.MessageView votePoll(Long userId, UUID conversationId, UUID messageId, String optionId) {
        requireActiveMembership(conversationId, userId);
        if (optionId == null || optionId.isBlank()) throw new InvalidInputException("optionId is required");
        CommMessage msg = messageRepository.findFirstById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException("CommMessage", messageId.toString()));
        if (msg.getMessageType() != CommMessageType.POLL) {
            throw new InvalidInputException("Target message is not a poll");
        }
        Map<String, Object> meta = viewAssembler.parseMetadata(msg.getMetadataJson());
        boolean allowMultiple = Boolean.TRUE.equals(meta.get("allowMultiple"));
        if (!allowMultiple) {
            List<CommPollVote> prior = pollVoteRepository.findByMessageIdAndUserId(messageId, userId);
            pollVoteRepository.deleteAll(prior);
        }
        if (pollVoteRepository.findByMessageIdAndUserIdAndOptionId(messageId, userId, optionId).isEmpty()) {
            pollVoteRepository.save(CommPollVote.builder()
                    .id(UuidV7Generator.next())
                    .messageId(messageId)
                    .conversationId(conversationId)
                    .userId(userId)
                    .optionId(optionId.trim())
                    .build());
        }
        CommMessageDtos.MessageView view = viewAssembler.toMessageView(msg, userId);
        publishWsAfterCommit(conversationId, CommWsEventType.MESSAGE_EDIT, msg.getId(), msg.getSeqNo(), userId, view);
        return view;
    }

    @Transactional
    public void markDelivered(Long userId, UUID conversationId, UUID messageId, String deviceId) {
        CommConversationMember member = requireActiveMembership(conversationId, userId);
        CommMessage msg = messageRepository.findFirstById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException("CommMessage", messageId.toString()));
        if (deliveryReceiptRepository.findByMessageIdAndUserId(messageId, userId).isEmpty()) {
            deliveryReceiptRepository.save(CommMessageDeliveryReceipt.builder()
                    .id(UuidV7Generator.next())
                    .messageId(messageId)
                    .conversationId(conversationId)
                    .userId(userId)
                    .deviceId(deviceId)
                    .build());
        }
        if (msg.getSeqNo() > member.getLastDeliveredSeq()) {
            member.setLastDeliveredSeq(msg.getSeqNo());
            memberRepository.save(member);
        }
        publishWsAfterCommit(conversationId, CommWsEventType.MESSAGE_DELIVERED, messageId, msg.getSeqNo(), userId,
                new CommWsDtos.ReceiptEventPayload(conversationId, messageId, userId, member.getLastDeliveredSeq(), Map.of()));
    }

    @Transactional
    public void markRead(Long userId, UUID conversationId, CommMessageDtos.ReadReceiptRequest req) {
        CommConversationMember member = requireActiveMembership(conversationId, userId);
        CommConversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("CommConversation", conversationId.toString()));
        long targetSeq = req != null && req.lastReadSeq() != null
                ? Math.min(req.lastReadSeq(), conv.getLastMessageSeq())
                : conv.getLastMessageSeq();

        if (targetSeq > member.getLastReadSeq()) {
            member.setLastReadSeq(targetSeq);
            member.setLastDeliveredSeq(Math.max(member.getLastDeliveredSeq(), targetSeq));
            memberRepository.save(member);
        }
        redisStateService.resetUnread(userId, conversationId);

        boolean sendReceipts = preferenceRepository.findById(userId)
                .map(p -> Boolean.TRUE.equals(p.getSendReadReceipts()))
                .orElse(true);

        if (sendReceipts && req != null && req.messageIds() != null) {
            for (UUID msgId : req.messageIds()) {
                if (readReceiptRepository.findByMessageIdAndUserId(msgId, userId).isEmpty()) {
                    readReceiptRepository.save(CommMessageReadReceipt.builder()
                            .id(UuidV7Generator.next())
                            .messageId(msgId)
                            .conversationId(conversationId)
                            .userId(userId)
                            .build());
                }
            }
        }
        if (sendReceipts) {
            publishWsAfterCommit(conversationId, CommWsEventType.MESSAGE_READ, null, targetSeq, userId,
                    new CommWsDtos.ReceiptEventPayload(conversationId, null, userId, targetSeq, Map.of()));
        }
    }

    @Transactional(readOnly = true)
    public List<CommMessageDtos.MessageView> searchMessages(Long userId, UUID conversationId, String query, int limit) {
        if (query == null || query.isBlank()) return List.of();
        List<UUID> scopeIds;
        if (conversationId != null) {
            requireActiveMembership(conversationId, userId);
            scopeIds = List.of(conversationId);
        } else {
            scopeIds = memberRepository.findByUserIdAndIsActiveTrue(userId).stream()
                    .map(CommConversationMember::getConversationId)
                    .toList();
        }
        if (scopeIds.isEmpty()) return List.of();
        int bounded = Math.max(1, Math.min(limit, 50));
        return viewAssembler.toMessageViews(
                messageRepository.searchInConversations(scopeIds, query.trim(), PageRequest.of(0, bounded)),
                userId
        );
    }

    @Transactional(readOnly = true)
    public List<CommMessageDtos.AttachmentView> listMediaGallery(Long userId, UUID conversationId, int limit) {
        requireActiveMembership(conversationId, userId);
        return attachmentRepository.findMediaGallery(List.of(conversationId), PageRequest.of(0, Math.min(limit, 100))).stream()
                .map(viewAssembler::toAttachmentView)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CommMessageDtos.AttachmentView> listSharedDocuments(Long userId, UUID conversationId, int limit) {
        requireActiveMembership(conversationId, userId);
        return attachmentRepository.findSharedDocuments(List.of(conversationId), PageRequest.of(0, Math.min(limit, 100))).stream()
                .map(viewAssembler::toAttachmentView)
                .toList();
    }

    @Transactional(readOnly = true)
    public CommMessageDtos.AttachmentView getAuthorizedAttachment(Long userId, UUID attachmentId) {
        CommAttachment att = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new ResourceNotFoundException("CommAttachment", attachmentId.toString()));
        requireActiveMembership(att.getConversationId(), userId);
        if ("INFECTED".equalsIgnoreCase(att.getScanStatus())) {
            throw new AccessDeniedException("Attachment quarantined due to security scan");
        }
        return viewAssembler.toAttachmentView(att);
    }

    @Transactional(readOnly = true)
    public List<CommConversationDtos.MemberView> searchContacts(Long userId, Long communityId, String query) {
        AppUser actor = userRepository.findByIdWithCommunity(userId)
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", userId));
        Long resolvedCommunity = communityId != null ? communityId
                : (actor.getCommunity() != null ? actor.getCommunity().getId() : null);
        if (resolvedCommunity == null) return List.of();
        AccessRules.requireCallersSociety(resolvedCommunity, "Society");
        List<AppUser> matches = (query == null || query.isBlank())
                ? userRepository.findByCommunityIdAndIsActiveTrue(resolvedCommunity)
                : userRepository.searchCommunityMembers(resolvedCommunity, query.trim());
        List<Long> ids = matches.stream().map(AppUser::getId).toList();
        var presence = redisStateService.getPresenceMap(ids);
        return matches.stream()
                .filter(u -> !Objects.equals(u.getId(), userId))
                .limit(50)
                .map(u -> {
                    var p = presence.get(u.getId());
                    return new CommConversationDtos.MemberView(
                            u.getId(), u.getFullName(), u.getRole(),
                            (u.getBlock() != null ? u.getBlock() + "-" : "") + (u.getFlatNo() != null ? u.getFlatNo() : ""),
                            p != null && p.isOnline(), null, 0L, 0L, null
                    );
                })
                .toList();
    }

    public CommConversationMember requireActiveMembership(UUID conversationId, Long userId) {
        return memberRepository.findByConversationIdAndUserId(conversationId, userId)
                .filter(m -> Boolean.TRUE.equals(m.getIsActive()))
                .orElseThrow(() -> new AccessDeniedException("User is not a member of conversation " + conversationId));
    }

    private CommConversationMember requireAdminOrOwner(UUID conversationId, Long userId) {
        CommConversationMember member = requireActiveMembership(conversationId, userId);
        if (member.getRole() != CommMemberRole.OWNER && member.getRole() != CommMemberRole.ADMIN) {
            throw new AccessDeniedException("Admin or Owner role required in conversation");
        }
        return member;
    }

    private boolean isPrivilegedMember(CommMemberRole role) {
        return role == CommMemberRole.OWNER || role == CommMemberRole.ADMIN || role == CommMemberRole.MODERATOR;
    }

    private CommConversationMember ensureSingleMember(UUID conversationId, Long userId, CommMemberRole role) {
        Optional<CommConversationMember> existing = memberRepository.findByConversationIdAndUserId(conversationId, userId);
        if (existing.isPresent()) {
            CommConversationMember m = existing.get();
            if (!Boolean.TRUE.equals(m.getIsActive())) {
                m.setIsActive(true);
                m.setLeftAt(null);
                memberRepository.save(m);
            }
            return m;
        }
        CommConversationMember created = CommConversationMember.builder()
                .id(UuidV7Generator.next())
                .conversationId(conversationId)
                .userId(userId)
                .role(role)
                .isActive(true)
                .joinedAt(LocalDateTime.now())
                .build();
        return memberRepository.save(created);
    }

    private void ensureMembersAdded(UUID conversationId, List<Long> userIds, CommMemberRole role) {
        if (userIds == null || userIds.isEmpty()) return;
        for (Long uid : userIds) {
            if (uid != null && userRepository.existsById(uid)) {
                ensureSingleMember(conversationId, uid, role);
            }
        }
    }

    private List<Long> persistMentions(
            UUID messageId,
            UUID conversationId,
            String sanitized,
            Map<String, Object> metadata,
            List<CommConversationMember> members) {
        List<Long> mentionedIds = new ArrayList<>();
        if (metadata != null && metadata.get("mentionUserIds") instanceof Collection<?> rawIds) {
            for (Object o : rawIds) {
                if (o instanceof Number n) {
                    Long targetId = n.longValue();
                    mentionedIds.add(targetId);
                    mentionRepository.save(CommMessageMention.builder()
                            .id(UuidV7Generator.next())
                            .messageId(messageId)
                            .conversationId(conversationId)
                            .mentionedUserId(targetId)
                            .mentionType("USER")
                            .build());
                }
            }
        }
        if (sanitized != null && (sanitized.contains("@all") || sanitized.contains("@everyone"))) {
            mentionRepository.save(CommMessageMention.builder()
                    .id(UuidV7Generator.next())
                    .messageId(messageId)
                    .conversationId(conversationId)
                    .mentionType("ALL")
                    .build());
            members.stream().map(CommConversationMember::getUserId).forEach(mentionedIds::add);
        }
        return mentionedIds;
    }

    private void scheduleAckAfterCommit(
            Long senderId, UUID clientMessageId, UUID messageId, UUID conversationId, long seqNo, boolean deduplicated) {
        if (clientMessageId == null) return;
        outboxService.runAfterCommit(() -> {
            CommWsDtos.CommWsEnvelope ack = new CommWsDtos.CommWsEnvelope(
                    CommWsEventType.MESSAGE_ACK, UuidV7Generator.next(), conversationId, messageId,
                    clientMessageId, seqNo, senderId, Instant.now(),
                    new CommWsDtos.MessageAckPayload(clientMessageId, messageId, conversationId, seqNo, deduplicated)
            );
            eventPublisher.publish("/topic/comm/user/" + senderId, ack);
        });
    }

    private void publishWsAfterCommit(
            UUID conversationId, CommWsEventType eventType, UUID messageId, Long seqNo, Long actorUserId, Object payload) {
        CommWsDtos.CommWsEnvelope envelope = new CommWsDtos.CommWsEnvelope(
                eventType, UuidV7Generator.next(), conversationId, messageId, null, seqNo, actorUserId, Instant.now(), payload
        );
        outboxService.runAfterCommit(() -> eventPublisher.publish("/topic/comm/conversation/" + conversationId, envelope));
    }

    private String buildPreview(CommMessageType type, String sanitized) {
        if (sanitized != null && !sanitized.isBlank()) {
            return sanitized.length() > 140 ? sanitized.substring(0, 137) + "..." : sanitized;
        }
        return "[" + type.name() + "]";
    }

    private static String generateInviteCode() {
        StringBuilder sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            sb.append(INVITE_ALPHABET.charAt(SECURE_RANDOM.nextInt(INVITE_ALPHABET.length())));
        }
        return sb.toString();
    }

    private static String sha256(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
