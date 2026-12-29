package com.manacommunity.api.notification.orchestrator.engine;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.notification.orchestrator.event.DomainEvent;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/** Works out who an event is for. Everyone but a directly named user is looked up inside the event's society. */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationRecipientResolver {

    private final AppUserRepository userRepository;

    public List<Long> resolveRecipients(DomainEvent event, NotificationRule rule) {
        if (event.getDirectRecipientUserId() != null) {
            return List.of(event.getDirectRecipientUserId());
        }

        String targetType = event.getTargetType() != null ? event.getTargetType() : rule.getDefaultTargetType();
        String targetId = event.getTargetId() == null || event.getTargetId().isBlank()
                ? null : event.getTargetId().trim();

        return switch (targetType == null ? "" : targetType.toUpperCase(Locale.ROOT)) {
            case "DIRECT_USER" -> directUser(targetId);
            case "TOWER" -> targetId == null ? List.of()
                    : userRepository.findActiveMemberIdsInTower(societyOf(event), targetId);
            case "FLAT" -> targetId == null ? List.of()
                    : userRepository.findByCommunityIdAndFlatNoQuery(societyOf(event), targetId).stream()
                            .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                            .map(AppUser::getId).toList();
            case "ROLE" -> targetId == null ? List.of()
                    : userRepository.findActiveStaffToAlert(societyOf(event), targetId).stream()
                            .map(AppUser::getId).toList();
            case "COMMUNITY" -> userRepository.findActiveMemberIds(societyOf(event));
            default -> {
                log.warn("Unknown targetType: {}", targetType);
                yield List.of();
            }
        };
    }

    private static List<Long> directUser(String targetId) {
        try {
            return targetId == null ? List.of() : List.of(Long.parseLong(targetId));
        } catch (NumberFormatException e) {
            return List.of();
        }
    }

    /** Without a society there is no safe audience, and quietly alerting nobody would hide the mistake. */
    private static Long societyOf(DomainEvent event) {
        if (event.getCommunityId() == null) {
            throw new InvalidInputException("communityId is required to notify a community, tower or role");
        }
        return event.getCommunityId();
    }
}
