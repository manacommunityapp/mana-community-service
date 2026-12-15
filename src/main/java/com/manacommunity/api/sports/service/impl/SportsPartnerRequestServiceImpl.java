package com.manacommunity.api.sports.service.impl;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.*;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.model.SportsPartnerRequest;
import com.manacommunity.api.sports.model.SportsPlayerCategory;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.repository.SportsPartnerRequestRepository;
import com.manacommunity.api.sports.service.SportsPartnerRequestService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.FamilyMember;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsPartnerRequestServiceImpl implements SportsPartnerRequestService {

    private static final List<SportsEventRegistration.RegistrationStatus> ACTIVE_STATUSES = List.of(
            SportsEventRegistration.RegistrationStatus.PENDING,
            SportsEventRegistration.RegistrationStatus.REGISTERED,
            SportsEventRegistration.RegistrationStatus.CONFIRMED
    );

    private final SportsPartnerRequestRepository requestRepo;
    private final SportsEventRegistrationRepository regRepo;
    private final AppUserRepository userRepo;
    private final FamilyMemberRepository familyMemberRepository;
    private final NotificationManagementService notificationService;
    private final AuditService auditService;

    @Override
    @Transactional
    public SportsEventRegistration setLookingForPartner(Long registrationId, Long requestingUserId, boolean admin, boolean looking) {
        SportsEventRegistration reg = requireRegistration(registrationId);
        requireOwnerOrAdmin(reg, requestingUserId, admin);

        if (!isDoubles(reg.getMatchType())) {
            throw new InvalidInputException("The open partner pool is only available for Doubles or Mixed Doubles events.");
        }
        if (reg.getStatus() == SportsEventRegistration.RegistrationStatus.WITHDRAWN
                || reg.getStatus() == SportsEventRegistration.RegistrationStatus.REJECTED) {
            throw new InvalidInputException("Cannot change partner search for a " + reg.getStatus() + " registration.");
        }
        if (looking && hasPartner(reg)) {
            throw new InvalidInputException("This registration already has a partner. Remove the partner before looking again.");
        }

        reg.setLookingForPartner(looking);
        reg.setPartnerSearchUpdatedAt(LocalDateTime.now());
        SportsEventRegistration saved = regRepo.save(reg);

        if (!looking) {
            // Leaving the pool invalidates any pending asks.
            requestRepo.declineOtherPendingRequests(saved.getId(), -1L,
                    "Player is no longer looking for a partner.", LocalDateTime.now());
        }

        auditService.record(
                AuditAction.PARTNER_NOMINATED,
                AuditModule.SPORTS,
                "SportsEventRegistration",
                String.valueOf(saved.getId()),
                null,
                looking ? "Looking for partner" : "Stopped looking for partner"
        );
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PartnerPoolEntryView> getOpenPartnerPool(Long eventId, Long viewingUserId) {
        List<SportsEventRegistration> pool = regRepo.findOpenPartnerPool(eventId);
        return pool.stream()
                .map(reg -> {
                    long pending = requestRepo.countByTargetRegistrationIdAndStatus(
                            reg.getId(), SportsPartnerRequest.PartnerRequestStatus.REQUESTED);
                    boolean sent = viewingUserId != null && requestRepo.existsByTargetRegistrationIdAndRequesterIdAndStatus(
                            reg.getId(), viewingUserId, SportsPartnerRequest.PartnerRequestStatus.REQUESTED);
                    return new PartnerPoolEntryView(reg, pending, sent);
                })
                .toList();
    }

    @Override
    @Transactional
    public SportsPartnerRequest createRequest(Long targetRegistrationId, Long requesterUserId, Long requesterFamilyMemberId, String message) {
        SportsEventRegistration target = requireRegistration(targetRegistrationId);
        SportsEvent event = target.getEvent();
        if (event == null) {
            throw new InvalidInputException("This registration is not linked to an event.");
        }
        if (!isDoubles(target.getMatchType())) {
            throw new InvalidInputException("Partner requests are only available for Doubles or Mixed Doubles events.");
        }
        if (!isActive(target) || !Boolean.TRUE.equals(target.getLookingForPartner()) || hasPartner(target)) {
            throw new InvalidInputException("This player is no longer looking for a partner.");
        }

        AppUser requesterUser;
        FamilyMember requesterFamily = null;
        if (requesterFamilyMemberId != null) {
            requesterFamily = familyMemberRepository.findById(requesterFamilyMemberId)
                    .orElseThrow(() -> new ResourceNotFoundException("FamilyMember", requesterFamilyMemberId));
            if (requesterFamily.getUser() == null || !requesterFamily.getUser().getId().equals(requesterUserId)) {
                throw new UnauthorizedActionException("You can only request a partner for your own family members.");
            }
            requesterUser = requesterFamily.getUser();
        } else {
            requesterUser = userRepo.findById(requesterUserId)
                    .orElseThrow(() -> new ResourceNotFoundException("User", requesterUserId));
        }

        if (isSameParticipant(target, requesterUser, requesterFamily)) {
            throw new InvalidInputException("You cannot request to partner with your own registration.");
        }

        // The requester must not already be playing in this event/format.
        SportsEvent.MatchFormat matchFormat = target.getMatchType();
        assertNotAlreadyPlaying(target, requesterUser, requesterFamily, matchFormat);

        if (requesterFamily != null) {
            if (requestRepo.existsByTargetRegistrationIdAndRequesterFamilyMemberIdAndStatus(
                    target.getId(), requesterFamily.getId(), SportsPartnerRequest.PartnerRequestStatus.REQUESTED)) {
                throw new InvalidInputException("You already have a pending request for this player.");
            }
            if (requestRepo.hasOpenOutgoingRequestForEventByFamilyMember(event.getId(), requesterFamily.getId())) {
                throw new InvalidInputException("This family member already has a pending partner request for this event.");
            }
        } else {
            if (requestRepo.existsByTargetRegistrationIdAndRequesterIdAndStatus(
                    target.getId(), requesterUser.getId(), SportsPartnerRequest.PartnerRequestStatus.REQUESTED)) {
                throw new InvalidInputException("You already have a pending request for this player.");
            }
            if (requestRepo.hasOpenOutgoingRequestForEventByUser(event.getId(), requesterUser.getId())) {
                throw new InvalidInputException("You already have a pending partner request for this event.");
            }
        }

        validatePairingEligibility(target, requesterUser, requesterFamily);

        SportsPartnerRequest request = SportsPartnerRequest.builder()
                .event(event)
                .community(event.getCommunity())
                .targetRegistration(target)
                .requester(requesterFamily != null ? null : requesterUser)
                .requesterFamilyMember(requesterFamily)
                .message(trimToNull(message))
                .status(SportsPartnerRequest.PartnerRequestStatus.REQUESTED)
                .createdAt(LocalDateTime.now())
                .build();
        SportsPartnerRequest saved = requestRepo.save(request);

        notifyPoolOwner(saved, target, requesterUser, requesterFamily);

        auditService.record(
                AuditAction.PARTNER_NOMINATED,
                AuditModule.SPORTS,
                "SportsPartnerRequest",
                String.valueOf(saved.getId()),
                null,
                "requested pairing with registration=" + target.getId()
        );
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsPartnerRequest> getRequestsForUser(Long userId) {
        return requestRepo.findVisibleToUser(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SportsPartnerRequest> getRequestsForEvent(Long eventId) {
        return requestRepo.findByEventIdOrderByCreatedAtDesc(eventId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PartnerRequestSummaryView> getRequestSummary(Collection<Long> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return List.of();
        }
        // Bucket order: pending, accepted, declined, cancelled, expired.
        Map<Long, long[]> counts = new HashMap<>();
        for (Object[] row : requestRepo.countByEventAndStatus(eventIds)) {
            Long eventId = (Long) row[0];
            SportsPartnerRequest.PartnerRequestStatus status = (SportsPartnerRequest.PartnerRequestStatus) row[1];
            long count = ((Number) row[2]).longValue();
            long[] bucket = counts.computeIfAbsent(eventId, key -> new long[5]);
            switch (status) {
                case REQUESTED -> bucket[0] += count;
                case ACCEPTED -> bucket[1] += count;
                case DECLINED -> bucket[2] += count;
                case CANCELLED -> bucket[3] += count;
                case EXPIRED -> bucket[4] += count;
            }
        }
        return counts.entrySet().stream()
                .map(entry -> new PartnerRequestSummaryView(
                        entry.getKey(),
                        entry.getValue()[0],
                        entry.getValue()[1],
                        entry.getValue()[2],
                        entry.getValue()[3],
                        entry.getValue()[4]))
                .sorted(Comparator.comparing(PartnerRequestSummaryView::eventId))
                .toList();
    }

    @Override
    @Transactional
    public SportsPartnerRequest respond(Long requestId, Long respondingUserId, boolean admin, boolean accept, String reason) {
        SportsPartnerRequest request = requestRepo.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsPartnerRequest", requestId));

        if (request.getStatus() != SportsPartnerRequest.PartnerRequestStatus.REQUESTED) {
            throw new InvalidInputException("This partner request is already " + request.getStatus() + ".");
        }
        if (request.isExpired()) {
            request.setStatus(SportsPartnerRequest.PartnerRequestStatus.EXPIRED);
            request.setRespondedAt(LocalDateTime.now());
            requestRepo.save(request);
            throw new InvalidInputException("This partner request has expired.");
        }

        SportsEventRegistration target = request.getTargetRegistration();
        requireOwnerOrAdmin(target, respondingUserId, admin);

        AppUser responder = userRepo.findById(respondingUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User", respondingUserId));

        if (accept) {
            // Lock the pool entry so two simultaneous acceptances cannot both pair.
            target = regRepo.findByIdForUpdate(target.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("SportsEventRegistration", request.getTargetRegistration().getId()));

            if (!isActive(target) || hasPartner(target) || !Boolean.TRUE.equals(target.getLookingForPartner())) {
                // Someone else accepted first or the entry left the pool.
                request.setStatus(SportsPartnerRequest.PartnerRequestStatus.DECLINED);
                request.setDeclineReason("This player is no longer available.");
                request.setRespondedAt(LocalDateTime.now());
                request.setRespondedBy(responder);
                requestRepo.save(request);
                throw new InvalidInputException("This player is no longer available to partner.");
            }

            AppUser partnerUser = request.getRequester();
            FamilyMember partnerFamily = request.getRequesterFamilyMember();

            // The requester may have registered elsewhere in this event while the
            // request was pending, so re-check before binding.
            AppUser requesterOwner = partnerFamily != null ? partnerFamily.getUser() : partnerUser;
            if (requesterOwner != null) {
                assertNotAlreadyPlaying(target, requesterOwner, partnerFamily, target.getMatchType());
            }

            target.setPartner(partnerUser);
            target.setPartnerFamilyMember(partnerFamily);
            target.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED);
            target.setPartnerConfirmedAt(LocalDateTime.now());
            target.setPartnerDeclineReason(null);
            target.setLookingForPartner(false);
            target.setPartnerSearchUpdatedAt(LocalDateTime.now());
            regRepo.save(target);

            request.setStatus(SportsPartnerRequest.PartnerRequestStatus.ACCEPTED);
            request.setRespondedAt(LocalDateTime.now());
            request.setRespondedBy(responder);
            SportsPartnerRequest saved = requestRepo.save(request);

            requestRepo.declineOtherPendingRequests(
                    target.getId(), saved.getId(),
                    "This player paired with someone else.", LocalDateTime.now());

            notifyRequester(saved, true, null);
            auditService.record(
                    AuditAction.PARTNER_CONFIRMED,
                    AuditModule.SPORTS,
                    "SportsPartnerRequest",
                    String.valueOf(saved.getId()),
                    null,
                    "accepted by registration=" + target.getId()
            );
            return saved;
        }

        request.setStatus(SportsPartnerRequest.PartnerRequestStatus.DECLINED);
        request.setDeclineReason(trimToNull(reason));
        request.setRespondedAt(LocalDateTime.now());
        request.setRespondedBy(responder);
        SportsPartnerRequest saved = requestRepo.save(request);
        notifyRequester(saved, false, reason);
        auditService.record(
                AuditAction.PARTNER_DECLINED,
                AuditModule.SPORTS,
                "SportsPartnerRequest",
                String.valueOf(saved.getId()),
                null,
                "declined by registration=" + target.getId() + (reason != null ? ", reason=" + reason : "")
        );
        return saved;
    }

    @Override
    @Transactional
    public SportsPartnerRequest cancel(Long requestId, Long requestingUserId, boolean admin) {
        SportsPartnerRequest request = requestRepo.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsPartnerRequest", requestId));

        boolean isRequester = (request.getRequester() != null && request.getRequester().getId().equals(requestingUserId))
                || (request.getRequesterFamilyMember() != null && request.getRequesterFamilyMember().getUser() != null
                && request.getRequesterFamilyMember().getUser().getId().equals(requestingUserId));
        if (!isRequester && !admin) {
            throw new UnauthorizedActionException("You can only cancel your own partner request.");
        }
        if (request.getStatus() != SportsPartnerRequest.PartnerRequestStatus.REQUESTED) {
            throw new InvalidInputException("This partner request is already " + request.getStatus() + ".");
        }

        request.setStatus(SportsPartnerRequest.PartnerRequestStatus.CANCELLED);
        request.setRespondedAt(LocalDateTime.now());
        return requestRepo.save(request);
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private SportsEventRegistration requireRegistration(Long id) {
        return regRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEventRegistration", id));
    }

    private static boolean isDoubles(SportsEvent.MatchFormat format) {
        return format == SportsEvent.MatchFormat.DOUBLES || format == SportsEvent.MatchFormat.MIXED_DOUBLES;
    }

    private static boolean isActive(SportsEventRegistration reg) {
        return reg.getStatus() == null || ACTIVE_STATUSES.contains(reg.getStatus());
    }

    private static boolean hasPartner(SportsEventRegistration reg) {
        return reg.getPartner() != null || reg.getPartnerFamilyMember() != null;
    }

    private static boolean isSameParticipant(SportsEventRegistration reg, AppUser user, FamilyMember family) {
        if (family != null) {
            return reg.getFamilyMember() != null && family.getId().equals(reg.getFamilyMember().getId());
        }
        return reg.getUser() != null && reg.getUser().getId().equals(user.getId());
    }

    private static void requireOwnerOrAdmin(SportsEventRegistration reg, Long userId, boolean admin) {
        if (admin) {
            return;
        }
        boolean owner = (reg.getUser() != null && reg.getUser().getId().equals(userId))
                || (reg.getFamilyMember() != null && reg.getFamilyMember().getUser() != null
                && reg.getFamilyMember().getUser().getId().equals(userId));
        if (!owner) {
            throw new UnauthorizedActionException("You can only manage partner requests for your own registration.");
        }
    }

    private void assertNotAlreadyPlaying(SportsEventRegistration target, AppUser user, FamilyMember family, SportsEvent.MatchFormat format) {
        Long eventId = target.getEvent().getId();
        boolean playing;
        if (family != null) {
            playing = regRepo.existsByEventIdAndFamilyMemberIdAndMatchTypeAndStatusIn(eventId, family.getId(), format, ACTIVE_STATUSES)
                    || regRepo.existsByEventIdAndPartnerFamilyMemberIdAndMatchTypeAndStatusIn(eventId, family.getId(), format, ACTIVE_STATUSES);
        } else {
            playing = regRepo.existsByEventIdAndUserIdAndMatchTypeAndStatusIn(eventId, user.getId(), format, ACTIVE_STATUSES)
                    || regRepo.existsByEventIdAndPartnerIdAndMatchTypeAndStatusIn(eventId, user.getId(), format, ACTIVE_STATUSES);
        }
        if (playing) {
            throw new InvalidInputException("This player is already registered for this event in this format.");
        }
    }

    /** Mirrors the registration-time gender and age rules so a pairing cannot bypass them. */
    private void validatePairingEligibility(SportsEventRegistration target, AppUser requesterUser, FamilyMember requesterFamily) {
        SportsEvent event = target.getEvent();
        SportsPlayerCategory category = target.getCategory();

        String targetGender = genderOf(target);
        String requesterGender = requesterFamily != null
                ? normalize(requesterFamily.getGender())
                : normalize(requesterUser.getGender());

        if (!targetGender.isEmpty() && !requesterGender.isEmpty()) {
            String catGender = category != null ? normalize(category.getGender()) : "ALL";
            boolean mandatoryMixed = event.getMandatoryMixedDoubles() == null || event.getMandatoryMixedDoubles();

            if ("MALE".equals(catGender) && (!"MALE".equals(targetGender) || !"MALE".equals(requesterGender))) {
                throw new InvalidInputException("This category requires both players to be Male.");
            }
            if ("FEMALE".equals(catGender) && (!"FEMALE".equals(targetGender) || !"FEMALE".equals(requesterGender))) {
                throw new InvalidInputException("This category requires both players to be Female.");
            }
            if (("MIXED".equals(catGender) || target.getMatchType() == SportsEvent.MatchFormat.MIXED_DOUBLES) && mandatoryMixed) {
                boolean validMixed = ("MALE".equals(targetGender) && "FEMALE".equals(requesterGender))
                        || ("FEMALE".equals(targetGender) && "MALE".equals(requesterGender));
                if (!validMixed) {
                    throw new InvalidInputException("Mixed Doubles requires one Male and one Female player.");
                }
            }
        }

        Integer requesterAge = requesterFamily != null ? ageOf(requesterFamily) : ageOf(requesterUser);
        if (requesterAge != null) {
            Integer minAge = category != null && category.getMinAge() != null ? category.getMinAge() : event.getMinAge();
            Integer maxAge = category != null && category.getMaxAge() != null ? category.getMaxAge() : event.getMaxAge();
            if (minAge != null && requesterAge < minAge) {
                throw new InvalidInputException("This player is below the minimum age (" + minAge + ") for this category.");
            }
            if (maxAge != null && requesterAge > maxAge) {
                throw new InvalidInputException("This player is above the maximum age (" + maxAge + ") for this category.");
            }
        }
    }

    private void notifyPoolOwner(SportsPartnerRequest request, SportsEventRegistration target, AppUser requesterUser, FamilyMember requesterFamily) {
        Long ownerId = target.getUser() != null
                ? target.getUser().getId()
                : (target.getFamilyMember() != null && target.getFamilyMember().getUser() != null
                ? target.getFamilyMember().getUser().getId() : null);
        if (ownerId == null || ownerId.equals(requesterUser.getId())) {
            return;
        }
        String requesterName = requesterFamily != null ? requesterFamily.getName() : requesterUser.getFullName();
        String eventName = request.getEvent() != null ? request.getEvent().getName() : "the event";
        try {
            notificationService.createNotification(
                    ownerId,
                    NotificationType.PARTNER_SELECTED,
                    NotificationCategory.SPORTS,
                    "New partner request - " + eventName,
                    requesterName + " would like to partner with you for " + eventName
                            + (request.getMessage() != null ? ". Message: " + request.getMessage() : "."),
                    "/sports?tab=my-sports&partnerRequests=1",
                    ReferenceType.SPORTS_EVENT,
                    request.getEvent() != null ? request.getEvent().getId() : null,
                    NotificationPriority.HIGH,
                    null,
                    request.getCommunity() != null ? request.getCommunity().getId() : null
            );
        } catch (Exception e) {
            log.warn("Failed to notify pool owner for partner request {}", request.getId(), e);
        }
    }

    private void notifyRequester(SportsPartnerRequest request, boolean accepted, String reason) {
        Long requesterId = request.getRequester() != null
                ? request.getRequester().getId()
                : (request.getRequesterFamilyMember() != null && request.getRequesterFamilyMember().getUser() != null
                ? request.getRequesterFamilyMember().getUser().getId() : null);
        if (requesterId == null) {
            return;
        }
        String eventName = request.getEvent() != null ? request.getEvent().getName() : "the event";
        try {
            notificationService.createNotification(
                    requesterId,
                    accepted ? NotificationType.PARTNER_CONFIRMED : NotificationType.PARTNER_DECLINED,
                    NotificationCategory.SPORTS,
                    accepted ? "Partner request accepted - " + eventName : "Partner request declined - " + eventName,
                    accepted
                            ? "You are now paired for " + eventName + ". See you on the court!"
                            : "Your partner request for " + eventName + " was declined"
                            + (reason != null && !reason.isBlank() ? ": " + reason : "."),
                    "/sports?tab=my-sports&partnerRequests=1",
                    ReferenceType.SPORTS_EVENT,
                    request.getEvent() != null ? request.getEvent().getId() : null,
                    NotificationPriority.HIGH,
                    null,
                    request.getCommunity() != null ? request.getCommunity().getId() : null
            );
        } catch (Exception e) {
            log.warn("Failed to notify requester for partner request {}", request.getId(), e);
        }
    }

    private static String genderOf(SportsEventRegistration reg) {
        if (reg.getFamilyMember() != null) {
            return normalize(reg.getFamilyMember().getGender());
        }
        return reg.getUser() != null ? normalize(reg.getUser().getGender()) : "";
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }

    private static Integer ageOf(AppUser user) {
        if (user.getDateOfBirth() == null) {
            return null;
        }
        return Period.between(user.getDateOfBirth(), LocalDate.now()).getYears();
    }

    private static Integer ageOf(FamilyMember family) {
        if (family.getDob() != null && !family.getDob().isBlank()) {
            try {
                return Period.between(LocalDate.parse(family.getDob().trim()), LocalDate.now()).getYears();
            } catch (Exception ignored) {
                // fall through to the stored age
            }
        }
        return family.getAge();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
