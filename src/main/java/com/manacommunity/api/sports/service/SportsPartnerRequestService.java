package com.manacommunity.api.sports.service;

import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.model.SportsPartnerRequest;

import java.util.Collection;
import java.util.List;

/**
 * Open partner pool + pairing requests for doubles events.
 *
 * <p>The pool is the set of doubles registrations that explicitly opted into
 * "looking for partner". A request links an interested player to one pool entry;
 * the pool owner accepts or declines, and the first acceptance pairs the players.</p>
 */
public interface SportsPartnerRequestService {

    /** Opt a solo doubles registration in or out of the open pool. */
    SportsEventRegistration setLookingForPartner(Long registrationId, Long requestingUserId, boolean admin, boolean looking);

    /** Pool entries for an event, annotated for the viewing player. */
    List<PartnerPoolEntryView> getOpenPartnerPool(Long eventId, Long viewingUserId);

    /** Create a request for the currently authenticated player (or their family member). */
    SportsPartnerRequest createRequest(Long targetRegistrationId, Long requesterUserId, Long requesterFamilyMemberId, String message);

    /** Requests visible to a player: ones they sent and ones on their own pool entries. */
    List<SportsPartnerRequest> getRequestsForUser(Long userId);

    /** All requests for an event (admin surface). */
    List<SportsPartnerRequest> getRequestsForEvent(Long eventId);

    /** Request counts per event, used by the analytics partner-matching summary. */
    List<PartnerRequestSummaryView> getRequestSummary(Collection<Long> eventIds);

    /** Pool owner accepts or declines. Accepting pairs the players; first acceptance wins. */
    SportsPartnerRequest respond(Long requestId, Long respondingUserId, boolean admin, boolean accept, String reason);

    /** Requester withdraws a pending request. */
    SportsPartnerRequest cancel(Long requestId, Long requestingUserId, boolean admin);

    /** Pool entry plus the viewer-specific flags the UI needs. */
    record PartnerPoolEntryView(
            SportsEventRegistration registration,
            long pendingRequests,
            boolean requestSent
    ) {}

    /** Per-event request counts for analytics. */
    record PartnerRequestSummaryView(
            Long eventId,
            long pendingRequests,
            long acceptedRequests,
            long declinedRequests,
            long cancelledRequests,
            long expiredRequests
    ) {}
}
