package com.manacommunity.api.events.service;

import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Who an event notification goes to. */
@Component
@RequiredArgsConstructor
public class EventNotificationRecipients {

    private final EventBookingRegistrationRepository bookingRepo;
    private final AppUserRepository userRepository;

    /** Everyone registered for the event, or the chosen people who are registered or belong to its society. */
    public List<Long> resolve(Long eventId, Long communityId, boolean sendToAll, Collection<Long> chosenIds) {
        List<Long> registered = bookingRepo.findActiveRegistrantUserIds(eventId);
        if (sendToAll) {
            return registered;
        }
        if (chosenIds == null || chosenIds.isEmpty()) {
            return List.of();
        }
        Set<Long> allowed = new HashSet<>(registered);
        if (communityId != null) {
            allowed.addAll(userRepository.findActiveMemberIds(communityId));
        }
        return chosenIds.stream().filter(allowed::contains).distinct().toList();
    }
}
