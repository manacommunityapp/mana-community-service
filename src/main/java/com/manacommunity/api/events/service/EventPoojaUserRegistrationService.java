package com.manacommunity.api.events.service;

import com.manacommunity.api.events.entity.EventPoojaUserRegistration;
import com.manacommunity.api.user.model.AppUser;

import java.util.List;

public interface EventPoojaUserRegistrationService {

    EventPoojaUserRegistration createRegistration(EventPoojaUserRegistration registration, AppUser user, Long communityId);

    EventPoojaUserRegistration createRegistration(EventPoojaUserRegistration registration, AppUser user, Long communityId, boolean adminOverride);

    EventPoojaUserRegistration updateRegistration(Long id, EventPoojaUserRegistration patch, AppUser user);

    List<EventPoojaUserRegistration> getMyRegistrations(AppUser user, Long communityId);

    List<EventPoojaUserRegistration> getRegistrationsByCommunity(Long communityId);

    List<EventPoojaUserRegistration> getRegistrationsByCommunity(Long communityId, Long poojaSevaId);

    /** The whole society's bookings for its event staff and office; for anyone else, only their own. */
    List<com.manacommunity.api.events.dto.PoojaRegistrationSummaryResponse> getRegistrationSummaries(AppUser user, Long communityId, Long poojaSevaId);

    List<com.manacommunity.api.events.entity.EventPoojaBookingParticipant> getParticipantsByRegistrationId(Long registrationId, AppUser user);

    EventPoojaUserRegistration getRegistrationById(Long id, AppUser user);

    void cancelRegistration(Long id, AppUser user);

    void deleteRegistration(Long id, AppUser user);

    /** #14: Atomically release the old slot reservation and reserve + confirm the new one. */
    EventPoojaUserRegistration reschedule(Long registrationId, Long newScheduleId, String idempotencyKey, AppUser user);
}
