package com.manacommunity.api.comm.controller;

import com.manacommunity.api.comm.dto.CommMessageDtos;
import com.manacommunity.api.comm.dto.CommWsDtos;
import com.manacommunity.api.comm.enums.CommWsEventType;
import com.manacommunity.api.comm.service.CommEngineService;
import com.manacommunity.api.comm.service.CommRedisStateService;
import com.manacommunity.api.comm.util.UuidV7Generator;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.platform.websocket.ChatEventRedisPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.Instant;
import java.util.List;

/**
 * Authenticated STOMP WebSocket controller for all 14 real-time communication events.
 * Always derives actor user identity from the authenticated Principal — never trusts payload userIds.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class CommWebSocketController {

    private final CommEngineService commEngineService;
    private final CommRedisStateService redisStateService;
    private final ChatEventRedisPublisher eventPublisher;
    private final LoggedInUserService loggedInUserService;

    @MessageMapping("/comm/command")
    public void handleCommand(@Payload CommWsDtos.CommWsCommand command, Principal principal) {
        if (command == null || command.eventType() == null) return;
        AppUser actor = resolveActor(principal);
        Long userId = actor.getId();

        switch (command.eventType()) {
            case MESSAGE_SEND -> {
                if (command.conversationId() != null && command.message() != null) {
                    commEngineService.sendMessage(userId, command.conversationId(), command.message());
                }
            }
            case MESSAGE_EDIT -> {
                if (command.conversationId() != null && command.messageId() != null) {
                    commEngineService.editMessage(userId, command.conversationId(), command.messageId(), command.content());
                }
            }
            case MESSAGE_DELETE -> {
                if (command.conversationId() != null && command.messageId() != null) {
                    commEngineService.deleteMessage(userId, command.conversationId(), command.messageId(), command.deleteScope());
                }
            }
            case REACTION_ADD -> {
                if (command.conversationId() != null && command.messageId() != null) {
                    commEngineService.updateReaction(userId, command.conversationId(), command.messageId(), command.emoji(), true, false);
                }
            }
            case REACTION_REMOVE -> {
                if (command.conversationId() != null && command.messageId() != null) {
                    commEngineService.updateReaction(userId, command.conversationId(), command.messageId(), command.emoji(), false, true);
                }
            }
            case MESSAGE_DELIVERED -> {
                if (command.conversationId() != null && command.messageId() != null) {
                    commEngineService.markDelivered(userId, command.conversationId(), command.messageId(), command.deviceId());
                }
            }
            case MESSAGE_READ -> {
                if (command.conversationId() != null) {
                    commEngineService.markRead(userId, command.conversationId(),
                            new CommMessageDtos.ReadReceiptRequest(
                                    command.afterSeq(),
                                    command.messageId() != null ? List.of(command.messageId()) : List.of()));
                }
            }
            case TYPING_START, TYPING_STOP -> {
                if (command.conversationId() != null && redisStateService.isActiveMember(command.conversationId(), userId)) {
                    boolean typing = command.eventType() == CommWsEventType.TYPING_START;
                    redisStateService.setTyping(command.conversationId(), userId, typing);
                    CommWsDtos.CommWsEnvelope env = new CommWsDtos.CommWsEnvelope(
                            command.eventType(), UuidV7Generator.next(), command.conversationId(),
                            null, null, null, userId, Instant.now(),
                            new CommWsDtos.TypingPayload(command.conversationId(), userId, actor.getFullName(), typing)
                    );
                    eventPublisher.publish("/topic/comm/conversation/" + command.conversationId(), env);
                }
            }
            case SYNC_REQUEST -> {
                if (command.conversationId() != null) {
                    long afterSeq = command.afterSeq() != null ? command.afterSeq() : 0L;
                    CommWsDtos.SyncCompletePayload syncPayload = commEngineService.syncConversation(userId, command.conversationId(), afterSeq);
                    CommWsDtos.CommWsEnvelope complete = new CommWsDtos.CommWsEnvelope(
                            CommWsEventType.SYNC_COMPLETE, UuidV7Generator.next(), command.conversationId(),
                            null, null, syncPayload.latestSeq(), userId, Instant.now(), syncPayload
                    );
                    eventPublisher.publish("/topic/comm/user/" + userId, complete);
                }
            }
            case USER_PRESENCE -> {
                var presence = redisStateService.recordPresenceHeartbeat(userId);
                CommWsDtos.CommWsEnvelope env = new CommWsDtos.CommWsEnvelope(
                        CommWsEventType.USER_PRESENCE, UuidV7Generator.next(), null,
                        null, null, null, userId, Instant.now(),
                        new CommWsDtos.PresenceEventPayload(
                                userId, presence.isOnline(),
                                presence.lastSeenAt() != null ? presence.lastSeenAt().toString() : null)
                );
                eventPublisher.publish("/topic/presence/" + userId, env);
            }
            default -> log.debug("Unhandled WS event type: {}", command.eventType());
        }
    }

    @MessageMapping("/comm/device/heartbeat")
    public void deviceHeartbeat(@Payload CommWsDtos.DeviceHeartbeatPayload payload, Principal principal) {
        AppUser actor = resolveActor(principal);
        if (payload != null) {
            redisStateService.recordDeviceHeartbeat(actor.getId(), payload.deviceId(), payload.viewingConversationId());
        } else {
            redisStateService.recordDeviceHeartbeat(actor.getId(), "default", null);
        }
    }

    private AppUser resolveActor(Principal principal) {
        if (principal instanceof Authentication auth && auth.getPrincipal() instanceof UserPrincipal up) {
            return loggedInUserService.resolve(up);
        }
        throw new AccessDeniedException("Authenticated WebSocket principal required");
    }
}
