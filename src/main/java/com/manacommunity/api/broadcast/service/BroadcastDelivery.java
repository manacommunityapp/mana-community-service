package com.manacommunity.api.broadcast.service;

import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.notification.resident.ResidentNotifier;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Delivers a broadcast to the audience it was addressed to. */
@Slf4j
@Component
@RequiredArgsConstructor
public class BroadcastDelivery {

    private static final List<String> STAFF_ROLES =
            List.of("STAFF", "SECURITY", "SECURITY_STAFF", "SECURITY_GUARD", "GUARD", "TECHNICIAN");

    private final AppUserRepository userRepository;
    private final FlatMembershipRepository membershipRepository;
    private final ResidentNotifier notifier;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void deliver(BroadcastPublished broadcast) {
        Set<Long> recipients = audience(broadcast.communityId(), broadcast.target());
        recipients.remove(broadcast.senderId());
        long reached = recipients.stream()
                .filter(userId -> notifier.notify(new ResidentNoticeRequested(userId, broadcast.communityId(),
                        broadcast.title(), broadcast.message(), "/notices")))
                .count();
        log.info("Broadcast {} to {}: {} of {} recipients reached",
                broadcast.broadcastId(), broadcast.target(), reached, recipients.size());
    }

    /** An unrecognised target reaches nobody, so a narrow message can never go to everyone. */
    Set<Long> audience(Long communityId, String target) {
        List<AppUser> active = userRepository.findByCommunityIdAndIsActiveTrue(communityId);
        Set<Long> activeIds = active.stream().map(AppUser::getId).collect(Collectors.toCollection(LinkedHashSet::new));
        String audience = target == null ? "ALL" : target.trim().toUpperCase();
        Set<Long> chosen = new LinkedHashSet<>();
        switch (audience) {
            case "ALL" -> chosen.addAll(activeIds);
            case "STAFF" -> STAFF_ROLES.forEach(role -> userRepository
                    .findByCommunityIdAndUserRoleName(communityId, role).forEach(u -> chosen.add(u.getId())));
            case "OWNERS" -> addMembers(communityId, "OWNER", chosen);
            case "TENANTS" -> addMembers(communityId, "TENANT", chosen);
            case "RESIDENTS" -> {
                addMembers(communityId, null, chosen);
                active.stream().filter(u -> u.getFlatNo() != null && !u.getFlatNo().isBlank())
                        .forEach(u -> chosen.add(u.getId()));
            }
            default -> log.warn("Unknown broadcast target '{}' in community {}", target, communityId);
        }
        chosen.retainAll(activeIds);
        return chosen;
    }

    private void addMembers(Long communityId, String residentType, Set<Long> into) {
        for (FlatMembership m : membershipRepository.findByCommunityIdWithFlatAndUser(communityId)) {
            if (!"REVOKED".equalsIgnoreCase(m.getAppAccessStatus())
                    && (residentType == null || residentType.equalsIgnoreCase(m.getResidentType()))) {
                into.add(m.getUser().getId());
            }
        }
    }
}
