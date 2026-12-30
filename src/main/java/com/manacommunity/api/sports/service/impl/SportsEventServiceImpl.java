package com.manacommunity.api.sports.service.impl;
import com.manacommunity.api.dto.TeamRegistrationRequest;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsEventFormat;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.model.SportsEventSponsor;
import com.manacommunity.api.sports.model.SportsEventStatus;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.model.SportsNotificationScheduler;
import com.manacommunity.api.sports.model.SportsPlayerCategory;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.model.TournamentType;
import com.manacommunity.api.sports.model.SportsVenue;
import com.manacommunity.api.sports.repository.SportsAuctionConfigRepository;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsEventFormatRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.repository.SportsEventRepository;
import com.manacommunity.api.sports.repository.SportsMetaRepository;
import com.manacommunity.api.sports.repository.SportsNotificationSchedulerRepository;
import com.manacommunity.api.sports.repository.SportsPlayerCategoryRepository;
import com.manacommunity.api.sports.repository.SportsPlayerRankingRepository;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.sports.repository.SportsVenueRepository;


import com.manacommunity.api.model.Community;

import com.manacommunity.api.user.repository.AppUserRepository;

import com.manacommunity.api.user.model.AppUser;
import java.util.ArrayList;

import com.manacommunity.api.sports.dto.SportsEventRequest;
import com.manacommunity.api.sports.dto.SportsNotificationScheduleDto;
import com.manacommunity.api.dto.RegistrationRequest;
import com.manacommunity.api.dto.SponsorDto;
import com.manacommunity.api.exception.*;
import com.manacommunity.api.email.RegistrationEmailService;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.service.SportsEventService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.List;

import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.repository.ContactRepository;
import com.manacommunity.api.model.Contact;
import com.manacommunity.api.dto.ContactDto;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsEventServiceImpl implements SportsEventService {

    private final SportsEventRepository eventRepo;
    private final SportsEventRegistrationRepository regRepo;
    private final SportsMetaRepository sportMetaRepo;
    private final SportsPlayerCategoryRepository categoryRepo;
    private final SportsNotificationSchedulerRepository schedulerRepo;
    private final AppUserRepository userRepo;
    private final CommunityRepository communityRepo;
    private final SportsVenueRepository venueRepo;
    private final SportsAuctionConfigRepository auctionConfigRepo;
    private final SportsAuctionTeamRepository auctionTeamRepo;
    private final SportsAuctionPlayerRepository playerRepo;
    private final SportsTournamentRepository tournamentRepo;
    private final RegistrationEmailService registrationEmailService;
    private final NotificationManagementService notificationService;
    private final com.manacommunity.api.service.RecaptchaService recaptchaService;
    private final com.manacommunity.api.service.OtpService otpService;
    private final ContactRepository contactRepository;
    private final com.manacommunity.api.sports.repository.SportsEventFormatRepository formatRepo;
    private final AuditService auditService;
    private final com.manacommunity.api.user.repository.FamilyMemberRepository familyMemberRepository;
    private final SportsPlayerRankingRepository rankingRepo;
    private final com.manacommunity.api.sports.repository.SportsAuctionConfigCategoryRepository auctionConfigCategoryRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsDashboardCacheService dashboardCacheService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsAnalyticsCacheService analyticsCacheService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.repository.SportsTournamentConfigRepository scheduleConfigRepo;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.repository.SportsTournamentMatchRepository scheduleMatchRepo;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.service.ChatService chatService;

    private void invalidateSportsCaches() {
        if (dashboardCacheService != null) dashboardCacheService.invalidateAll();
        if (analyticsCacheService != null) analyticsCacheService.invalidateAll();
    }

    private java.util.List<Contact> resolveContacts(java.util.List<ContactDto> dtos) {
        if (dtos == null || dtos.isEmpty()) return new java.util.ArrayList<>();
        return dtos.stream().map(dto -> {
            if (dto.getId() != null) {
                return contactRepository.findById(dto.getId())
                        .orElseGet(() -> contactRepository.save(Contact.builder()
                                .name(dto.getName()).title(dto.getTitle())
                                .number(dto.getNumber()).email(dto.getEmail()).build()));
            }
            return contactRepository.findByNameAndNumberAndEmail(dto.getName(), dto.getNumber(), dto.getEmail())
                    .orElseGet(() -> contactRepository.save(Contact.builder()
                            .name(dto.getName()).title(dto.getTitle())
                            .number(dto.getNumber()).email(dto.getEmail()).build()));
        }).collect(java.util.stream.Collectors.toList());
    }

    private Integer resolveMaxParticipants(SportsEvent event) {
        if (event == null) {
            return null;
        }
        if (event.getMaxParticipants() != null) {
            return event.getMaxParticipants();
        }
        if (event.getTournament() != null && event.getTournament().getMaxParticipants() != null) {
            return event.getTournament().getMaxParticipants();
        }
        return null;
    }

    @Transactional
    public SportsEvent createEvent(SportsEventRequest req, Long adminUserId) {
        SportsMeta sport = sportMetaRepo.findById(req.getSportId())
                .orElseThrow(() -> new ResourceNotFoundException("Sport", req.getSportId()));

        SportsTournament tournament = null;
        if (req.getTournamentId() != null) {
            tournament = tournamentRepo.findById(req.getTournamentId())
                    .orElseGet(() -> {
                        return eventRepo.findById(req.getTournamentId())
                                .map(SportsEvent::getTournament)
                                .filter(java.util.Objects::nonNull)
                                .orElseThrow(() -> new ResourceNotFoundException("SportsTournament", req.getTournamentId()));
                    });
            validateEventDatesWithinTournament(req.getEventDateStart(), req.getEventDateEnd(), tournament);
        }
        Long tournamentId = (tournament != null) ? tournament.getId() : null;

        // Idempotency deduplication check: if an identical event was created in the last 20 seconds, return it
        if (req.getCommunityId() != null && req.getName() != null) {
            LocalDateTime recentThreshold = LocalDateTime.now().minusSeconds(20);
            List<SportsEvent> recentDuplicates = eventRepo.findRecentDuplicates(
                    req.getCommunityId(),
                    sport.getId(),
                    req.getName(),
                    tournamentId,
                    recentThreshold
            );
            if (!recentDuplicates.isEmpty()) {
                SportsEvent existing = recentDuplicates.get(0);
                log.warn("Duplicate sports event creation prevented: returning existing event id={} for name='{}'",
                        existing.getId(), existing.getName());
                return existing;
            }
        }

        SportsVenue venue = null;
        if (req.getVenueId() != null) {
            venue = venueRepo.findById(req.getVenueId())
                    .orElseThrow(() -> new ResourceNotFoundException("Venue", req.getVenueId()));
        }

        SportsEvent event = SportsEvent.builder()
                .name(req.getName())
                .active(true)
                .sport(sport)
                .community(communityRepo.findById(req.getCommunityId()).orElseThrow(() -> new ResourceNotFoundException("Community", req.getCommunityId())))
                .eventDateStart(req.getEventDateStart())
                .eventDateEnd(req.getEventDateEnd())
                .registrationDateStart(req.getRegistrationDateStart())
                .registrationDateEnd(req.getRegistrationDateEnd())
                .venue(venue)
                .maxParticipants(req.getMaxParticipants() != null ? req.getMaxParticipants() : 64)
                .status(SportsEventStatus.DRAFT)
                .tournamentType(req.getTournamentType() != null
                        ? SportsEvent.TournamentType.valueOf(req.getTournamentType()) : null)
                .createdBy(userRepo.getReferenceById(adminUserId))
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .disputeCommittee(resolveDisputeCommittee(req.getDisputeCommitteeIds()))
                .minPlayers(req.getMinPlayers())
                .maxPlayers(req.getMaxPlayers())
                .requiredTeams(req.getRequiredTeams())
                .registrationFee(req.getRegistrationFee())
                .gender(req.getGender())
                .playersBorn(req.getPlayersBorn())
                .contactName(req.getContactName())
                .contactNumber(req.getContactNumber())
                .contactEmail(req.getContactEmail())
                .contacts(resolveContacts(req.getContacts()))
                .otherContacts(req.getOtherContacts())
                .auctionEnabled(req.getAuction() != null ? req.getAuction() : (req.getAuctionEnabled() != null && req.getAuctionEnabled()))
                .bannerImage(req.getBannerImage())
                .tournamentLevel(req.getTournamentLevel())
                .description(req.getDescription())
                .startTime(req.getStartTime())
                .dueTime(req.getDueTime())
                .minAge(req.getMinAge() != null ? req.getMinAge() : 0)
                .maxAge(req.getMaxAge() != null ? req.getMaxAge() : 100)
                .adminApprovalRequired(req.getAdminApprovalRequired() == null || req.getAdminApprovalRequired())
                .mandatoryMixedDoubles(req.getMandatoryMixedDoubles() == null || req.getMandatoryMixedDoubles())
                .allowHigherAgeCategory(req.getAllowHigherAgeCategory() == null || req.getAllowHigherAgeCategory())
                .allowMultipleCategories(req.getAllowMultipleCategories() == null || req.getAllowMultipleCategories())
                .build();

        event.setFormat(parseMatchFormats(req.getFormat()));

        if (req.getCategoryIds() != null)
            event.setCategories(new java.util.HashSet<>(categoryRepo.findAllById(req.getCategoryIds())));

        if (req.getSponsors() != null) {
            List<SportsEventSponsor> sponsorsList = new java.util.ArrayList<>();
            for (SponsorDto s : req.getSponsors()) {
                sponsorsList.add(SportsEventSponsor.builder()
                        .event(event)
                        .category(s.getCategory())
                        .name(s.getName())
                        .url(s.getUrl())
                        .build());
            }
            event.setSponsors(sponsorsList);
        }

        if (tournament != null) {
            event.setTournament(tournament);
        }

        SportsEvent saved = eventRepo.save(event);

        if (req.getNotifications() != null)
            scheduleNotifications(saved, req.getNotifications());

        auditService.record(
            AuditAction.SPORTS_EVENT_CREATED,
            AuditModule.SPORTS,
            "SportsEvent",
            String.valueOf(saved.getId()),
            null,
            "name=" + saved.getName() + ", sport=" + (saved.getSport() != null ? saved.getSport().getName() : "")
        );
        invalidateSportsCaches();

        return saved;
    }

    @Override
    @Transactional
    public SportsEventRegistration registerOthers(RegistrationRequest req, Long requesterUserId) {
        return registerOthers(req, requesterUserId, false);
    }

    @Override
    @Transactional
    public SportsEventRegistration registerOthers(RegistrationRequest req, Long requesterUserId, boolean admin) {
        if (req.getParticipantUserId() == null) {
            throw new InvalidInputException("Select a community resident before registering for someone else.");
        }
        AppUser requester = userRepo.findById(requesterUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User", requesterUserId));
        AppUser participant = userRepo.findById(req.getParticipantUserId())
                .orElseThrow(() -> new ResourceNotFoundException("User", req.getParticipantUserId()));
        SportsEvent event = eventRepo.findById(req.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("Event", req.getEventId()));

        Long requesterCommunityId = requester.getCommunity() != null ? requester.getCommunity().getId() : null;
        Long participantCommunityId = participant.getCommunity() != null ? participant.getCommunity().getId() : null;
        Long eventCommunityId = event.getCommunity() != null ? event.getCommunity().getId() : null;
        if (requesterCommunityId == null || !requesterCommunityId.equals(participantCommunityId)
                || (eventCommunityId != null && !eventCommunityId.equals(participantCommunityId))) {
            throw new UnauthorizedActionException("You can only register residents from the event's community.");
        }

        if (req.getEmail() == null || req.getEmail().isBlank()) {
            req.setEmail(participant.getEmail() != null && !participant.getEmail().isBlank()
                    ? participant.getEmail()
                    : requester.getEmail());
        }
        if (req.getFamilyMemberId() != null) {
            familyMemberRepository.findByIdAndUserId(req.getFamilyMemberId(), participant.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("FamilyMember", req.getFamilyMemberId()));
        } else {
            req.setPlayerName(participant.getFullName());
            req.setFlatNumber(com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(participant.getBlock(), participant.getFlatNo()));
            req.setGender(participant.getGender());
            if (participant.getDateOfBirth() != null) {
                req.setDateOfBirth(participant.getDateOfBirth().toString());
                req.setAge(Period.between(participant.getDateOfBirth(), LocalDate.now()).getYears());
                if (req.getAge() < 18 && regRepo.existsByUserIdAndAgeGreaterThanEqual(participant.getId(), 18)) {
                    throw new InvalidInputException("Age conflict detected: Historical records show prior participation in Adult categories. To register your child/family member, please add them via Family Members.");
                }
            }
            req.setRelation("SELF");
        }
        return registerUser(req, participant.getId(), admin);
    }

    /** Events without a list of formats take any. In a team event, people sign up one by one as SINGLES. */
    private static boolean acceptsFormat(SportsEvent event, SportsEvent.MatchFormat requested) {
        List<com.manacommunity.api.sports.model.SportsEventFormat> offered = event.getEventFormats();
        return offered == null || offered.isEmpty() || offered.stream().anyMatch(f -> f.getFormat() == requested
                || (f.getFormat() == SportsEvent.MatchFormat.TEAM && requested == SportsEvent.MatchFormat.SINGLES));
    }

    @Override
    @Transactional
    public SportsEventRegistration registerUser(RegistrationRequest req, Long userId) {
        return registerUser(req, userId, false);
    }

    @Override
    @Transactional
    public SportsEventRegistration registerUser(RegistrationRequest req, Long userId, boolean admin) {
        SportsEvent event = eventRepo.findById(req.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("Event", req.getEventId()));

        if (!admin) {
            SportsTournament tourney = event.getTournament();
            LocalDate regEnd = event.getRegistrationDateEnd() != null
                    ? event.getRegistrationDateEnd()
                    : (tourney != null ? tourney.getRegistrationDateEnd() : null);

            boolean isClosed = Boolean.FALSE.equals(event.getActive())
                    || event.getStatus() != SportsEventStatus.REGISTRATION_OPEN
                    || (tourney != null && tourney.getRegistrationStatus() != null && (tourney.getRegistrationStatus() == SportsEventStatus.REGISTRATION_CLOSED
                            || tourney.getRegistrationStatus() == SportsEventStatus.COMPLETED
                            || tourney.getRegistrationStatus() == SportsEventStatus.CANCELLED));
            if (!isClosed && regEnd != null && regEnd.isBefore(LocalDate.now())) {
                isClosed = true;
            }

            if (isClosed) {
                String statusName = event.getStatus() != SportsEventStatus.REGISTRATION_OPEN
                        ? event.getStatus().name()
                        : (tourney != null && tourney.getRegistrationStatus() != null ? tourney.getRegistrationStatus().name() : "REGISTRATION_CLOSED");
                throw new RegistrationClosedException(event.getName(), statusName);
            }
        }

        // Anti-abuse gates (both no-ops unless enabled in config): bot check then
        // proof the registrant controls the email they're submitting. Admins bypass these gates.
        if (!admin) {
            recaptchaService.verify(req.getRecaptchaToken(), null);
            otpService.assertEmailVerified(req.getEmail());
        }

        AppUser user = userRepo.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));

        // Resolve participant identity (either User self, or FamilyMember)
        String pName;
        String email = req.getEmail() != null && !req.getEmail().isBlank() ? req.getEmail() : user.getEmail();
        String flat = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                user.getBlock(),
                req.getFlatNumber() != null && !req.getFlatNumber().isBlank() ? req.getFlatNumber() : user.getFlatNo());
        String relation = req.getRelation();
        int age;
        String gender = user.getGender();
        com.manacommunity.api.user.model.FamilyMember familyMember = null;

        if (req.getFamilyMemberId() != null) {
            com.manacommunity.api.user.model.FamilyMember member = familyMemberRepository.findByIdAndUserId(req.getFamilyMemberId(), userId)
                    .orElseGet(() -> familyMemberRepository.findById(req.getFamilyMemberId())
                            .orElseThrow(() -> new ResourceNotFoundException("FamilyMember", req.getFamilyMemberId())));
            familyMember = member;
            pName = member.getName();
            relation = member.getRelation();
            gender = member.getGender();
            if (gender == null || gender.trim().isEmpty()) {
                throw new InvalidInputException("Please update Gender for family member " + pName + " in your Profile before registering for sports events.");
            }
            if (member.getEmail() != null && !member.getEmail().isBlank()) {
                email = member.getEmail();
            }
            if (member.getDob() != null && !member.getDob().isBlank()) {
                try {
                    LocalDate memberDob = LocalDate.parse(member.getDob().trim());
                    age = Period.between(memberDob, LocalDate.now()).getYears();
                } catch (Exception e) {
                    age = member.getAge() != null ? member.getAge() : (req.getAge() != null ? req.getAge() : 0);
                }
            } else if (member.getAge() != null) {
                age = member.getAge();
            } else if (req.getAge() != null) {
                age = req.getAge();
            } else {
                throw new InvalidInputException("Please update Date of Birth for family member " + pName + " in your Profile before registering for sports events.");
            }
        } else {
            pName = req.getPlayerName() != null && !req.getPlayerName().isBlank() ? req.getPlayerName() : user.getFullName();

            boolean isSelf = normEq(pName, user.getFullName());

            if (req.getGender() != null && !req.getGender().isBlank()) {
                gender = req.getGender().trim().toUpperCase();
            } else {
                gender = user.getGender();
            }

            if (req.getAge() != null && req.getAge() > 0) {
                age = req.getAge();
            } else if (req.getDateOfBirth() != null && !req.getDateOfBirth().isBlank()) {
                try {
                    LocalDate pDob = LocalDate.parse(req.getDateOfBirth().trim());
                    age = Period.between(pDob, LocalDate.now()).getYears();
                } catch (Exception e) {
                    age = user.getDateOfBirth() != null ? Period.between(user.getDateOfBirth(), LocalDate.now()).getYears() : 0;
                }
            } else if (user.getDateOfBirth() != null) {
                age = Period.between(user.getDateOfBirth(), LocalDate.now()).getYears();
            } else {
                age = 0;
            }

            if (isSelf) {
                boolean missingDob = user.getDateOfBirth() == null;
                boolean missingGender = user.getGender() == null || user.getGender().trim().isEmpty();

                if (missingDob && missingGender) {
                    throw new InvalidInputException("Please update your Gender and Date of Birth in your Profile before registering for sports events.");
                } else if (missingDob) {
                    throw new InvalidInputException("Please update your Date of Birth in your Profile before registering for sports events.");
                } else if (missingGender) {
                    throw new InvalidInputException("Please update your Gender in your Profile before registering for sports events.");
                }
            } else {
                if (gender == null || gender.trim().isEmpty()) {
                    throw new InvalidInputException("Please select Gender for player " + pName + " before registering.");
                }
                if (age <= 0) {
                    throw new InvalidInputException("Please provide a valid Date of Birth / Age for player " + pName + " before registering.");
                }
            }
        }

        List<SportsEventRegistration.RegistrationStatus> activeStatuses = List.of(
                SportsEventRegistration.RegistrationStatus.PENDING,
                SportsEventRegistration.RegistrationStatus.REGISTERED,
                SportsEventRegistration.RegistrationStatus.CONFIRMED
        );

        SportsPlayerCategory category = categoryRepo.findById(req.getCategoryId())
                .orElseThrow(() -> new ResourceNotFoundException("SportsPlayerCategory", req.getCategoryId()));

        // Check if category is valid for this specific event (if event specifies categories)
        if (event.getCategories() != null && !event.getCategories().isEmpty()) {
            boolean validForEvent = event.getCategories().stream()
                    .anyMatch(c -> c.getId().equals(category.getId()));
            if (!validForEvent) {
                throw new InvalidInputException(
                        "Category '" + category.getName() + "' is not eligible for event '" + event.getName() + "'."
                );
            }
        }

        // 1 & 2. Validate participant age against Event & Category age rules
        validateAgeEligibility(age, event, category, null);

        // 3. Validate against Category Gender restrictions
        if (category.getGender() != null && !category.getGender().isBlank()) {
            String catGender = category.getGender().trim().toUpperCase();
            if (!"ALL".equals(catGender) && !"ANY".equals(catGender) && !"OPEN".equals(catGender) && !"MIXED".equals(catGender)) {
                String pGender = gender != null ? gender.trim().toUpperCase() : "";
                if (!pGender.equalsIgnoreCase(catGender) && !pGender.startsWith(catGender) && !catGender.startsWith(pGender)) {
                    throw new InvalidInputException(
                            "Gender mismatch: Category '" + category.getName() + "' is restricted to " + category.getGender() +
                            ", but player's gender is " + gender + "."
                    );
                }
            }
        }

        // 4. Historical Age Conflict Detection (Layer 2)
        // If registering self (not via family member, and pName matches user) as a junior (< 18),
        // but historical records show prior participation as adult (18+)
        boolean isSelfRegistration = req.getFamilyMemberId() == null && normEq(pName, user.getFullName());
        if (isSelfRegistration && age < 18) {
            boolean hasAdultHistory = regRepo.existsByUserIdAndAgeGreaterThanEqual(userId, 18);
            if (hasAdultHistory) {
                throw new InvalidInputException(
                        "Age conflict detected: Historical records show prior participation in Adult categories. " +
                        "To register your child/family member, please add them via Family Members."
                );
            }
        }

        SportsEvent.MatchFormat matchFormat = null;
        boolean formatRequested = false;
        com.manacommunity.api.sports.model.SportsEventFormat selectedFormat = null;

        if (req.getFormatId() != null) {
            selectedFormat = formatRepo.findById(req.getFormatId())
                    .orElseThrow(() -> new ResourceNotFoundException("SportsEventFormat", req.getFormatId()));
            if (!selectedFormat.getEvent().getId().equals(event.getId())) {
                throw new InvalidInputException("The selected format does not belong to this event.");
            }
            matchFormat = selectedFormat.getFormat();
        } else if (req.getMatchType() != null && !req.getMatchType().isBlank()) {
            try {
                matchFormat = SportsEvent.MatchFormat.valueOf(req.getMatchType().trim());
                formatRequested = true;
            } catch (IllegalArgumentException ignored) {}
        }

        if (matchFormat == null) {
            String catName = category.getName() != null ? category.getName().toUpperCase() : "";
            if (catName.contains("MIXED")) {
                matchFormat = SportsEvent.MatchFormat.MIXED_DOUBLES;
            } else if (req.getPartnerUserId() != null || req.getPartnerFamilyMemberId() != null || catName.contains("DOUBLES")) {
                matchFormat = SportsEvent.MatchFormat.DOUBLES;
            } else {
                matchFormat = SportsEvent.MatchFormat.SINGLES;
            }
        }

        if (selectedFormat == null && matchFormat != null) {
            final SportsEvent.MatchFormat targetFmt = matchFormat;
            if (event.getEventFormats() != null && !event.getEventFormats().isEmpty()) {
                selectedFormat = event.getEventFormats().stream()
                        .filter(f -> f.getFormat() == targetFmt)
                        .findFirst()
                        .orElse(null);
            }
            if (selectedFormat == null) {
                selectedFormat = formatRepo.findByEventIdAndFormat(event.getId(), targetFmt).orElse(null);
            }
            // Administrators may still place a player in another format, as the player import does.
            if (selectedFormat == null && formatRequested && !admin && !acceptsFormat(event, targetFmt)) {
                throw new InvalidInputException("The event '" + event.getName() + "' does not offer "
                        + targetFmt.name().replace('_', ' ') + ".");
            }
        }

        // Family member explicit duplicate guard (format-aware)
        if (familyMember != null) {
            boolean memberAlreadyRegistered = regRepo.existsByEventIdAndFamilyMemberIdAndMatchTypeAndStatusIn(
                    req.getEventId(), familyMember.getId(), matchFormat, activeStatuses);
            if (memberAlreadyRegistered) {
                throw new AlreadyRegisteredException(
                        familyMember.getName() + " (" + (familyMember.getRelation() != null ? familyMember.getRelation() : "Family Member") + ") has already been registered for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }
            boolean memberAlreadyPartner = regRepo.existsByEventIdAndPartnerFamilyMemberIdAndMatchTypeAndStatusIn(
                    req.getEventId(), familyMember.getId(), matchFormat, activeStatuses);
            if (memberAlreadyPartner) {
                throw new AlreadyRegisteredException(
                        familyMember.getName() + " is already confirmed as a doubles partner for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }
        } else if (user != null) {
            boolean userAlreadyPrimary = regRepo.existsByEventIdAndUserIdAndMatchTypeAndStatusIn(
                    req.getEventId(), user.getId(), matchFormat, activeStatuses);
            if (userAlreadyPrimary) {
                throw new AlreadyRegisteredException(
                        "You have already registered for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }
            boolean userAlreadyPartner = regRepo.existsByEventIdAndPartnerIdAndMatchTypeAndStatusIn(
                    req.getEventId(), user.getId(), matchFormat, activeStatuses);
            if (userAlreadyPartner) {
                throw new AlreadyRegisteredException(
                        "You are already confirmed as a doubles partner for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }
        }

        String finalEmail = email;
        String finalFlat = flat;
        String finalPlayerName = pName;

        boolean duplicate = regRepo.existsDuplicateRegistration(
                req.getEventId(), finalPlayerName, finalEmail, finalFlat, matchFormat);
        if (duplicate) {
            throw new AlreadyRegisteredException(
                    "Registration for " + pName
                            + " (" + (email != null && !email.isBlank() ? email : "no email") + ", "
                            + (flat != null && !flat.isBlank() ? flat : "no flat") + ") already exists"
                            + (matchFormat != null ? " for " + matchFormat.name().replace('_', ' ') : "") + ".");
        }

        long currentCount = regRepo.countByEventId(req.getEventId());
        Integer maxParticipants = resolveMaxParticipants(event);
        if (maxParticipants != null && currentCount >= maxParticipants) {
            throw new EventFullException(event.getName(), maxParticipants);
        }

        // Option B: Check for duplicate registration in the same match format across the tournament/sport
        validateOptionBDuplicates(user, familyMember, pName, event, category, matchFormat, activeStatuses);

        // Partner validation & duplicate guard
        AppUser partner = null;
        com.manacommunity.api.user.model.FamilyMember partnerFamilyMember = null;
        String partnerDisplayName = null;
        String partnerGender = "";

        if (req.getPartnerFamilyMemberId() != null) {
            partnerFamilyMember = familyMemberRepository.findById(req.getPartnerFamilyMemberId())
                    .orElseThrow(() -> new ResourceNotFoundException("Partner FamilyMember", req.getPartnerFamilyMemberId()));

            if (familyMember != null && familyMember.getId().equals(partnerFamilyMember.getId())) {
                throw new InvalidInputException("You cannot select the same family member as a doubles partner.");
            }

            partner = partnerFamilyMember.getUser() != null ? partnerFamilyMember.getUser() : user;
            partnerDisplayName = partnerFamilyMember.getName();
            partnerGender = partnerFamilyMember.getGender() != null ? partnerFamilyMember.getGender().trim().toUpperCase() : "";

            // Check if partner family member is already partner in another registration for this format
            boolean partnerFamilyAlreadySelected = regRepo.existsByEventIdAndPartnerFamilyMemberIdAndMatchTypeAndStatusIn(
                    req.getEventId(), partnerFamilyMember.getId(), matchFormat, activeStatuses);
            if (partnerFamilyAlreadySelected) {
                throw new AlreadyRegisteredException(
                        partnerDisplayName + " is already registered / pending as a partner for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }

            // Check if partner family member is already a primary registrant for this format
            boolean partnerFamilyAlreadyPrimary = regRepo.existsByEventIdAndFamilyMemberIdAndMatchTypeAndStatusIn(
                    req.getEventId(), partnerFamilyMember.getId(), matchFormat, activeStatuses);
            if (partnerFamilyAlreadyPrimary) {
                throw new AlreadyRegisteredException(
                        partnerDisplayName + " has already registered as a primary player for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }

            int partnerAge = 0;
            if (partnerFamilyMember.getDob() != null && !partnerFamilyMember.getDob().isBlank()) {
                try {
                    LocalDate pDob = LocalDate.parse(partnerFamilyMember.getDob().trim());
                    partnerAge = Period.between(pDob, LocalDate.now()).getYears();
                } catch (Exception e) {
                    partnerAge = partnerFamilyMember.getAge() != null ? partnerFamilyMember.getAge() : 0;
                }
            } else {
                partnerAge = partnerFamilyMember.getAge() != null ? partnerFamilyMember.getAge() : 0;
            }
            validateAgeEligibility(partnerAge, event, category, "Partner");

            // Partner Option B duplicate guard
            validateOptionBDuplicates(partner, partnerFamilyMember, partnerDisplayName, event, category, matchFormat, activeStatuses);
        } else if (req.getPartnerUserId() != null) {
            // Self as partner check
            if (req.getPartnerUserId().equals(userId)) {
                throw new InvalidInputException("You cannot select yourself as a doubles partner.");
            }

            partner = userRepo.findById(req.getPartnerUserId())
                    .orElseThrow(() -> new ResourceNotFoundException("User", req.getPartnerUserId()));
            partnerDisplayName = partner.getFullName();
            partnerGender = partner.getGender() != null ? partner.getGender().trim().toUpperCase() : "";

            // 1. Partner cannot already be partner in another registration for THIS event in the same format
            boolean partnerAlreadySelected = regRepo.existsByEventIdAndPartnerIdAndMatchTypeAndStatusIn(
                    req.getEventId(), req.getPartnerUserId(), matchFormat, activeStatuses);
            if (partnerAlreadySelected) {
                throw new AlreadyRegisteredException(
                        partner.getFullName() + " is already registered / pending as a partner for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }

            // 2. Partner cannot already be a primary registrant for THIS event in the same format
            boolean partnerAlreadyPrimary = regRepo.existsByEventIdAndUserIdAndMatchTypeAndStatusIn(
                    req.getEventId(), req.getPartnerUserId(), matchFormat, activeStatuses);
            if (partnerAlreadyPrimary) {
                throw new AlreadyRegisteredException(
                        partner.getFullName() + " has already registered for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }

            // 3. Partner age bounds validation (event and category limits)
            if (partner.getDateOfBirth() == null) {
                throw new InvalidInputException("Selected partner " + partnerDisplayName + " must update their Date of Birth in their Profile before registering for sports events.");
            }
            int partnerAge = Period.between(partner.getDateOfBirth(), LocalDate.now()).getYears();
            validateAgeEligibility(partnerAge, event, category, "Partner");

            // 4. Partner Option B duplicate guard
            validateOptionBDuplicates(partner, null, partnerDisplayName, event, category, matchFormat, activeStatuses);
        }

        // Check if the primary registering participant is already someone else's partner for this format
        if (familyMember != null) {
            boolean memberAlreadyPartner = regRepo.existsByEventIdAndPartnerFamilyMemberIdAndMatchTypeAndStatusIn(
                    req.getEventId(), familyMember.getId(), matchFormat, activeStatuses);
            if (memberAlreadyPartner) {
                throw new AlreadyRegisteredException(
                        familyMember.getName() + " has already been selected as a partner in another registration for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }
        } else if (partner != null) {
            boolean userAlreadyPartner = regRepo.existsByEventIdAndPartnerIdAndMatchTypeAndStatusIn(
                    req.getEventId(), userId, matchFormat, activeStatuses);
            if (userAlreadyPartner) {
                throw new AlreadyRegisteredException(
                        "You have already been selected as a partner in another registration for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }
        }

        // Doubles & Mixed Doubles Gender Validation
        if ((matchFormat == SportsEvent.MatchFormat.DOUBLES || matchFormat == SportsEvent.MatchFormat.MIXED_DOUBLES) && partner != null) {
            String catGender = category.getGender() != null ? category.getGender().trim().toUpperCase() : "ALL";
            String primaryGender = gender != null ? gender.trim().toUpperCase() : (user.getGender() != null ? user.getGender().trim().toUpperCase() : "");

            if (!primaryGender.isEmpty() && !partnerGender.isEmpty()) {
                // 1. Male-only Category Doubles (e.g. Men Doubles, Boys Doubles)
                if ("MALE".equals(catGender)) {
                    if (!"MALE".equals(primaryGender) || !"MALE".equals(partnerGender)) {
                        throw new InvalidInputException(
                                category.getName() + " requires both players to be Male. Selected: " +
                                pName + " (" + primaryGender + ") and " + partnerDisplayName + " (" + partnerGender + ")."
                        );
                    }
                }
                // 2. Female-only Category Doubles (e.g. Women Doubles, Girls Doubles)
                else if ("FEMALE".equals(catGender)) {
                    if (!"FEMALE".equals(primaryGender) || !"FEMALE".equals(partnerGender)) {
                        throw new InvalidInputException(
                                category.getName() + " requires both players to be Female. Selected: " +
                                pName + " (" + primaryGender + ") and " + partnerDisplayName + " (" + partnerGender + ")."
                        );
                    }
                }
                // 3. Mixed Doubles (1 Male + 1 Female mandatory when configured)
                else if ("MIXED".equals(catGender) || matchFormat == SportsEvent.MatchFormat.MIXED_DOUBLES) {
                    boolean isMandatoryMixed = event.getMandatoryMixedDoubles() == null || event.getMandatoryMixedDoubles();
                    if (isMandatoryMixed) {
                        boolean isValidMixed = ("MALE".equals(primaryGender) && "FEMALE".equals(partnerGender))
                                || ("FEMALE".equals(primaryGender) && "MALE".equals(partnerGender));
                        if (!isValidMixed) {
                            throw new InvalidInputException(
                                    "Mixed Doubles requires one Male and one Female player. Selected: " +
                                    pName + " (" + primaryGender + ") and " + partnerDisplayName + " (" + partnerGender + ")."
                            );
                        }
                    }
                }
                // 4. Open / ALL Category (e.g. Open Doubles 15+, Junior Open Doubles)
                // Allows all combinations: Male+Male, Female+Female, Male+Female, Female+Male without restriction
            }
        }

        // Admin-approval toggle: when the event requires vetting, the entry lands
        // PENDING and an organiser must confirm it; otherwise it auto-confirms.
        boolean approvalRequired = event.getAdminApprovalRequired() == null || event.getAdminApprovalRequired();
        SportsEventRegistration.RegistrationStatus initialStatus = approvalRequired
                ? SportsEventRegistration.RegistrationStatus.PENDING
                : SportsEventRegistration.RegistrationStatus.CONFIRMED;

        boolean isSameHouseholdFamilyMember = partnerFamilyMember != null
                && partnerFamilyMember.getUser() != null
                && partnerFamilyMember.getUser().getId().equals(userId);

        SportsEventRegistration.PartnerConfirmationStatus initialPartnerStatus = null;
        LocalDateTime partnerConfirmedAt = null;
        if (partner != null) {
            if (isSameHouseholdFamilyMember) {
                initialPartnerStatus = SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED;
                partnerConfirmedAt = LocalDateTime.now();
            } else {
                initialPartnerStatus = SportsEventRegistration.PartnerConfirmationStatus.PENDING;
            }
        }

        SportsEventRegistration reg = SportsEventRegistration.builder()
                .event(event)
                .community(event.getCommunity())
                .user(user)
                .familyMember(familyMember)
                .category(category)
                .matchType(matchFormat)
                .eventFormat(selectedFormat)
                .partner(partner)
                .partnerFamilyMember(partnerFamilyMember)
                .lookingForPartner(Boolean.TRUE.equals(req.getLookingForPartner())
                        && (matchFormat == SportsEvent.MatchFormat.DOUBLES || matchFormat == SportsEvent.MatchFormat.MIXED_DOUBLES)
                        && partner == null && partnerFamilyMember == null)
                .partnerConfirmationStatus(initialPartnerStatus)
                .partnerConfirmedAt(partnerConfirmedAt)
                .status(initialStatus)
                .playerName(pName)
                .email(email)
                .relation(relation != null ? relation : req.getRelation())
                .flatNumber(flat)
                .age(age)
                .role(req.getRole())
                .cricheroesUrl(req.getCricHeroesUrl())
                .registeredAt(LocalDateTime.now())
                .build();

        SportsEventRegistration saved = regRepo.save(reg);

        if (!approvalRequired) {
            handleConfirmationSideEffects(saved);
        }

        // Email the right stage: "we received your entry" (pending) vs. "you're confirmed".
        registrationEmailService.send(saved, approvalRequired
                ? RegistrationEmailService.Stage.RECEIVED
                : RegistrationEmailService.Stage.CONFIRMED);

        if (partner != null && !isSameHouseholdFamilyMember) {
            try {
                String body = buildPartnerInvitationBody(
                        user, familyMember, pName, partner, partnerFamilyMember, event, category
                );
                String primaryDisplayName = (familyMember != null ? familyMember.getName() : pName);
                String primaryRel = (familyMember != null && familyMember.getRelation() != null ? familyMember.getRelation() : "Self");
                String partnerNameJson = (partnerFamilyMember != null ? partnerFamilyMember.getName() : partner.getFullName());
                Long primaryFamId = familyMember != null ? familyMember.getId() : null;
                Long partnerFamId = partnerFamilyMember != null ? partnerFamilyMember.getId() : null;
                String partnerRelJson = partnerFamilyMember != null && partnerFamilyMember.getRelation() != null ? partnerFamilyMember.getRelation() : "Self";

                String metadata = String.format(
                        "{\"registrationId\":%d,\"eventId\":%d,\"partnerConfirmationStatus\":\"PENDING\",\"primaryPlayer\":\"%s\",\"primaryPlayerRelation\":\"%s\",\"primaryFamilyMemberId\":%s,\"partnerPlayer\":\"%s\",\"partnerPlayerRelation\":\"%s\",\"partnerFamilyMemberId\":%s,\"partnerUserId\":%d,\"submittingUser\":\"%s\"}",
                        saved.getId(), event.getId(),
                        primaryDisplayName.replace("\"", "\\\""),
                        primaryRel.replace("\"", "\\\""),
                        primaryFamId != null ? primaryFamId.toString() : "null",
                        partnerNameJson.replace("\"", "\\\""),
                        partnerRelJson.replace("\"", "\\\""),
                        partnerFamId != null ? partnerFamId.toString() : "null",
                        partner.getId(),
                        user.getFullName().replace("\"", "\\\"")
                );

                notificationService.createNotification(
                        partner.getId(),
                        NotificationType.PARTNER_SELECTED,
                        NotificationCategory.SPORTS,
                        "Doubles Partner Invitation — " + event.getName(),
                        body,
                        "/sports?tab=my-sports&confirmPartner=" + saved.getId(),
                        ReferenceType.SPORTS_EVENT,
                        event.getId(),
                        NotificationPriority.HIGH,
                        metadata,
                        event.getCommunity() != null ? event.getCommunity().getId() : null
                );
            } catch (Exception e) {
                log.warn("Failed to dispatch partner notification for registration {}", saved.getId(), e);
            }
        }

        auditService.record(
            AuditAction.PLAYER_REGISTERED,
            AuditModule.SPORTS,
            "SportsEventRegistration",
            String.valueOf(saved.getId()),
            null,
            "eventId=" + event.getId() + ", player=" + saved.getPlayerName() + ", status=" + saved.getStatus()
        );
        invalidateSportsCaches();

        return saved;
    }

    private String buildPartnerInvitationBody(
            AppUser user,
            com.manacommunity.api.user.model.FamilyMember familyMember,
            String pName,
            AppUser partner,
            com.manacommunity.api.user.model.FamilyMember partnerFamilyMember,
            SportsEvent event,
            SportsPlayerCategory category
    ) {
        String dates = "TBA";
        if (event.getEventDateStart() != null) {
            java.time.format.DateTimeFormatter dtf = java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Locale.ENGLISH);
            String startStr = event.getEventDateStart().format(dtf);
            if (event.getEventDateEnd() != null && !event.getEventDateEnd().equals(event.getEventDateStart())) {
                dates = startStr + " to " + event.getEventDateEnd().format(dtf);
            } else {
                dates = startStr;
            }
        }
        String catName = category != null && category.getName() != null && !category.getName().isBlank()
                ? " (" + category.getName() + ")" : "";
        String eventLabel = event.getName() + catName;

        String inviterName = user != null ? user.getFullName() : "A resident";
        String flatLabel = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                user != null ? user.getBlock() : null,
                user != null ? user.getFlatNo() : null);
        String flatInfo = flatLabel != null && !flatLabel.isBlank() ? " (" + flatLabel + ")" : "";

        boolean primaryIsFamily = familyMember != null;
        String primaryRel = familyMember != null && familyMember.getRelation() != null
                ? familyMember.getRelation() : "Family Member";
        String primDisplayName = familyMember != null
                ? familyMember.getName()
                : (pName != null && !pName.isBlank() ? pName : inviterName);

        boolean partnerIsFamily = partnerFamilyMember != null;
        String partnerRel = partnerFamilyMember != null && partnerFamilyMember.getRelation() != null
                ? partnerFamilyMember.getRelation() : "Family Member";
        String partnerDisplayName = partnerFamilyMember != null ? partnerFamilyMember.getName() : "you";

        if (primaryIsFamily && partnerIsFamily) {
            return inviterName + flatInfo + " invited your " + partnerRel.toLowerCase() + " " + partnerDisplayName + " (" + partnerRel + ") to team up with their "
                    + primaryRel.toLowerCase() + " " + primDisplayName + " (" + primaryRel + ") as doubles partner for " + eventLabel
                    + ". Dates: " + dates + ". Please confirm participation.";
        } else if (primaryIsFamily) {
            return inviterName + flatInfo + " invited you to team up with their " + primaryRel.toLowerCase() + " " + primDisplayName + " (" + primaryRel + ") as doubles partner for "
                    + eventLabel + ". Dates: " + dates + ". Please confirm your participation.";
        } else if (partnerIsFamily) {
            return inviterName + flatInfo + " invited your " + partnerRel.toLowerCase() + " " + partnerDisplayName + " (" + partnerRel + ") to team up with "
                    + inviterName + " as doubles partner for " + eventLabel
                    + ". Dates: " + dates + ". Please confirm participation.";
        } else {
            return inviterName + flatInfo + " invited you to team up as doubles partners for " + eventLabel
                    + ". Dates: " + dates + ". Please confirm your participation.";
        }
    }

    @Override
    @Transactional
    public List<SportsEventRegistration> registerTeam(TeamRegistrationRequest teamReq, Long captainUserId) {
        return registerTeam(teamReq, captainUserId, false);
    }

    @Override
    @Transactional
    public List<SportsEventRegistration> registerTeam(TeamRegistrationRequest teamReq, Long captainUserId, boolean admin) {
        Long captainId = teamReq.getCaptainUserId() != null ? teamReq.getCaptainUserId() : (admin ? null : captainUserId);
        if (!admin && !teamReq.getMemberUserIds().contains(captainUserId)) {
            teamReq.getMemberUserIds().add(0, captainUserId);
        } else if (captainId != null && !teamReq.getMemberUserIds().contains(captainId)) {
            teamReq.getMemberUserIds().add(0, captainId);
        }
        List<SportsEventRegistration> results = new java.util.ArrayList<>();
        for (Long memberId : teamReq.getMemberUserIds()) {
            RegistrationRequest req = new RegistrationRequest();
            req.setEventId(teamReq.getEventId());
            req.setCategoryId(teamReq.getCategoryId());
            SportsEventRegistration reg = registerUser(req, memberId, admin);
            reg.setProposedTeamName(teamReq.getTeamName());
            reg.setTeamLogoUrl(teamReq.getLogoUrl());
            reg.setTeamLogoEmoji(teamReq.getLogoEmoji());
            if (memberId.equals(captainId)) {
                reg.setCaptainNomination(true);
            }
            regRepo.save(reg);
            results.add(reg);
        }
        if (chatService != null && teamReq.getTeamName() != null && !teamReq.getTeamName().isBlank() && !results.isEmpty()) {
            try {
                java.util.List<Long> memberUserIds = results.stream()
                        .map(SportsEventRegistration::getUser)
                        .filter(java.util.Objects::nonNull)
                        .map(AppUser::getId)
                        .filter(java.util.Objects::nonNull)
                        .distinct()
                        .toList();
                AppUser primary = results.stream()
                        .map(SportsEventRegistration::getUser)
                        .filter(java.util.Objects::nonNull)
                        .filter(u -> captainId == null || captainId.equals(u.getId()))
                        .findFirst()
                        .orElseGet(() -> results.stream()
                                .map(SportsEventRegistration::getUser)
                                .filter(java.util.Objects::nonNull)
                                .findFirst()
                                .orElse(null));
                Community comm = results.get(0).getCommunity() != null
                        ? results.get(0).getCommunity()
                        : (results.get(0).getEvent() != null ? results.get(0).getEvent().getCommunity() : null);
                if (primary != null) {
                    chatService.ensureGroupForCommunity(comm, primary, teamReq.getTeamName(), memberUserIds);
                }
            } catch (Exception e) {
                log.warn("Failed to create squad group chat for registered team '{}'", teamReq.getTeamName(), e);
            }
        }
        return results;
    }

    private static List<SportsEvent.MatchFormat> parseMatchFormats(String csv) {
        if (csv == null || csv.isBlank()) return new java.util.ArrayList<>();
        String cleaned = csv.replace("[", "").replace("]", "").replace("\"", "").replace("'", "");
        return java.util.Arrays.stream(cleaned.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> {
                    try {
                        return SportsEvent.MatchFormat.valueOf(s.toUpperCase().replace(" ", "_"));
                    } catch (IllegalArgumentException ex) {
                        return null;
                    }
                })
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toList());
    }

    /** Null-safe, case-insensitive, trimmed equality (treats null and blank as equal). */
    private static boolean normEq(String a, String b) {
        return java.util.Objects.equals(
                a == null ? "" : a.trim().toLowerCase(),
                b == null ? "" : b.trim().toLowerCase());
    }

    @Override
    @Transactional
    public void withdraw(Long registrationId, Long userId, boolean admin, String reason) {
        SportsEventRegistration reg = regRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEventRegistration", registrationId));

        boolean isOwner = (reg.getUser() != null && reg.getUser().getId().equals(userId))
                || (reg.getFamilyMember() != null && reg.getFamilyMember().getUser() != null && reg.getFamilyMember().getUser().getId().equals(userId));
        boolean isPartner = (reg.getPartner() != null && reg.getPartner().getId().equals(userId))
                || (reg.getPartnerFamilyMember() != null && reg.getPartnerFamilyMember().getUser() != null && reg.getPartnerFamilyMember().getUser().getId().equals(userId));

        if (!isOwner && !isPartner && !admin)
            throw new UnauthorizedActionException("You can only withdraw your own registration.");

        if (reg.getStatus() == SportsEventRegistration.RegistrationStatus.WITHDRAWN
                || reg.getStatus() == SportsEventRegistration.RegistrationStatus.REJECTED) {
            throw new InvalidInputException("This registration is already " + reg.getStatus().name().toLowerCase() + ".");
        }

        SportsEvent event = reg.getEvent();

        // Cutoff: participants cannot unregister once registration is closed or the event has started (admins can).
        if (!admin && event != null) {
            SportsTournament tourney = event.getTournament();
            if (event.getStatus() == SportsEventStatus.LIVE || event.getStatus() == SportsEventStatus.COMPLETED
                    || (tourney != null && (tourney.getRegistrationStatus() == SportsEventStatus.LIVE
                            || tourney.getRegistrationStatus() == SportsEventStatus.COMPLETED))) {
                throw new InvalidInputException("This event has already started. Please contact the organizers to withdraw.");
            }

            LocalDate regEnd = event.getRegistrationDateEnd() != null ? event.getRegistrationDateEnd()
                    : (tourney != null ? tourney.getRegistrationDateEnd() : null);
            boolean isRegOpen = Boolean.TRUE.equals(event.getActive())
                    && event.getStatus() == SportsEventStatus.REGISTRATION_OPEN
                    && (tourney == null || tourney.getRegistrationStatus() == null || tourney.getRegistrationStatus() == SportsEventStatus.REGISTRATION_OPEN)
                    && (regEnd == null || !regEnd.isBefore(LocalDate.now()));

            if (!isRegOpen) {
                if (Boolean.FALSE.equals(event.getActive())
                        || event.getStatus() == SportsEventStatus.REGISTRATION_CLOSED
                        || (tourney != null && tourney.getRegistrationStatus() == SportsEventStatus.REGISTRATION_CLOSED)
                        || (regEnd != null && regEnd.isBefore(LocalDate.now()))) {
                    throw new InvalidInputException("Registration is closed for this event. Please contact the organizers to withdraw.");
                }
                LocalDate start = event.getEventDateStart() != null ? event.getEventDateStart()
                        : (tourney != null ? tourney.getEventDateStart() : null);
                if (start != null && !LocalDate.now().isBefore(start)) {
                    throw new InvalidInputException("This event has already started. Please contact the organizers to withdraw.");
                }
            }
        }

        // Partner withdrawal: partner dissolves their participation; primary registrant stays registered
        if (isPartner && !isOwner) {
            AppUser partnerUser = reg.getPartner();
            com.manacommunity.api.user.model.FamilyMember partnerFam = reg.getPartnerFamilyMember();
            String partnerName = partnerFam != null ? partnerFam.getName() : (partnerUser != null ? partnerUser.getFullName() : "Your partner");

            reg.setPartner(null);
            reg.setPartnerFamilyMember(null);
            reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.DECLINED);
            reg.setPartnerDeclineReason(reason != null && !reason.isBlank() ? reason : "Partner withdrew from doubles team");
            regRepo.save(reg);

            if (reg.getUser() != null) {
                try {
                    String eventName = event != null ? event.getName() : "the event";
                    Long eventId = event != null ? event.getId() : null;
                    com.manacommunity.api.user.model.FamilyMember primFam = reg.getFamilyMember();
                    boolean primIsFamily = primFam != null;
                    String primName = primFam != null ? primFam.getName() : (reg.getPlayerName() != null ? reg.getPlayerName() : reg.getUser().getFullName());
                    String primRel = primFam != null && primFam.getRelation() != null ? primFam.getRelation() : reg.getRelation();
                    String partnerFlatLabel = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                            partnerUser != null ? partnerUser.getBlock() : null,
                            partnerUser != null ? partnerUser.getFlatNo() : null);
                    String partnerFlatInfo = partnerFlatLabel != null && !partnerFlatLabel.isBlank() ? " (" + partnerFlatLabel + ")" : "";
                    String partnerActor = (partnerFam != null && partnerUser != null)
                            ? partnerUser.getFullName() + partnerFlatInfo + "'s " + (partnerFam.getRelation() != null ? partnerFam.getRelation().toLowerCase() : "family member") + " " + partnerFam.getName()
                            : (partnerUser != null ? partnerUser.getFullName() + partnerFlatInfo : partnerName);

                    String primLabel = primIsFamily ? "your " + (primRel != null ? primRel.toLowerCase() : "family member") + " " + primName : "you";
                    String poolSubject = primIsFamily ? primName : "You";
                    String verb = primIsFamily ? "remains" : "remain";

                    String withdrawMsg = partnerActor + " has withdrawn as doubles partner for " + primLabel + " from " + eventName + ". "
                            + poolSubject + " " + verb + " in the Open Pairing Pool and you may nominate a new partner.";

                    String title = primIsFamily
                            ? "Partner Withdrew for " + primName + " — " + eventName
                            : "Partner Withdrew — " + eventName;

                    notificationService.createNotification(
                            reg.getUser().getId(), NotificationType.PARTNER_DECLINED, NotificationCategory.SPORTS,
                            title,
                            withdrawMsg,
                            "/sports?tab=my-sports", ReferenceType.SPORTS_EVENT, eventId,
                            NotificationPriority.HIGH, null,
                            event != null && event.getCommunity() != null ? event.getCommunity().getId() : null);
                } catch (Exception e) {
                    log.warn("Failed to persist partner withdrawal notification", e);
                }
            }
            return;
        }

        // Auction pool: remove still-queued entry; block if the player is already in the live/sold auction.
        if (event != null && reg.getUser() != null) {
            String targetPlayerName = reg.getPlayerName() != null && !reg.getPlayerName().isBlank()
                    ? reg.getPlayerName().trim()
                    : (reg.getUser().getFullName() != null ? reg.getUser().getFullName().trim() : "");
            auctionConfigRepo.findByEventId(event.getId()).ifPresent(config -> {
                for (SportsAuctionPlayer p : playerRepo.findByConfigId(config.getId())) {
                    if (p.getUser() == null || !p.getUser().getId().equals(reg.getUser().getId())) continue;
                    if (p.getPlayerName() != null && !targetPlayerName.isEmpty()
                            && !p.getPlayerName().trim().equalsIgnoreCase(targetPlayerName)) continue;
                    if (p.getStatus() == SportsAuctionPlayer.PlayerStatus.QUEUED
                            || p.getStatus() == SportsAuctionPlayer.PlayerStatus.PASSED) {
                        playerRepo.delete(p);
                    } else {
                        throw new InvalidInputException(
                                "This player is already part of the auction (" + p.getStatus().name().toLowerCase()
                                        + ") and cannot be withdrawn. Please contact the organizers.");
                    }
                }
            });
        }

        AppUser previousPartner = reg.getPartner();
        reg.setStatus(SportsEventRegistration.RegistrationStatus.WITHDRAWN);
        clearPartnerFields(reg);
        regRepo.save(reg);

        String eventName = event != null ? event.getName() : "the event";
        Long eventId = event != null ? event.getId() : null;
        String who = reg.getPlayerName() != null && !reg.getPlayerName().isBlank()
                ? reg.getPlayerName()
                : (reg.getUser() != null ? reg.getUser().getFullName() : "A participant");

        try {
            // Registration owner (also covers admin-initiated removal)
            if (reg.getUser() != null) {
                String msg = isOwner
                        ? "Your registration for " + eventName + " has been withdrawn"
                        : "Your registration for " + eventName + " was removed by an organizer"
                                + (reason != null && !reason.isBlank() ? ": " + reason : ".");
                notificationService.createNotification(
                        reg.getUser().getId(), NotificationType.REGISTRATION_WITHDRAWN, NotificationCategory.SPORTS,
                        "Registration Withdrawn", msg, null, ReferenceType.SPORTS_EVENT, eventId,
                        NotificationPriority.NORMAL, null, null);
            }
            // Doubles partner: let them know so they can pick a new partner
            if (previousPartner != null && previousPartner.getId() != null
                    && (reg.getUser() == null || !previousPartner.getId().equals(reg.getUser().getId()))) {
                notificationService.createNotification(
                        previousPartner.getId(), NotificationType.REGISTRATION_WITHDRAWN, NotificationCategory.SPORTS,
                        "Partner Withdrew",
                        who + " has withdrawn from " + eventName + ". You may need to nominate a new partner.",
                        null, ReferenceType.SPORTS_EVENT, eventId,
                        NotificationPriority.NORMAL, null, null);
            }
        } catch (Exception e) {
            log.warn("Failed to persist withdrawal notification", e);
        }
        invalidateSportsCaches();
    }

    @Override
    public List<SportsEventRegistration> getEventRegistrations(Long eventId) {
        return getEventRegistrations(eventId, false);
    }

    @Override
    public List<SportsEventRegistration> getEventRegistrations(Long eventId, boolean latestOnly) {
        List<SportsEventRegistration> regs = regRepo.findByEventId(eventId);
        hydrateCaptaincy(regs, eventId);
        if (!latestOnly || regs == null || regs.isEmpty()) {
            return regs;
        }

        java.util.Map<String, SportsEventRegistration> latestMap = new java.util.LinkedHashMap<>();
        for (SportsEventRegistration reg : regs) {
            String pKey = getParticipantIdentityKey(reg);
            SportsEventRegistration existing = latestMap.get(pKey);
            if (existing == null || compareRegistrationPrecedence(reg, existing) > 0) {
                latestMap.put(pKey, reg);
            }
        }
        return new java.util.ArrayList<>(latestMap.values());
    }

    @Override
    public List<SportsEventRegistration> getTournamentAllRegistrations(Long tournamentId) {
        return getTournamentAllRegistrations(tournamentId, null);
    }

    @Override
    public List<SportsEventRegistration> getTournamentAllRegistrations(Long tournamentId, Long participantUserId) {
        if (tournamentId == null) {
            return java.util.Collections.emptyList();
        }
        List<SportsEventRegistration> regs = participantUserId != null
                ? regRepo.findActiveByTournamentOrEventIdAndParticipantUserId(tournamentId, participantUserId)
                : regRepo.findActiveByTournamentOrEventId(tournamentId);
        if (regs == null || regs.isEmpty()) {
            List<SportsEvent> events = eventRepo.findByTournamentId(tournamentId);
            if (events != null && !events.isEmpty()) {
                List<Long> eventIds = events.stream().map(SportsEvent::getId).filter(java.util.Objects::nonNull).toList();
                if (!eventIds.isEmpty()) {
                    regs = participantUserId != null
                            ? regRepo.findActiveByEventIdInAndParticipantUserId(eventIds, participantUserId)
                            : regRepo.findActiveByEventIdIn(eventIds);
                }
            }
        }
        hydrateCaptaincyBatch(regs);
        return regs != null ? regs : java.util.Collections.emptyList();
    }

    @Override
    public List<SportsEventRegistration> getRegistrationsForEventIds(List<Long> eventIds) {
        return getRegistrationsForEventIds(eventIds, null);
    }

    @Override
    public List<SportsEventRegistration> getRegistrationsForEventIds(List<Long> eventIds, Long participantUserId) {
        if (eventIds == null || eventIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        List<Long> validIds = eventIds.stream().filter(java.util.Objects::nonNull).toList();
        if (validIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        List<SportsEventRegistration> regs = participantUserId != null
                ? regRepo.findActiveByEventIdInAndParticipantUserId(validIds, participantUserId)
                : regRepo.findActiveByEventIdIn(validIds);
        hydrateCaptaincyBatch(regs);
        return regs != null ? regs : java.util.Collections.emptyList();
    }

    private void hydrateCaptaincyBatch(List<SportsEventRegistration> regs) {
        if (regs == null || regs.isEmpty()) {
            return;
        }
        java.util.Map<Long, List<SportsEventRegistration>> byEvent = regs.stream()
                .filter(r -> r.getEvent() != null && r.getEvent().getId() != null)
                .collect(java.util.stream.Collectors.groupingBy(r -> r.getEvent().getId()));
        byEvent.forEach((eventId, eventRegs) -> hydrateCaptaincy(eventRegs, eventId));
    }

    @Override
    public List<SportsEventRegistration> getRegistrationHistory(Long eventId, Long registrationId) {
        SportsEventRegistration target = regRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEventRegistration", registrationId));

        List<SportsEventRegistration> allEventRegs = regRepo.findByEventId(eventId);
        String targetKey = getParticipantIdentityKey(target);

        List<SportsEventRegistration> history = allEventRegs.stream()
                .filter(r -> !r.getId().equals(registrationId))
                .filter(r -> getParticipantIdentityKey(r).equals(targetKey))
                .sorted((a, b) -> {
                    java.time.LocalDateTime ta = a.getRegisteredAt() != null ? a.getRegisteredAt() : java.time.LocalDateTime.MIN;
                    java.time.LocalDateTime tb = b.getRegisteredAt() != null ? b.getRegisteredAt() : java.time.LocalDateTime.MIN;
                    int cmp = tb.compareTo(ta);
                    if (cmp != 0) return cmp;
                    return Long.compare(b.getId() != null ? b.getId() : 0, a.getId() != null ? a.getId() : 0);
                })
                .toList();
        hydrateCaptaincy(history, eventId);
        return history;
    }

    private static String getParticipantIdentityKey(SportsEventRegistration reg) {
        String pName = reg.getPlayerName() != null ? reg.getPlayerName().trim().toLowerCase() : "";
        String rel = reg.getRelation() != null ? reg.getRelation().trim().toLowerCase() : "";
        String flat = reg.getFlatNumber() != null ? reg.getFlatNumber().trim().toLowerCase() : "";

        if (reg.getUser() != null && reg.getUser().getId() != null) {
            String sub = !pName.isEmpty() ? pName : (!rel.isEmpty() ? rel : "self");
            return "u_" + reg.getUser().getId() + "_" + sub;
        }
        if (!flat.isEmpty() && !pName.isEmpty()) {
            return "f_" + flat + "_" + pName;
        }
        return !pName.isEmpty() ? "n_" + pName : "id_" + reg.getId();
    }

    private static int compareRegistrationPrecedence(SportsEventRegistration a, SportsEventRegistration b) {
        int wa = getStatusWeight(a.getStatus());
        int wb = getStatusWeight(b.getStatus());
        if (wa != wb) {
            return Integer.compare(wa, wb);
        }
        java.time.LocalDateTime ta = a.getRegisteredAt() != null ? a.getRegisteredAt() : java.time.LocalDateTime.MIN;
        java.time.LocalDateTime tb = b.getRegisteredAt() != null ? b.getRegisteredAt() : java.time.LocalDateTime.MIN;
        int timeCmp = ta.compareTo(tb);
        if (timeCmp != 0) {
            return timeCmp;
        }
        return Long.compare(a.getId() != null ? a.getId() : 0, b.getId() != null ? b.getId() : 0);
    }

    private static int getStatusWeight(SportsEventRegistration.RegistrationStatus status) {
        if (status == null) return -1;
        return switch (status) {
            case CONFIRMED -> 4;
            case REGISTERED -> 3;
            case PENDING -> 2;
            case WITHDRAWN -> 1;
            case REJECTED -> 0;
        };
    }


    @Override
    public List<SportsEventRegistration> getUserRegistrations(Long userId) {
        List<SportsEventRegistration> regs = new ArrayList<>(regRepo.findByUserId(userId));
        List<SportsEventRegistration> partnerRegs = regRepo.findPartnerInvitationsForUser(
                userId, SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED);
        for (SportsEventRegistration pr : partnerRegs) {
            if (regs.stream().noneMatch(r -> r.getId().equals(pr.getId()))) {
                regs.add(pr);
            }
        }
        // Hydrate each registration with its event's captaincy info
        for (SportsEventRegistration reg : regs) {
            if (reg.getEvent() != null && reg.getEvent().getId() != null) {
                hydrateCaptaincy(List.of(reg), reg.getEvent().getId());
            }
        }
        return regs;
    }

    @Override
    @Transactional
    public SportsEventRegistration confirmRegistration(Long registrationId) {
        SportsEventRegistration reg = regRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEventRegistration", registrationId));
        reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
        reg.setReviewedAt(LocalDateTime.now());
        SportsEventRegistration saved = regRepo.save(reg);

        handleConfirmationSideEffects(saved);

        // Registration process — the entry is now CONFIRMED.
        registrationEmailService.send(saved, RegistrationEmailService.Stage.CONFIRMED);

        auditService.record(
            AuditAction.REGISTRATION_APPROVED,
            AuditModule.SPORTS,
            "SportsEventRegistration",
            String.valueOf(saved.getId()),
            "status=PENDING",
            "status=CONFIRMED"
        );
        invalidateSportsCaches();

        return saved;
    }

    private void handleConfirmationSideEffects(SportsEventRegistration saved) {
        auctionConfigRepo.findByEventId(saved.getEvent().getId()).ifPresent(config -> {
            String resolvedPlayerName = saved.getPlayerName() != null && !saved.getPlayerName().isBlank()
                    ? saved.getPlayerName().trim()
                    : (saved.getUser() != null && saved.getUser().getFullName() != null ? saved.getUser().getFullName().trim() : "");
            if (com.manacommunity.api.sports.util.AuctionCaptains.isCaptainRegistration(saved)) {
                return;
            }
            List<SportsAuctionTeam> teams = auctionTeamRepo.findByConfigIdOrderByTeamName(config.getId());
            if (com.manacommunity.api.sports.util.AuctionCaptains.isCaptainEntry(saved.getUser(), resolvedPlayerName, teams)) {
                return;
            }
            boolean exists = playerRepo.findByConfigId(config.getId()).stream()
                    .anyMatch(p -> p.getUser() != null && saved.getUser() != null
                            && p.getUser().getId().equals(saved.getUser().getId())
                            && (resolvedPlayerName.isEmpty() || p.getPlayerName() == null || p.getPlayerName().trim().equalsIgnoreCase(resolvedPlayerName)));
            if (!exists) {
                List<String> configCategories = AuctionPlayerDefaults.isCricket(config) ? List.of()
                        : auctionConfigCategoryRepo.findByConfigId(config.getId()).stream()
                                .map(com.manacommunity.api.sports.model.SportsAuctionConfigCategory::getCategoryName)
                                .toList();
                String cat = AuctionPlayerDefaults.category(config, saved.getRole(), configCategories);

                long count = playerRepo.countByConfigId(config.getId());
                SportsAuctionPlayer player = SportsAuctionPlayer.builder()
                        .config(config)
                        .community(config.getCommunity() != null ? config.getCommunity() : (saved.getEvent() != null ? saved.getEvent().getCommunity() : null))
                        .user(saved.getUser())
                        .playerName(!resolvedPlayerName.isEmpty() ? resolvedPlayerName : "Player")
                        .category(cat)
                        .playerRole(AuctionPlayerDefaults.role(config, saved.getRole()))
                        .age(saved.getAge() != null ? saved.getAge() : 30)
                        .basePrice(config.getBasePrice() != null ? config.getBasePrice() : 1000)
                        .cricheroesUrl(saved.getCricheroesUrl())
                        .cricheroesId(saved.getCricheroesId())
                        .verifiedAt(saved.getVerifiedAt())
                        .rating(saved.getUser() != null && saved.getEvent() != null && saved.getEvent().getSport() != null && saved.getEvent().getCommunity() != null
                                ? rankingRepo.findByUserIdAndSportIdAndCommunityId(
                                        saved.getUser().getId(),
                                        saved.getEvent().getSport().getId(),
                                        saved.getEvent().getCommunity().getId())
                                        .map(r -> r.getRating()).orElse(null)
                                : null)
                        .statsJson("{}")
                        .queueOrder((int) count + 1)
                        .status(SportsAuctionPlayer.PlayerStatus.QUEUED)
                        .uploadedAt(LocalDateTime.now())
                        .build();
                playerRepo.save(player);
            }
        });

        hydrateCaptaincy(List.of(saved), saved.getEvent().getId());
    }

    @Override
    @Transactional
    public SportsEventRegistration rejectRegistration(Long registrationId, String reason) {
        SportsEventRegistration reg = regRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEventRegistration", registrationId));
        reg.setStatus(SportsEventRegistration.RegistrationStatus.REJECTED);
        reg.setRejectReason(reason);
        reg.setReviewedAt(LocalDateTime.now());
        clearPartnerFields(reg);
        SportsEventRegistration saved = regRepo.save(reg);

        // Registration process — the entry was not approved (optional reason).
        registrationEmailService.send(saved, RegistrationEmailService.Stage.REJECTED, reason);

        auditService.record(
            AuditAction.REGISTRATION_REJECTED,
            AuditModule.SPORTS,
            "SportsEventRegistration",
            String.valueOf(saved.getId()),
            "status=PENDING",
            "status=REJECTED, reason=" + reason
        );
        invalidateSportsCaches();

        return saved;
    }

    private SportsAuctionConfig getOrCreateAuctionConfig(SportsEvent event, AppUser user) {
        if (event == null || event.getId() == null) {
            throw new ResourceNotFoundException("SportsEvent", 0L);
        }
        return auctionConfigRepo.findByEventId(event.getId())
                .orElseGet(() -> {
                    log.info("Auto-provisioning default SportsAuctionConfig for event id={}", event.getId());
                    String baseSeason = (event.getName() != null && !event.getName().isBlank())
                            ? event.getName().trim()
                            : ("Season " + event.getId());
                    SportsMeta sport = event.getSport();
                    if (sport == null) {
                        sport = sportMetaRepo.findAll().stream().findFirst().orElse(null);
                    }
                    Long sportId = sport != null ? sport.getId() : 1L;
                    // Marked distinctly from a season name an admin would pick themselves, so this
                    // placeholder never collides with createConfig()'s existsBySportIdAndSeasonName
                    // check when the admin later does the real "Setup Auction" for this event.
                    String seasonName = baseSeason + " (Auto-created, pending setup)";
                    if (auctionConfigRepo.existsBySportIdAndSeasonName(sportId, seasonName)) {
                        seasonName = seasonName + " #" + event.getId();
                    }

                    // Reflect the event's actual confirmed registrations instead of a guessed
                    // placeholder, so the dashboard doesn't show a made-up player count.
                    long confirmedCount = regRepo.countByEventIdAndStatus(event.getId(),
                            com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED);
                    int totalPlayers = confirmedCount > 0 ? (int) confirmedCount : 80;

                    SportsAuctionConfig newConfig = SportsAuctionConfig.builder()
                            .sport(sport)
                            .event(event)
                            .community(event.getCommunity())
                            .seasonName(seasonName)
                            .auctionFormat(SportsAuctionConfig.AuctionFormat.OPEN_AUCTION)
                            .totalTeams(8)
                            .totalPlayers(totalPlayers)
                            .budgetPerTeam(100000L)
                            .basePrice(1000)
                            .bidIncrementDefault(500)
                            .bidIncrementThreshold(10000L)
                            .bidIncrementAbove(1000)
                            .bidTimerSeconds(30)
                            .rtmEnabled(false)
                            .unsoldRule(SportsAuctionConfig.UnsoldRule.ROTATION_AUCTION)
                            .status(SportsAuctionConfig.AuctionStatus.DRAFT)
                            .createdBy(user)
                            .build();

                    SportsAuctionConfig savedConfig = auctionConfigRepo.save(newConfig);
                    String sportName = sport != null ? sport.getName() : null;
                    defaultCategoriesForSport(sportName).forEach(cat ->
                            auctionConfigCategoryRepo.save(new com.manacommunity.api.sports.model.SportsAuctionConfigCategory(savedConfig, cat)));
                    AuctionPlayerDefaults.syncMissingConfirmedRegistrations(
                            savedConfig, regRepo, playerRepo, auctionConfigCategoryRepo, auctionTeamRepo);
                    return savedConfig;
                });
    }

    /** Mirrors AuctionConfigModal.tsx's DEFAULT_CATEGORY_PRESETS so an auto-provisioned
     *  config (see getOrCreateAuctionConfig above) isn't left with an empty category list. */
    private static List<String> defaultCategoriesForSport(String sportName) {
        String key = sportName == null ? "" : sportName.toLowerCase().trim();
        if (key.contains("cricket")) return List.of("Batsmen", "Bowlers", "All-rounders", "Wicket-Keepers");
        if (key.contains("badminton")) return List.of("Men's Singles", "Women's Singles", "Men's Doubles", "Mixed Doubles");
        if (key.contains("football")) return List.of("Forwards", "Midfielders", "Defenders", "Goalkeepers");
        if (key.contains("volleyball")) return List.of("Attackers / Spikers", "Setters", "Blockers", "Liberos");
        return List.of("General");
    }

    @Override
    @Transactional
    public SportsEventRegistration nominateCaptain(Long registrationId, boolean nominate, String teamName) {
        return nominateCaptain(registrationId, null, true, nominate, teamName);
    }

    @Override
    @Transactional
    public SportsEventRegistration nominateCaptain(Long registrationId, Long requestingUserId, boolean isAdmin, boolean nominate, String teamName) {
        SportsEventRegistration reg = regRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration", registrationId));

        if (!isAdmin && requestingUserId != null) {
            boolean isOwner = (reg.getUser() != null && reg.getUser().getId().equals(requestingUserId))
                    || (reg.getFamilyMember() != null && reg.getFamilyMember().getUser() != null && reg.getFamilyMember().getUser().getId().equals(requestingUserId));
            if (!isOwner) {
                throw new UnauthorizedActionException("You can only nominate a captain for your own registration.");
            }
        }

        if (!isAdmin && nominate) {
            if (reg.getEvent() != null && !Boolean.TRUE.equals(reg.getEvent().getCaptainNominationOpen())) {
                throw new InvalidInputException("Captain nominations are currently closed for this event.");
            }
        }
        
        SportsAuctionConfig config = getOrCreateAuctionConfig(reg.getEvent(), reg.getUser());

        String resolvedCaptainName = reg.getPlayerName() != null && !reg.getPlayerName().isBlank()
                ? reg.getPlayerName().trim()
                : (reg.getUser() != null && reg.getUser().getFullName() != null ? reg.getUser().getFullName().trim() : "Captain");

        SportsAuctionTeam team = auctionTeamRepo.findByConfigIdAndOwnerUserId(config.getId(), reg.getUser().getId())
                .orElseGet(() -> SportsAuctionTeam.builder()
                        .config(config)
                        .community(config.getCommunity() != null ? config.getCommunity() : (reg.getEvent() != null ? reg.getEvent().getCommunity() : null))
                        .event(reg.getEvent())
                        .ownerUser(reg.getUser())
                        .captainUser(reg.getUser())
                        .ownerName(resolvedCaptainName)
                        .eventId(reg.getEvent().getId())
                        .totalBudget(config.getBudgetPerTeam())
                        .remainingBudget(config.getBudgetPerTeam())
                        .spent(0L)
                        .build());

        team.setCaptainNomination(nominate);
        team.setOwnerName(resolvedCaptainName);
        if (nominate && teamName != null && !teamName.isBlank()) {
            team.setTeamName(teamName);
        } else if (team.getTeamName() == null) {
            team.setTeamName(resolvedCaptainName + "'s Team");
        }
        
        SportsAuctionTeam savedTeam = auctionTeamRepo.save(team);

        reg.setCaptainNomination(nominate);
        if (nominate && teamName != null && !teamName.isBlank()) {
            reg.setProposedTeamName(teamName);
        }
        regRepo.save(reg);
        if (nominate) {
            AuctionPlayerDefaults.withdrawTeamCaptainFromPool(config, savedTeam, playerRepo);
        }

        hydrateCaptaincy(List.of(reg), reg.getEvent().getId());

        auditService.record(
            AuditAction.CAPTAIN_NOMINATED,
            AuditModule.SPORTS,
            "SportsAuctionTeam",
            String.valueOf(savedTeam.getId()),
            null,
            "teamName=" + savedTeam.getTeamName() + ", nominated=" + nominate
        );

        return reg;
    }

    @Override
    @Transactional
    public SportsEventRegistration confirmCaptain(Long registrationId, boolean confirm) {
        SportsEventRegistration reg = regRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration", registrationId));
        
        SportsAuctionConfig config = getOrCreateAuctionConfig(reg.getEvent(), reg.getUser());

        String resolvedCaptainName = reg.getPlayerName() != null && !reg.getPlayerName().isBlank()
                ? reg.getPlayerName().trim()
                : (reg.getUser() != null && reg.getUser().getFullName() != null ? reg.getUser().getFullName().trim() : "Captain");

        SportsAuctionTeam team = auctionTeamRepo.findByConfigIdAndOwnerUserId(config.getId(), reg.getUser().getId())
                .orElseGet(() -> SportsAuctionTeam.builder()
                        .config(config)
                        .community(config.getCommunity() != null ? config.getCommunity() : (reg.getEvent() != null ? reg.getEvent().getCommunity() : null))
                        .event(reg.getEvent())
                        .ownerUser(reg.getUser())
                        .captainUser(reg.getUser())
                        .ownerName(resolvedCaptainName)
                        .teamName(reg.getProposedTeamName() != null && !reg.getProposedTeamName().isBlank()
                                ? reg.getProposedTeamName()
                                : resolvedCaptainName + "'s Team")
                        .eventId(reg.getEvent().getId())
                        .totalBudget(config.getBudgetPerTeam())
                        .remainingBudget(config.getBudgetPerTeam())
                        .spent(0L)
                        .captainNomination(true)
                        .build());

        team.setCaptainNomination(true);
        team.setCaptainConfirmation(confirm);
        team.setOwnerName(resolvedCaptainName);
        SportsAuctionTeam savedTeam = auctionTeamRepo.save(team);

        reg.setCaptainNomination(true);
        reg.setCaptainConfirmation(confirm);
        if (team.getTeamName() != null && !team.getTeamName().isBlank()) {
            reg.setProposedTeamName(team.getTeamName());
        }
        regRepo.save(reg);
        if (confirm) {
            AuctionPlayerDefaults.withdrawTeamCaptainFromPool(config, savedTeam, playerRepo);
        }
        
        hydrateCaptaincy(List.of(reg), reg.getEvent().getId());

        auditService.record(
            AuditAction.CAPTAIN_CONFIRMED,
            AuditModule.SPORTS,
            "SportsAuctionTeam",
            String.valueOf(savedTeam.getId()),
            "confirmed=" + !confirm,
            "confirmed=" + confirm
        );

        return reg;
    }

    @Override
    @Transactional
    public SportsEventRegistration respondToPartnerInvitation(Long registrationId, Long partnerUserId, boolean accept, String declineReason) {
        SportsEventRegistration reg = regRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEventRegistration", registrationId));

        boolean isDesignatedPartner = (reg.getPartner() != null && reg.getPartner().getId().equals(partnerUserId))
                || (reg.getPartnerFamilyMember() != null && reg.getPartnerFamilyMember().getUser() != null && reg.getPartnerFamilyMember().getUser().getId().equals(partnerUserId));

        if (!isDesignatedPartner) {
            throw new UnauthorizedActionException("You are not the designated partner for this registration.");
        }

        if (reg.getStatus() == SportsEventRegistration.RegistrationStatus.WITHDRAWN ||
                reg.getStatus() == SportsEventRegistration.RegistrationStatus.REJECTED) {
            throw new InvalidInputException("Cannot respond to a " + reg.getStatus() + " registration.");
        }

        if (reg.getPartnerConfirmationStatus() != SportsEventRegistration.PartnerConfirmationStatus.PENDING) {
            throw new InvalidInputException("Partner invitation has already been " + reg.getPartnerConfirmationStatus() + ".");
        }

        if (accept && reg.getEvent() != null) {
            SportsEvent event = reg.getEvent();
            SportsTournament tourney = event.getTournament();

            boolean isClosed = Boolean.FALSE.equals(event.getActive())
                    || (event.getStatus() != null && (event.getStatus() == SportsEventStatus.REGISTRATION_CLOSED
                            || event.getStatus() == SportsEventStatus.COMPLETED
                            || event.getStatus() == SportsEventStatus.CANCELLED))
                    || (tourney != null && tourney.getRegistrationStatus() != null && (tourney.getRegistrationStatus() == SportsEventStatus.REGISTRATION_CLOSED
                            || tourney.getRegistrationStatus() == SportsEventStatus.COMPLETED
                            || tourney.getRegistrationStatus() == SportsEventStatus.CANCELLED));

            if (isClosed) {
                throw new InvalidInputException("Registration is closed for this event. Doubles partner invitation can no longer be accepted.");
            }

            LocalDate regEnd = event.getRegistrationDateEnd() != null ? event.getRegistrationDateEnd()
                    : (tourney != null ? tourney.getRegistrationDateEnd() : null);
            if (regEnd != null && LocalDate.now().isAfter(regEnd)) {
                throw new InvalidInputException("Registration deadline has passed for this event. Doubles partner invitation cannot be accepted.");
            }

            if (event.getStatus() != SportsEventStatus.REGISTRATION_OPEN) {
                LocalDate evStart = event.getEventDateStart() != null ? event.getEventDateStart()
                        : (tourney != null ? tourney.getEventDateStart() : null);
                if (evStart != null && !LocalDate.now().isBefore(evStart)) {
                    throw new InvalidInputException("This event has already started. Doubles partner invitation cannot be accepted.");
                }
            }
        }

        List<SportsEventRegistration.RegistrationStatus> activeStatuses = List.of(
                SportsEventRegistration.RegistrationStatus.PENDING,
                SportsEventRegistration.RegistrationStatus.REGISTERED,
                SportsEventRegistration.RegistrationStatus.CONFIRMED
        );

        AppUser originalPartnerUser = reg.getPartner();
        com.manacommunity.api.user.model.FamilyMember originalPartnerFam = reg.getPartnerFamilyMember();
        com.manacommunity.api.user.model.FamilyMember primFam = reg.getFamilyMember();
        AppUser primUser = reg.getUser();
        String primName = primFam != null ? primFam.getName() : (reg.getPlayerName() != null ? reg.getPlayerName() : (primUser != null ? primUser.getFullName() : "Player"));
        boolean primIsFamily = primFam != null;
        String primRel = primFam != null && primFam.getRelation() != null ? primFam.getRelation() : reg.getRelation();

        String responderName = (originalPartnerUser != null ? originalPartnerUser.getFullName() : "Partner");
        String partnerPlayerName = originalPartnerFam != null ? originalPartnerFam.getName() : responderName;
        boolean partnerIsFamily = originalPartnerFam != null;

        if (accept) {
            // Guard against duplicate active registration for accepting partner
            if (reg.getPartnerFamilyMember() != null) {
                Long pFamId = reg.getPartnerFamilyMember().getId();
                if (regRepo.existsByEventIdAndFamilyMemberIdAndMatchTypeAndStatusIn(reg.getEvent().getId(), pFamId, reg.getMatchType(), activeStatuses)) {
                    throw new AlreadyRegisteredException("This family member has already registered as a primary player for this event"
                            + (reg.getMatchType() != null ? " in " + reg.getMatchType().name().replace('_', ' ') : "") + ".");
                }
                if (regRepo.existsOtherActivePartnerByFamilyMemberId(reg.getEvent().getId(), reg.getId(), pFamId, reg.getMatchType(), activeStatuses)) {
                    throw new AlreadyRegisteredException("This family member is already registered as a doubles partner in another registration for this event"
                            + (reg.getMatchType() != null ? " in " + reg.getMatchType().name().replace('_', ' ') : "") + ".");
                }
            } else if (reg.getPartner() != null) {
                Long pUserId = reg.getPartner().getId();
                if (regRepo.existsByEventIdAndUserIdAndMatchTypeAndStatusIn(reg.getEvent().getId(), pUserId, reg.getMatchType(), activeStatuses)) {
                    throw new AlreadyRegisteredException("You have already registered for this event"
                            + (reg.getMatchType() != null ? " in " + reg.getMatchType().name().replace('_', ' ') : "") + ".");
                }
                if (regRepo.existsOtherActivePartnerByUserId(reg.getEvent().getId(), reg.getId(), pUserId, reg.getMatchType(), activeStatuses)) {
                    throw new AlreadyRegisteredException("You are already registered as a doubles partner in another registration for this event"
                            + (reg.getMatchType() != null ? " in " + reg.getMatchType().name().replace('_', ' ') : "") + ".");
                }
            }
            reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED);
            reg.setPartnerConfirmedAt(LocalDateTime.now());
            reg.setPartnerDeclineReason(null);
        } else {
            reg.setPartner(null);
            reg.setPartnerFamilyMember(null);
            reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.DECLINED);
            reg.setPartnerConfirmedAt(LocalDateTime.now());
            reg.setPartnerDeclineReason(declineReason != null && !declineReason.isBlank() ? declineReason : "Partner declined invitation");
            // NOTE: Do not set reg.setStatus(REJECTED). The primary player registration stays active in Open Pairing Pool.
        }

        SportsEventRegistration saved = regRepo.save(reg);

        // Notify primary registering user
        if (reg.getUser() != null) {
            try {
                NotificationType type = accept ? NotificationType.PARTNER_CONFIRMED : NotificationType.PARTNER_DECLINED;
                String eventName = reg.getEvent() != null ? reg.getEvent().getName() : "Tournament";
                String catName = reg.getCategory() != null && reg.getCategory().getName() != null && !reg.getCategory().getName().isBlank()
                        ? " (" + reg.getCategory().getName() + ")" : "";
                String eventLabel = eventName + catName;

                String pRel = originalPartnerFam != null && originalPartnerFam.getRelation() != null ? originalPartnerFam.getRelation() : "family member";
                String reasonStr = (declineReason != null && !declineReason.isBlank())
                        ? ". Reason: " + declineReason.trim() + (declineReason.trim().endsWith(".") ? "" : ".")
                        : ".";
                String poolTarget = primIsFamily ? primName : "You";

                String responderFlatLabel = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                        originalPartnerUser != null ? originalPartnerUser.getBlock() : null,
                        originalPartnerUser != null ? originalPartnerUser.getFlatNo() : null);
                String responderFlatInfo = responderFlatLabel != null && !responderFlatLabel.isBlank() ? " (" + responderFlatLabel + ")" : "";
                String responderWithFlat = responderName + responderFlatInfo;

                String primFlatLabel = com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(
                        primUser != null ? primUser.getBlock() : null,
                        primUser != null ? primUser.getFlatNo() : null);
                String primFlatInfo = primFlatLabel != null && !primFlatLabel.isBlank() ? " (" + primFlatLabel + ")" : "";
                String primWithFlat = (primUser != null ? primUser.getFullName() : "A resident") + primFlatInfo;

                String title;
                if (accept) {
                    title = primIsFamily
                            ? "Doubles Partner Accepted for " + primName + " — " + eventLabel
                            : "Doubles Partner Accepted — " + eventLabel;
                } else {
                    title = primIsFamily
                            ? "Doubles Partner Declined for " + primName + " — " + eventLabel
                            : "Doubles Partner Declined — " + eventLabel;
                }

                String msg;
                if (accept) {
                    if (primIsFamily && partnerIsFamily) {
                        msg = responderWithFlat + " accepted the partner invitation for their " + pRel.toLowerCase() + " " + partnerPlayerName + " to team up with your " + primRel.toLowerCase() + " " + primName + " for " + eventLabel + ".";
                    } else if (primIsFamily) {
                        msg = responderWithFlat + " accepted the partner invitation to team up with your " + primRel.toLowerCase() + " " + primName + " for " + eventLabel + ".";
                    } else if (partnerIsFamily) {
                        msg = responderWithFlat + " accepted the partner invitation for their " + pRel.toLowerCase() + " " + partnerPlayerName + " to team up with you for " + eventLabel + ".";
                    } else {
                        msg = responderWithFlat + " accepted your partner invitation to team up as doubles partners for " + eventLabel + ".";
                    }
                } else {
                    if (primIsFamily && partnerIsFamily) {
                        msg = responderWithFlat + " declined the partner invitation for their " + pRel.toLowerCase() + " " + partnerPlayerName + " to team up with your " + primRel.toLowerCase() + " " + primName + " for " + eventLabel + reasonStr + " " + poolTarget + " remains in the Open Pairing Pool and you may nominate another partner.";
                    } else if (primIsFamily) {
                        msg = responderWithFlat + " declined the partner invitation to team up with your " + primRel.toLowerCase() + " " + primName + " for " + eventLabel + reasonStr + " " + poolTarget + " remains in the Open Pairing Pool and you may nominate another partner.";
                    } else if (partnerIsFamily) {
                        msg = responderWithFlat + " declined the partner invitation for their " + pRel.toLowerCase() + " " + partnerPlayerName + " to team up with you for " + eventLabel + reasonStr + " You remain in the Open Pairing Pool and may nominate another partner.";
                    } else {
                        msg = responderWithFlat + " declined your partner invitation for " + eventLabel + reasonStr + " You remain in the Open Pairing Pool and may nominate another partner.";
                    }
                }

                Long respPrimaryFamId = primFam != null ? primFam.getId() : null;
                Long respPartnerFamId = originalPartnerFam != null ? originalPartnerFam.getId() : null;
                String respPartnerRel = originalPartnerFam != null && originalPartnerFam.getRelation() != null ? originalPartnerFam.getRelation() : "Self";

                String respMetadata = String.format(
                        "{\"registrationId\":%d,\"eventId\":%d,\"partnerConfirmationStatus\":\"%s\",\"primaryPlayer\":\"%s\",\"primaryPlayerRelation\":\"%s\",\"primaryFamilyMemberId\":%s,\"partnerPlayer\":\"%s\",\"partnerPlayerRelation\":\"%s\",\"partnerFamilyMemberId\":%s,\"partnerUserId\":%s,\"partnerFamilyHead\":\"%s\",\"submittingUser\":\"%s\"}",
                        saved.getId(),
                        reg.getEvent() != null ? reg.getEvent().getId() : 0L,
                        accept ? "CONFIRMED" : "DECLINED",
                        primName.replace("\"", "\\\""),
                        (primRel != null ? primRel : "Self").replace("\"", "\\\""),
                        respPrimaryFamId != null ? respPrimaryFamId.toString() : "null",
                        partnerPlayerName.replace("\"", "\\\""),
                        respPartnerRel.replace("\"", "\\\""),
                        respPartnerFamId != null ? respPartnerFamId.toString() : "null",
                        originalPartnerUser != null ? originalPartnerUser.getId().toString() : "null",
                        responderName.replace("\"", "\\\""),
                        (primUser != null ? primUser.getFullName() : "").replace("\"", "\\\"")
                );

                notificationService.createNotification(
                        reg.getUser().getId(),
                        type,
                        NotificationCategory.SPORTS,
                        title,
                        msg,
                        "/sports?tab=my-sports",
                        ReferenceType.SPORTS_EVENT,
                        reg.getEvent() != null ? reg.getEvent().getId() : null,
                        NotificationPriority.HIGH,
                        respMetadata,
                        reg.getEvent() != null && reg.getEvent().getCommunity() != null ? reg.getEvent().getCommunity().getId() : null
                );

                // Symmetrical confirmation notification for responding partner user
                if (accept && originalPartnerUser != null && originalPartnerUser.getId() != null
                        && !originalPartnerUser.getId().equals(reg.getUser().getId())) {
                    String partnerTitle = partnerIsFamily
                            ? "Doubles Partnership Confirmed for " + partnerPlayerName + " — " + eventLabel
                            : "Doubles Partnership Confirmed — " + eventLabel;

                    String partnerMsg;
                    if (partnerIsFamily && primIsFamily) {
                        partnerMsg = "You confirmed the doubles partnership for your " + pRel.toLowerCase() + " " + partnerPlayerName
                                + " to team up with " + primWithFlat + "'s " + primRel.toLowerCase() + " " + primName + " for " + eventLabel + ".";
                    } else if (partnerIsFamily) {
                        partnerMsg = "You confirmed the doubles partnership for your " + pRel.toLowerCase() + " " + partnerPlayerName
                                + " to team up with " + primWithFlat + " for " + eventLabel + ".";
                    } else if (primIsFamily) {
                        partnerMsg = "You confirmed your doubles partnership to team up with " + primWithFlat + "'s "
                                + primRel.toLowerCase() + " " + primName + " for " + eventLabel + ".";
                    } else {
                        partnerMsg = "You confirmed your doubles partnership with " + primWithFlat + " for " + eventLabel + ".";
                    }

                    notificationService.createNotification(
                            originalPartnerUser.getId(),
                            NotificationType.PARTNER_CONFIRMED,
                            NotificationCategory.SPORTS,
                            partnerTitle,
                            partnerMsg,
                            "/sports?tab=my-sports",
                            ReferenceType.SPORTS_EVENT,
                            reg.getEvent() != null ? reg.getEvent().getId() : null,
                            NotificationPriority.HIGH,
                            respMetadata,
                            reg.getEvent() != null && reg.getEvent().getCommunity() != null ? reg.getEvent().getCommunity().getId() : null
                    );
                }
            } catch (Exception e) {
                log.warn("Failed to send partner response notification", e);
            }
        }

        auditService.record(
                accept ? AuditAction.PARTNER_CONFIRMED : AuditAction.PARTNER_DECLINED,
                AuditModule.SPORTS,
                "SportsEventRegistration",
                String.valueOf(saved.getId()),
                "partnerConfirmationStatus=PENDING",
                "partnerConfirmationStatus=" + saved.getPartnerConfirmationStatus() + (declineReason != null ? ", reason=" + declineReason : "")
        );

        return saved;
    }

    @Override
    public List<SportsEventRegistration> getPartnerInvitations(Long partnerUserId, SportsEventRegistration.PartnerConfirmationStatus status) {
        return regRepo.findPartnerInvitationsForUser(partnerUserId, status);
    }

    private void clearPartnerFields(SportsEventRegistration reg) {
        reg.setPartner(null);
        reg.setPartnerFamilyMember(null);
        reg.setPartnerConfirmationStatus(null);
        reg.setPartnerConfirmedAt(null);
        reg.setPartnerDeclineReason(null);
    }

    /** Clears active or stale partner links in the same event/format pointing to targetReg. */
    private void clearReciprocalPartnerLinks(SportsEventRegistration targetReg) {
        SportsEvent event = targetReg.getEvent();
        if (event == null || event.getId() == null) {
            return;
        }
        Long targetFamId = targetReg.getFamilyMember() != null ? targetReg.getFamilyMember().getId() : null;
        Long targetUserId = targetReg.getUser() != null ? targetReg.getUser().getId() : null;
        if (targetFamId == null && targetUserId == null) {
            return;
        }
        List<SportsEventRegistration> eventRegs = regRepo.findByEventId(event.getId());
        if (eventRegs == null || eventRegs.isEmpty()) {
            return;
        }
        for (SportsEventRegistration other : eventRegs) {
            if (other.getId() == null || other.getId().equals(targetReg.getId())) {
                continue;
            }
            if (targetReg.getMatchType() != null && other.getMatchType() != null
                    && targetReg.getMatchType() != other.getMatchType()) {
                continue;
            }
            Long otherPartnerFamId = other.getPartnerFamilyMember() != null ? other.getPartnerFamilyMember().getId() : null;
            Long otherPartnerUserId = other.getPartner() != null ? other.getPartner().getId() : null;
            boolean matches = (targetFamId != null && targetFamId.equals(otherPartnerFamId))
                    || (targetFamId == null && otherPartnerFamId == null && targetUserId != null && targetUserId.equals(otherPartnerUserId));
            if (matches) {
                clearPartnerFields(other);
                regRepo.save(other);
            }
        }
    }

    @Override
    @Transactional
    public SportsEventRegistration nominatePartner(Long registrationId, Long requestingUserId, Long partnerUserId, Long partnerFamilyMemberId) {
        return nominatePartner(registrationId, requestingUserId, partnerUserId, partnerFamilyMemberId, false, null);
    }

    @Override
    @Transactional
    public SportsEventRegistration nominatePartner(Long registrationId, Long requestingUserId, Long partnerUserId, Long partnerFamilyMemberId, boolean isAdmin, Boolean autoConfirm) {
        SportsEventRegistration reg = regRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEventRegistration", registrationId));

        boolean isOwner = (reg.getUser() != null && reg.getUser().getId().equals(requestingUserId))
                || (reg.getFamilyMember() != null && reg.getFamilyMember().getUser() != null && reg.getFamilyMember().getUser().getId().equals(requestingUserId));

        if (!isOwner && !isAdmin) {
            throw new UnauthorizedActionException("You can only nominate a partner for your own registration.");
        }

        if (reg.getStatus() == SportsEventRegistration.RegistrationStatus.WITHDRAWN ||
                reg.getStatus() == SportsEventRegistration.RegistrationStatus.REJECTED) {
            throw new InvalidInputException("Cannot nominate a partner for a " + reg.getStatus() + " registration.");
        }

        SportsEvent.MatchFormat matchFormat = reg.getMatchType();
        if (matchFormat != SportsEvent.MatchFormat.DOUBLES && matchFormat != SportsEvent.MatchFormat.MIXED_DOUBLES) {
            throw new InvalidInputException("Partner nomination is only available for Doubles or Mixed Doubles events.");
        }

        SportsEvent event = reg.getEvent();
        SportsPlayerCategory category = reg.getCategory();
        AppUser user = reg.getUser();
        com.manacommunity.api.user.model.FamilyMember familyMember = reg.getFamilyMember();
        String pName = reg.getPlayerName() != null ? reg.getPlayerName() : (user != null ? user.getFullName() : "");
        String gender = familyMember != null ? familyMember.getGender() : (user != null ? user.getGender() : "");

        List<SportsEventRegistration.RegistrationStatus> activeStatuses = List.of(
                SportsEventRegistration.RegistrationStatus.PENDING,
                SportsEventRegistration.RegistrationStatus.REGISTERED,
                SportsEventRegistration.RegistrationStatus.CONFIRMED
        );

        // Case 1: Switching to Open Pairing Pool (no partner specified)
        if (partnerUserId == null && partnerFamilyMemberId == null) {
            clearPartnerFields(reg);
            reg.setLookingForPartner(true);
            reg.setPartnerSearchUpdatedAt(LocalDateTime.now());
            SportsEventRegistration saved = regRepo.save(reg);
            clearReciprocalPartnerLinks(saved);
            auditService.record(
                    AuditAction.PARTNER_NOMINATED,
                    AuditModule.SPORTS,
                    "SportsEventRegistration",
                    String.valueOf(saved.getId()),
                    null,
                    "Switched to Open Pairing Pool"
            );
            return saved;
        }

        // Case 2: Partner specified
        AppUser partner = null;
        com.manacommunity.api.user.model.FamilyMember partnerFamilyMember = null;
        String partnerDisplayName = null;
        String partnerGender = "";
        boolean isSameHouseholdFamilyMember = false;

        if (partnerFamilyMemberId != null) {
            partnerFamilyMember = familyMemberRepository.findById(partnerFamilyMemberId)
                    .orElseThrow(() -> new ResourceNotFoundException("Partner FamilyMember", partnerFamilyMemberId));

            if (familyMember != null && familyMember.getId().equals(partnerFamilyMember.getId())) {
                throw new InvalidInputException("You cannot select the same family member as a doubles partner.");
            }

            partner = partnerFamilyMember.getUser() != null ? partnerFamilyMember.getUser() : user;
            partnerDisplayName = partnerFamilyMember.getName();
            partnerGender = partnerFamilyMember.getGender() != null ? partnerFamilyMember.getGender().trim().toUpperCase() : "";

            if (partnerFamilyMember.getUser() != null && partnerFamilyMember.getUser().getId().equals(user.getId())) {
                isSameHouseholdFamilyMember = true;
            }

            // Check if partner family member is already active as partner in another registration for this event & format
            boolean partnerFamilyAlreadySelected = regRepo.existsOtherActivePartnerByFamilyMemberId(
                    event.getId(), reg.getId(), partnerFamilyMember.getId(), matchFormat, activeStatuses);
            if (partnerFamilyAlreadySelected) {
                throw new AlreadyRegisteredException(
                        partnerDisplayName + " is already registered / pending as a partner for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }

            // Check if partner family member is already a primary registrant for this format
            boolean partnerFamilyAlreadyPrimary = regRepo.existsByEventIdAndFamilyMemberIdAndMatchTypeAndStatusIn(
                    event.getId(), partnerFamilyMember.getId(), matchFormat, activeStatuses);
            if (partnerFamilyAlreadyPrimary) {
                throw new AlreadyRegisteredException(
                        partnerDisplayName + " has already registered as a primary player for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }

            int partnerAge = 0;
            if (partnerFamilyMember.getDob() != null && !partnerFamilyMember.getDob().isBlank()) {
                try {
                    LocalDate pDob = LocalDate.parse(partnerFamilyMember.getDob().trim());
                    partnerAge = Period.between(pDob, LocalDate.now()).getYears();
                } catch (Exception e) {
                    partnerAge = partnerFamilyMember.getAge() != null ? partnerFamilyMember.getAge() : 0;
                }
            } else {
                partnerAge = partnerFamilyMember.getAge() != null ? partnerFamilyMember.getAge() : 0;
            }
            validateAgeEligibility(partnerAge, event, category, "Partner");
            validateOptionBDuplicates(partner, partnerFamilyMember, partnerDisplayName, event, category, matchFormat, activeStatuses);
        } else {
            if (partnerUserId.equals(user.getId())) {
                throw new InvalidInputException("You cannot select yourself as a doubles partner.");
            }

            partner = userRepo.findById(partnerUserId)
                    .orElseThrow(() -> new ResourceNotFoundException("User", partnerUserId));
            partnerDisplayName = partner.getFullName();
            partnerGender = partner.getGender() != null ? partner.getGender().trim().toUpperCase() : "";

            boolean partnerAlreadySelected = regRepo.existsOtherActivePartnerByUserId(
                    event.getId(), reg.getId(), partnerUserId, matchFormat, activeStatuses);
            if (partnerAlreadySelected) {
                throw new AlreadyRegisteredException(
                        partner.getFullName() + " is already registered / pending as a partner for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }

            boolean partnerAlreadyPrimary = regRepo.existsByEventIdAndUserIdAndMatchTypeAndStatusIn(
                    event.getId(), partnerUserId, matchFormat, activeStatuses);
            if (partnerAlreadyPrimary) {
                throw new AlreadyRegisteredException(
                        partner.getFullName() + " has already registered for this event"
                                + (matchFormat != null ? " in " + matchFormat.name().replace('_', ' ') : "") + ".");
            }

            if (partner.getDateOfBirth() == null) {
                throw new InvalidInputException("Selected partner " + partnerDisplayName + " must update their Date of Birth in their Profile before registering for sports events.");
            }
            int partnerAge = Period.between(partner.getDateOfBirth(), LocalDate.now()).getYears();
            validateAgeEligibility(partnerAge, event, category, "Partner");
            validateOptionBDuplicates(partner, null, partnerDisplayName, event, category, matchFormat, activeStatuses);
        }

        // Gender validations for DOUBLES / MIXED_DOUBLES
        if (partner != null) {
            String catGender = category != null && category.getGender() != null ? category.getGender().trim().toUpperCase() : "ALL";
            String primaryGender = gender != null ? gender.trim().toUpperCase() : (user.getGender() != null ? user.getGender().trim().toUpperCase() : "");

            if (!primaryGender.isEmpty() && !partnerGender.isEmpty()) {
                if ("MALE".equals(catGender)) {
                    if (!"MALE".equals(primaryGender) || !"MALE".equals(partnerGender)) {
                        throw new InvalidInputException(
                                (category != null ? category.getName() : "Category") + " requires both players to be Male. Selected: " +
                                pName + " (" + primaryGender + ") and " + partnerDisplayName + " (" + partnerGender + ")."
                        );
                    }
                } else if ("FEMALE".equals(catGender)) {
                    if (!"FEMALE".equals(primaryGender) || !"FEMALE".equals(partnerGender)) {
                        throw new InvalidInputException(
                                (category != null ? category.getName() : "Category") + " requires both players to be Female. Selected: " +
                                pName + " (" + primaryGender + ") and " + partnerDisplayName + " (" + partnerGender + ")."
                        );
                    }
                } else if ("MIXED".equals(catGender) || matchFormat == SportsEvent.MatchFormat.MIXED_DOUBLES) {
                    boolean isMandatoryMixed = event.getMandatoryMixedDoubles() == null || event.getMandatoryMixedDoubles();
                    if (isMandatoryMixed) {
                        boolean isValidMixed = ("MALE".equals(primaryGender) && "FEMALE".equals(partnerGender))
                                || ("FEMALE".equals(primaryGender) && "MALE".equals(partnerGender));
                        if (!isValidMixed) {
                            throw new InvalidInputException(
                                    "Mixed Doubles requires one Male and one Female player. Selected: " +
                                    pName + " (" + primaryGender + ") and " + partnerDisplayName + " (" + partnerGender + ")."
                            );
                        }
                    }
                }
            }
        }

        reg.setPartner(partner);
        reg.setPartnerFamilyMember(partnerFamilyMember);
        reg.setPartnerDeclineReason(null);
        reg.setLookingForPartner(false);
        reg.setPartnerSearchUpdatedAt(LocalDateTime.now());

        boolean shouldAutoConfirm = isSameHouseholdFamilyMember || (isAdmin && (autoConfirm == null || autoConfirm));

        if (shouldAutoConfirm) {
            reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED);
            reg.setPartnerConfirmedAt(LocalDateTime.now());
            if (reg.getStatus() == SportsEventRegistration.RegistrationStatus.PENDING) {
                reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
            }
        } else {
            reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING);
            reg.setPartnerConfirmedAt(null);
        }

        SportsEventRegistration saved = regRepo.save(reg);

        if (partner != null && !isSameHouseholdFamilyMember) {
            try {
                if (shouldAutoConfirm && isAdmin) {
                    // Admin directly paired the players: send confirmation notifications to both participants
                    String primaryDisplayName = (familyMember != null ? familyMember.getName() : pName);
                    String partnerNameJson = (partnerFamilyMember != null ? partnerFamilyMember.getName() : partner.getFullName());
                    boolean primIsFamily = familyMember != null;
                    String primRel = familyMember != null && familyMember.getRelation() != null ? familyMember.getRelation() : "family member";
                    boolean partnerIsFamily = partnerFamilyMember != null;
                    String pRel = partnerFamilyMember != null && partnerFamilyMember.getRelation() != null ? partnerFamilyMember.getRelation() : "family member";

                    String msgPrimary;
                    if (primIsFamily && partnerIsFamily) {
                        msgPrimary = "Tournament organizers have assigned " + partnerNameJson + " (" + pRel + ") as doubles partner for your " + primRel.toLowerCase() + " " + primaryDisplayName + " for " + event.getName() + ".";
                    } else if (primIsFamily) {
                        msgPrimary = "Tournament organizers have assigned " + partnerNameJson + " as doubles partner for your " + primRel.toLowerCase() + " " + primaryDisplayName + " for " + event.getName() + ".";
                    } else if (partnerIsFamily) {
                        msgPrimary = "Tournament organizers have assigned " + partnerNameJson + " (" + pRel + ") as your doubles partner for " + event.getName() + ".";
                    } else {
                        msgPrimary = "Tournament organizers have assigned " + partnerNameJson + " as your doubles partner for " + event.getName() + ".";
                    }

                    String msgPartner;
                    if (partnerIsFamily && primIsFamily) {
                        msgPartner = "Tournament organizers have assigned your " + pRel.toLowerCase() + " " + partnerNameJson + " as doubles partner with " + primaryDisplayName + " (" + primRel + ") for " + event.getName() + ".";
                    } else if (partnerIsFamily) {
                        msgPartner = "Tournament organizers have assigned your " + pRel.toLowerCase() + " " + partnerNameJson + " as doubles partner with " + primaryDisplayName + " for " + event.getName() + ".";
                    } else if (primIsFamily) {
                        msgPartner = "Tournament organizers have assigned you as doubles partner with " + primaryDisplayName + " (" + primRel + ") for " + event.getName() + ".";
                    } else {
                        msgPartner = "Tournament organizers have assigned you as doubles partner with " + primaryDisplayName + " for " + event.getName() + ".";
                    }

                    String titlePrimary = primIsFamily
                            ? "Doubles Partner Assigned for " + primaryDisplayName + " — " + event.getName()
                            : "Doubles Partner Assigned — " + event.getName();
                    String titlePartner = partnerIsFamily
                            ? "Doubles Partner Assigned for " + partnerNameJson + " — " + event.getName()
                            : "Doubles Partner Assigned — " + event.getName();

                    if (user != null && user.getId() != null) {
                        notificationService.createNotification(
                                user.getId(),
                                NotificationType.PARTNER_CONFIRMED,
                                NotificationCategory.SPORTS,
                                titlePrimary,
                                msgPrimary,
                                "/sports?tab=my-sports",
                                ReferenceType.SPORTS_EVENT,
                                event.getId(),
                                NotificationPriority.NORMAL,
                                null,
                                event.getCommunity() != null ? event.getCommunity().getId() : null
                        );
                    }

                    if (partner != null && partner.getId() != null && !partner.getId().equals(user != null ? user.getId() : null)) {
                        notificationService.createNotification(
                                partner.getId(),
                                NotificationType.PARTNER_CONFIRMED,
                                NotificationCategory.SPORTS,
                                titlePartner,
                                msgPartner,
                                "/sports?tab=my-sports",
                                ReferenceType.SPORTS_EVENT,
                                event.getId(),
                                NotificationPriority.NORMAL,
                                null,
                                event.getCommunity() != null ? event.getCommunity().getId() : null
                        );
                    }
                } else {
                    String body = buildPartnerInvitationBody(
                            user, familyMember, pName, partner, partnerFamilyMember, event, category
                    );
                    String primaryDisplayName = (familyMember != null ? familyMember.getName() : pName);
                    String primaryRel = (familyMember != null && familyMember.getRelation() != null ? familyMember.getRelation() : "Self");
                    String partnerNameJson = (partnerFamilyMember != null ? partnerFamilyMember.getName() : partner.getFullName());
                    Long primaryFamId = familyMember != null ? familyMember.getId() : null;
                    Long partnerFamId = partnerFamilyMember != null ? partnerFamilyMember.getId() : null;
                    String partnerRelJson = partnerFamilyMember != null && partnerFamilyMember.getRelation() != null ? partnerFamilyMember.getRelation() : "Self";

                    String metadata = String.format(
                            "{\"registrationId\":%d,\"eventId\":%d,\"partnerConfirmationStatus\":\"PENDING\",\"primaryPlayer\":\"%s\",\"primaryPlayerRelation\":\"%s\",\"primaryFamilyMemberId\":%s,\"partnerPlayer\":\"%s\",\"partnerPlayerRelation\":\"%s\",\"partnerFamilyMemberId\":%s,\"partnerUserId\":%d,\"submittingUser\":\"%s\"}",
                            saved.getId(), event.getId(),
                            primaryDisplayName.replace("\"", "\\\""),
                            primaryRel.replace("\"", "\\\""),
                            primaryFamId != null ? primaryFamId.toString() : "null",
                            partnerNameJson.replace("\"", "\\\""),
                            partnerRelJson.replace("\"", "\\\""),
                            partnerFamId != null ? partnerFamId.toString() : "null",
                            partner.getId(),
                            user != null ? user.getFullName().replace("\"", "\\\"") : ""
                    );

                    notificationService.createNotification(
                            partner.getId(),
                            NotificationType.PARTNER_SELECTED,
                            NotificationCategory.SPORTS,
                            "Doubles Partner Invitation — " + event.getName(),
                            body,
                            "/sports?tab=my-sports&confirmPartner=" + saved.getId(),
                            ReferenceType.SPORTS_EVENT,
                            event.getId(),
                            NotificationPriority.HIGH,
                            metadata,
                            event.getCommunity() != null ? event.getCommunity().getId() : null
                    );
                }
            } catch (Exception e) {
                log.warn("Failed to dispatch partner notification for registration {}", saved.getId(), e);
            }
        }

        auditService.record(
                AuditAction.PARTNER_NOMINATED,
                AuditModule.SPORTS,
                "SportsEventRegistration",
                String.valueOf(saved.getId()),
                null,
                "partner=" + partnerDisplayName + ", status=" + saved.getPartnerConfirmationStatus()
        );

        return saved;
    }

    private void hydrateCaptaincy(List<SportsEventRegistration> regs, Long eventId) {
        if (regs.isEmpty()) return;
        auctionConfigRepo.findByEventId(eventId).ifPresent(config -> {
            List<SportsAuctionTeam> teams = auctionTeamRepo.findByConfigIdOrderByTeamName(config.getId());
            for (SportsEventRegistration reg : regs) {
                String regPlayerName = reg.getPlayerName() != null && !reg.getPlayerName().isBlank()
                        ? reg.getPlayerName().trim()
                        : (reg.getUser() != null && reg.getUser().getFullName() != null ? reg.getUser().getFullName().trim() : null);

                teams.stream()
                    .filter(t -> t.getOwnerUser() != null && t.getOwnerUser().getId().equals(reg.getUser().getId()))
                    .filter(t -> regPlayerName == null || t.getOwnerName() == null || t.getOwnerName().equalsIgnoreCase(regPlayerName))
                    .findFirst()
                    .ifPresent(t -> {
                        reg.setCaptainNomination(t.getCaptainNomination());
                        reg.setCaptainConfirmation(t.getCaptainConfirmation());
                        reg.setProposedTeamName(t.getTeamName());
                    });
            }
        });
    }

    @Transactional
    public SportsEvent updateStatus(Long id, String status) {
        SportsEventStatus tournamentStatus;
        try {
            tournamentStatus = SportsEventStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw new ManaCommunityException(
                    "Invalid event status: '" + status + "'. Valid values: DRAFT, REGISTRATION_OPEN, "
                    + "REGISTRATION_CLOSED, LIVE, COMPLETED, CANCELLED.",
                    org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_STATUS");
        }

        SportsEvent event = eventRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event", id));

        boolean isClosing = tournamentStatus == SportsEventStatus.COMPLETED
                || tournamentStatus == SportsEventStatus.CANCELLED;

        event.setUpdatedAt(LocalDateTime.now());
        if (isClosing) {
            event.setActive(false);
        } else {
            event.setActive(true);
        }
        event.setStatus(tournamentStatus);
        SportsEvent saved = eventRepo.save(event);

        // Keep parent tournament registrationStatus in sync without overwriting sibling events
        SportsTournament tournament = event.getTournament();
        if (tournament != null) {
            if (tournamentStatus == SportsEventStatus.REGISTRATION_OPEN || tournamentStatus == SportsEventStatus.LIVE) {
                // If tournament was in DRAFT, opening an event activates the tournament
                if (tournament.getRegistrationStatus() == null || tournament.getRegistrationStatus() == SportsEventStatus.DRAFT) {
                    tournament.setRegistrationStatus(SportsEventStatus.REGISTRATION_OPEN);
                    tournament.setUpdatedAt(LocalDateTime.now());
                    tournamentRepo.save(tournament);
                }
            } else if (tournamentStatus == SportsEventStatus.REGISTRATION_CLOSED || isClosing) {
                // Only mark tournament closed if all sibling events in this tournament are closed or completed
                List<SportsEvent> siblings = tournament.getSportsEvents();
                if (siblings != null && !siblings.isEmpty()) {
                    boolean allClosedOrCompleted = siblings.stream()
                            .allMatch(s -> s.getId().equals(id)
                                    ? (tournamentStatus == SportsEventStatus.REGISTRATION_CLOSED || isClosing)
                                    : (s.getStatus() == SportsEventStatus.REGISTRATION_CLOSED 
                                       || s.getStatus() == SportsEventStatus.COMPLETED 
                                       || s.getStatus() == SportsEventStatus.CANCELLED));
                    if (allClosedOrCompleted) {
                        tournament.setRegistrationStatus(tournamentStatus);
                        tournament.setUpdatedAt(LocalDateTime.now());
                        tournamentRepo.save(tournament);
                    }
                }
            }
        }

        notifyEventParticipants(saved, tournamentStatus);
        syncScheduleConfigStatus(saved, tournamentStatus);
        invalidateSportsCaches();

        return saved;
    }

    private void syncScheduleConfigStatus(SportsEvent event, SportsEventStatus targetStatus) {
        if (scheduleConfigRepo == null || event == null || event.getId() == null) {
            return;
        }
        List<com.manacommunity.api.sports.scheduler.SportsTournamentConfig> configs =
                scheduleConfigRepo.findByEventId(event.getId());
        if (configs == null || configs.isEmpty()) {
            return;
        }
        for (com.manacommunity.api.sports.scheduler.SportsTournamentConfig cfg : configs) {
            com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus next = null;
            if (targetStatus == SportsEventStatus.LIVE) {
                if (cfg.getStatus() == com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.DRAFT
                        || cfg.getStatus() == com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.ACTIVE) {
                    next = com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.LIVE;
                }
            } else if (targetStatus == SportsEventStatus.COMPLETED) {
                next = com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.COMPLETED;
            } else if (targetStatus == SportsEventStatus.CANCELLED) {
                next = com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.CANCELLED;
            } else if (targetStatus == SportsEventStatus.REGISTRATION_CLOSED || targetStatus == SportsEventStatus.REGISTRATION_OPEN) {
                if (cfg.getStatus() == com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.COMPLETED
                        || cfg.getStatus() == com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.CANCELLED
                        || cfg.getStatus() == com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.LIVE) {
                    long matches = scheduleMatchRepo != null ? scheduleMatchRepo.countByConfigId(cfg.getId()) : 0L;
                    next = matches > 0
                            ? com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.ACTIVE
                            : com.manacommunity.api.sports.scheduler.SportsTournamentConfig.TournamentStatus.DRAFT;
                }
            }
            if (next != null && next != cfg.getStatus()) {
                cfg.setStatus(next);
                scheduleConfigRepo.save(cfg);
            }
        }
    }

    @Override
    @Transactional
    public List<SportsEvent> batchUpdateStatus(List<Long> eventIds, String status) {
        if (eventIds == null || eventIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }

        try {
            SportsEventStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw new ManaCommunityException(
                    "Invalid event status: '" + status + "'. Valid values: DRAFT, REGISTRATION_OPEN, "
                    + "REGISTRATION_CLOSED, LIVE, COMPLETED, CANCELLED.",
                    org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_STATUS");
        }

        List<SportsEvent> updatedEvents = new java.util.ArrayList<>();
        for (Long id : eventIds) {
            if (id != null) {
                updatedEvents.add(updateStatus(id, status));
            }
        }
        return updatedEvents;
    }

    private LocalDateTime getTournamentStartDateTime(SportsEvent event) {
        if (event.getEventDateStart() == null) return null;
        java.time.LocalDate date = event.getEventDateStart();
        
        int hours = 9;
        int minutes = 0;
        
        String startTime = event.getStartTime();
        if (startTime != null && !startTime.trim().isEmpty()) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(\\d+):(\\d+)\\s*(AM|PM)?", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(startTime);
            if (matcher.find()) {
                hours = Integer.parseInt(matcher.group(1));
                minutes = Integer.parseInt(matcher.group(2));
                String ampm = matcher.group(3);
                if (ampm != null) {
                    if ("PM".equalsIgnoreCase(ampm) && hours < 12) {
                        hours += 12;
                    } else if ("AM".equalsIgnoreCase(ampm) && hours == 12) {
                        hours = 0;
                    }
                }
            }
        }
        
        return date.atTime(hours, minutes);
    }

    private void scheduleNotifications(SportsEvent event, List<SportsNotificationScheduleDto> configs) {
        LocalDateTime eventStart = event.getEventDateStart().atTime(8, 0);
        LocalDateTime preciseStart = getTournamentStartDateTime(event);
        if (preciseStart == null) preciseStart = eventStart;

        for (SportsNotificationScheduleDto cfg : configs) {
            if (cfg.getId() == null && cfg.getOffsetType() != null) {
                // Legacy DTO shape (seeders / test mocks) — map onto the rich scheduler.
                LocalDateTime notifyAt = switch (cfg.getOffsetType()) {
                    case "DAYS"    -> eventStart.minusDays(cfg.getOffsetValue());
                    case "HOURS"   -> eventStart.minusHours(cfg.getOffsetValue());
                    case "MINUTES" -> eventStart.minusMinutes(cfg.getOffsetValue());
                    default        -> eventStart;
                };
                schedulerRepo.save(SportsNotificationScheduler.builder()
                        .event(event)
                        .community(event.getCommunity())
                        .triggerKey(cfg.getType())
                        .label(cfg.getType() != null ? cfg.getType() : "Reminder")
                        .offsetMinutes(0)
                        .enabled(true)
                        .title(cfg.getTitle() != null ? cfg.getTitle() : "Reminder")
                        .body(cfg.getBody() != null ? cfg.getBody() : "")
                        .recipients("Registered Players")
                        .channels("push,email")
                        .priority("NORMAL")
                        .isCustom(true)
                        .sent(false)
                        .notifyAt(notifyAt)
                        .build());
            } else {
                // Premium interactive multi-channel scheduler support
                int offsetMinutes = cfg.getOffset();
                LocalDateTime notifyAt = preciseStart.plusMinutes(offsetMinutes);
                
                String recipients = cfg.getRecipients() != null 
                        ? String.join(",", cfg.getRecipients()) 
                        : "Registered Players";
                String channels = cfg.getOverrideChannels() != null 
                        ? String.join(",", cfg.getOverrideChannels()) 
                        : "push,email";
                
                schedulerRepo.save(SportsNotificationScheduler.builder()
                        .event(event)
                        .community(event.getCommunity())
                        .triggerKey(cfg.getId())
                        .label(cfg.getLabel() != null ? cfg.getLabel() : "Custom Trigger")
                        .offsetMinutes(offsetMinutes)
                        .enabled(cfg.isEnabled())
                        .title(cfg.getTitle())
                        .body(cfg.getBody())
                        .recipients(recipients)
                        .channels(channels)
                        .priority(cfg.getPriority() != null ? cfg.getPriority().toUpperCase() : "NORMAL")
                        .isCustom(cfg.isCustom())
                        .sent(false)
                        .notifyAt(notifyAt)
                        .build());
            }
        }
    }

    public List<SportsEvent> getMyEvents(Long userId) {
        return eventRepo.findEventsForUser(userId);
    }

    public List<SportsEvent> getOpenEvents(Long communityId) {
        return eventRepo.findByCommunityIdAndTournamentRegistrationStatusInOrderByEventDateStartAsc(
                communityId,
                List.of(SportsEventStatus.REGISTRATION_OPEN));
    }

    @Override
    public List<SportsEvent> getAllOpenEvents() {
        return eventRepo.findByTournamentRegistrationStatusOrderByEventDateStartAsc(SportsEventStatus.REGISTRATION_OPEN);
    }

    @Override
    public List<SportsEvent> getClosedEvents() {
        List<SportsEvent> events = eventRepo.findByTournamentRegistrationStatusOrderByEventDateStartAsc(SportsEventStatus.REGISTRATION_CLOSED);
        for (SportsEvent event : events) {
            auctionConfigRepo.findByEventId(event.getId()).ifPresent(config -> {
                event.setAuctionStatus(SportsEvent.AuctionEventStatus.valueOf(config.getStatus().name()));
            });
        }
        return events;
    }

    @Override
    public List<SportsEvent> getClosedEvents(Long communityId) {
        List<SportsEvent> events = eventRepo.findByCommunityIdAndTournamentRegistrationStatusInOrderByEventDateStartAsc(
                communityId, List.of(SportsEventStatus.REGISTRATION_CLOSED));
        for (SportsEvent event : events) {
            auctionConfigRepo.findByEventId(event.getId()).ifPresent(config -> {
                event.setAuctionStatus(SportsEvent.AuctionEventStatus.valueOf(config.getStatus().name()));
            });
        }
        return events;
    }

    @Override
    public List<SportsEvent> getCompletedEvents() {
        List<SportsEvent> events = eventRepo.findByTournamentRegistrationStatusOrderByEventDateStartAsc(SportsEventStatus.COMPLETED);
        for (SportsEvent event : events) {
            auctionConfigRepo.findByEventId(event.getId()).ifPresent(config -> {
                event.setAuctionStatus(SportsEvent.AuctionEventStatus.valueOf(config.getStatus().name()));
            });
        }
        return events;
    }

    @Override
    public List<SportsEvent> getCompletedEvents(Long communityId) {
        List<SportsEvent> events = eventRepo.findByCommunityIdAndTournamentRegistrationStatusInOrderByEventDateStartAsc(
                communityId, List.of(SportsEventStatus.COMPLETED));
        for (SportsEvent event : events) {
            auctionConfigRepo.findByEventId(event.getId()).ifPresent(config -> {
                event.setAuctionStatus(SportsEvent.AuctionEventStatus.valueOf(config.getStatus().name()));
            });
        }
        return events;
    }

    @Transactional
    public void syncTournaments() {
        List<SportsEvent> events = eventRepo.findAll();
        for (SportsEvent event : events) {
            boolean exists = tournamentRepo.existsByEventId(event.getId());
            if (!exists) {
                SportsTournament tournament = SportsTournament.builder()
                        .name(event.getName())
                        .sportsEvents(new java.util.ArrayList<>())
                        .community(event.getCommunity())
                        .createdAt(event.getCreatedAt() != null ? event.getCreatedAt() : LocalDateTime.now())
                        .updatedAt(event.getUpdatedAt() != null ? event.getUpdatedAt() : LocalDateTime.now())
                        .build();
                event.setTournament(tournament);
                tournament.getSportsEvents().add(event);
                tournamentRepo.save(tournament);
            }
        }
    }

    @Override
    public List<SportsEvent> getAllEvents() {
        return eventRepo.findByActiveTrue();
    }

    @Override
    public Page<SportsEvent> getAllEvents(Pageable pageable) {
        return eventRepo.findByActiveTrue(pageable);
    }

    @Override
    public List<SportsEvent> getAllEventsIncludingInactive() {
        return eventRepo.findAll();
    }

    @Override
    public List<SportsEvent> getCommunityEvents(Long communityId) {
        return eventRepo.findByCommunityIdAndActiveTrueOrderByEventDateStartDesc(communityId);
    }

    @Override
    public List<SportsEvent> getCommunityEventsIncludingInactive(Long communityId) {
        return eventRepo.findByCommunityIdOrderByEventDateStartDesc(communityId);
    }

    @Override
    public Page<SportsEvent> getCommunityEvents(Long communityId, Pageable pageable) {
        return eventRepo.findByCommunityIdAndActiveTrue(communityId, pageable);
    }

    @Override
    public SportsEvent getEventById(Long id) {
        return eventRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event", id));
    }

    @Override
    public SportsEvent getEventByUuid(java.util.UUID uuid) {
        return eventRepo.findByUuid(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("Event", "uuid", String.valueOf(uuid)));
    }

    @Override
    public SportsEvent saveEvent(SportsEvent event) {
        return eventRepo.save(event);
    }

    @Override
    public List<java.util.Map<String, Object>> getEventMap(Long communityId) {
        List<SportsEvent> events;
        if (communityId == null) {
            events = eventRepo.findAll();
        } else {
            events = eventRepo.findByCommunityIdOrderByEventDateStartDesc(communityId);
        }
        return events.stream().map(e -> {
            java.util.Map<String, Object> map = new java.util.HashMap<>();
            map.put("id", e.getId());
            map.put("name", e.getName());
            return map;
        }).toList();
    }

    @Override
    public long getConfirmedRegistrationCount(Long eventId) {
        return regRepo.countByEventIdAndStatus(eventId, SportsEventRegistration.RegistrationStatus.CONFIRMED);
    }

    @Override
    @Transactional
    public void deleteEvent(Long eventId) {
        long activeRegs = regRepo.countActiveByEventId(eventId);
        if (activeRegs > 0) {
            throw new InvalidInputException(
                    "Cannot delete sports event id=" + eventId + " because " + activeRegs
                    + " active registration(s) exist. Please close registration instead.");
        }

        eventRepo.deleteById(eventId);

        auditService.record(
            AuditAction.SPORTS_EVENT_DELETED,
            AuditModule.SPORTS,
            "SportsEvent",
            String.valueOf(eventId),
            "id=" + eventId,
            null
        );
    }

    @Override
    @Transactional
    public void batchDeleteEvents(List<Long> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return;
        }

        List<String> blockedEvents = new java.util.ArrayList<>();
        for (Long eventId : eventIds) {
            if (eventId == null) continue;
            long activeRegs = regRepo.countActiveByEventId(eventId);
            if (activeRegs > 0) {
                SportsEvent ev = eventRepo.findById(eventId).orElse(null);
                String name = ev != null ? ev.getName() : ("ID " + eventId);
                blockedEvents.add(name + " (" + activeRegs + " active registration(s))");
            }
        }

        if (!blockedEvents.isEmpty()) {
            throw new InvalidInputException(
                    "Cannot delete selected sports event(s): " + String.join(", ", blockedEvents)
                    + ". Please close registration instead.");
        }

        for (Long eventId : eventIds) {
            if (eventId != null) {
                deleteEvent(eventId);
            }
        }
    }

    @Override
    @Transactional
    public com.manacommunity.api.sports.dto.SportsMultiUnregisterResponse batchWithdraw(
            List<Long> registrationIds, Long userId, boolean admin, String reason) {
        List<Long> withdrawn = new java.util.ArrayList<>();
        List<com.manacommunity.api.sports.dto.SportsMultiUnregisterResponse.FailedWithdrawal> failed = new java.util.ArrayList<>();
        for (Long id : registrationIds) {
            try {
                withdraw(id, userId, admin, reason);
                withdrawn.add(id);
            } catch (Exception e) {
                failed.add(com.manacommunity.api.sports.dto.SportsMultiUnregisterResponse.FailedWithdrawal.builder()
                        .registrationId(id)
                        .reason(e.getMessage())
                        .build());
            }
        }
        return com.manacommunity.api.sports.dto.SportsMultiUnregisterResponse.builder()
                .withdrawn(withdrawn)
                .failed(failed)
                .build();
    }

    @Override
    @Transactional
    public com.manacommunity.api.sports.dto.SportsMultiRegisterResponse batchRegister(
            List<com.manacommunity.api.dto.RegistrationRequest> registrations, Long userId, boolean admin) {
        List<com.manacommunity.api.sports.dto.SportsMultiRegisterResponse.RegisteredItem> registered = new java.util.ArrayList<>();
        List<com.manacommunity.api.sports.dto.SportsMultiRegisterResponse.FailedRegistration> failed = new java.util.ArrayList<>();
        for (com.manacommunity.api.dto.RegistrationRequest req : registrations) {
            try {
                SportsEventRegistration reg;
                if (req.getParticipantUserId() != null) {
                    reg = registerOthers(req, userId, admin);
                } else {
                    reg = registerUser(req, userId, admin);
                }
                registered.add(com.manacommunity.api.sports.dto.SportsMultiRegisterResponse.RegisteredItem.builder()
                        .registrationId(reg.getId())
                        .playerName(reg.getPlayerName())
                        .status(reg.getStatus() != null ? reg.getStatus().name() : null)
                        .build());
            } catch (Exception e) {
                failed.add(com.manacommunity.api.sports.dto.SportsMultiRegisterResponse.FailedRegistration.builder()
                        .playerName(req.getPlayerName())
                        .participantUserId(req.getParticipantUserId())
                        .familyMemberId(req.getFamilyMemberId())
                        .reason(e.getMessage())
                        .build());
            }
        }
        return com.manacommunity.api.sports.dto.SportsMultiRegisterResponse.builder()
                .registered(registered)
                .failed(failed)
                .build();
    }

    @Override
    public List<SportsEventRegistration> getMyRegistrationsForEvent(Long eventId, Long userId) {
        return regRepo.findByEventIdAndUserId(eventId, userId);
    }

    @Override
    @Transactional
    public SportsEvent updateEvent(Long eventId, SportsEventRequest req) {
        SportsEvent event = eventRepo.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event", eventId));
        
        if (req.getTournamentId() != null && !req.getTournamentId().equals(eventId)) {
            SportsTournament tournament = tournamentRepo.findById(req.getTournamentId())
                    .orElseGet(() -> {
                        return eventRepo.findById(req.getTournamentId())
                                .map(SportsEvent::getTournament)
                                .filter(java.util.Objects::nonNull)
                                .orElseThrow(() -> new ResourceNotFoundException("SportsTournament", req.getTournamentId()));
                    });
            event.setTournament(tournament);
            validateEventDatesWithinTournament(req.getEventDateStart(), req.getEventDateEnd(), tournament);
        } else if (event.getTournament() != null) {
            validateEventDatesWithinTournament(req.getEventDateStart(), req.getEventDateEnd(), event.getTournament());
        }

        event.setName(req.getName());
        event.setEventDateStart(req.getEventDateStart());
        event.setEventDateEnd(req.getEventDateEnd());
        event.setRegistrationDateStart(req.getRegistrationDateStart());
        event.setRegistrationDateEnd(req.getRegistrationDateEnd());
        if (req.getVenueId() != null) {
            event.setVenue(venueRepo.findById(req.getVenueId()).orElseThrow(() -> new ResourceNotFoundException("Venue", req.getVenueId())));
        }
        event.setMaxParticipants(req.getMaxParticipants());

        if (req.getCategoryIds() != null) {
            event.setCategories(new java.util.HashSet<>(categoryRepo.findAllById(req.getCategoryIds())));
        }
        
        event.setDisputeCommittee(resolveDisputeCommittee(req.getDisputeCommitteeIds()));
        event.setMinPlayers(req.getMinPlayers());
        event.setMaxPlayers(req.getMaxPlayers());
        event.setRequiredTeams(req.getRequiredTeams());
        event.setRegistrationFee(req.getRegistrationFee());
        event.setGender(req.getGender());
        event.setPlayersBorn(req.getPlayersBorn());
        if (req.getFormat() != null) {
            event.setFormat(parseMatchFormats(req.getFormat()));
        }
        event.setTournamentType(req.getTournamentType() != null
                ? SportsEvent.TournamentType.valueOf(req.getTournamentType()) : null);
        
        event.setContactName(req.getContactName());
        event.setContactNumber(req.getContactNumber());
        event.setContactEmail(req.getContactEmail());
        event.getContacts().clear();
        event.getContacts().addAll(resolveContacts(req.getContacts()));
        event.setOtherContacts(req.getOtherContacts());
        if (req.getAuction() != null || req.getAuctionEnabled() != null) {
            Boolean isAuction = req.getAuction() != null ? req.getAuction() : req.getAuctionEnabled();
            event.setAuctionEnabled(isAuction);
        }
        if (req.getCaptainNominationOpen() != null) {
            event.setCaptainNominationOpen(req.getCaptainNominationOpen());
        }
        event.setBannerImage(req.getBannerImage());
        event.setTournamentLevel(req.getTournamentLevel());
        event.setDescription(req.getDescription());
        event.setStartTime(req.getStartTime());
        event.setDueTime(req.getDueTime());
        if (req.getMinAge() != null) {
            event.setMinAge(req.getMinAge());
        }
        if (req.getMaxAge() != null) {
            event.setMaxAge(req.getMaxAge());
        }
        if (req.getAdminApprovalRequired() != null) {
            event.setAdminApprovalRequired(req.getAdminApprovalRequired());
        }
        if (req.getMandatoryMixedDoubles() != null) {
            event.setMandatoryMixedDoubles(req.getMandatoryMixedDoubles());
        }
        if (req.getAllowHigherAgeCategory() != null) {
            event.setAllowHigherAgeCategory(req.getAllowHigherAgeCategory());
        }
        if (req.getAllowMultipleCategories() != null) {
            event.setAllowMultipleCategories(req.getAllowMultipleCategories());
        }

        event.setUpdatedAt(LocalDateTime.now());
        
        if (event.getSponsors() != null) {
            event.getSponsors().clear();
        } else {
            event.setSponsors(new java.util.ArrayList<>());
        }
        if (req.getSponsors() != null) {
            for (SponsorDto s : req.getSponsors()) {
                event.getSponsors().add(SportsEventSponsor.builder()
                        .event(event)
                        .category(s.getCategory())
                        .name(s.getName())
                        .url(s.getUrl())
                        .build());
            }
        }
        
        SportsEvent saved = eventRepo.save(event);
        
        // Clean and reschedule notification rules on tournament update
        if (req.getNotifications() != null) {
            schedulerRepo.deleteByEventId(saved.getId());
            scheduleNotifications(saved, req.getNotifications());
        }

        auditService.record(
            AuditAction.SPORTS_EVENT_UPDATED,
            AuditModule.SPORTS,
            "SportsEvent",
            String.valueOf(saved.getId()),
            null,
            "name=" + saved.getName()
        );

        return saved;
    }



    private java.util.Set<AppUser> resolveDisputeCommittee(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) return new java.util.HashSet<>();
        return new java.util.HashSet<>(userRepo.findAllById(userIds));
    }

    @Override
    @Transactional
    public SportsEvent setCaptainNominationOpen(Long eventId, boolean open) {
        SportsEvent event = eventRepo.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEvent", eventId));
        event.setCaptainNominationOpen(open);
        SportsEvent saved = eventRepo.save(event);

        auditService.record(
            AuditAction.SPORTS_EVENT_UPDATED,
            AuditModule.SPORTS,
            "SportsEvent",
            String.valueOf(saved.getId()),
            null,
            "captainNominationOpen=" + open
        );

        return saved;
    }

    @Override
    @Transactional
    public SportsEvent updateDisputeCommittee(Long eventId, List<Long> userIds) {
        SportsEvent event = eventRepo.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEvent", eventId));
        event.setDisputeCommittee(resolveDisputeCommittee(userIds));
        return eventRepo.save(event);
    }

    @Override
    @Transactional
    public SportsEventRegistration setRegistrationSeed(Long registrationId, Integer seed) {
        SportsEventRegistration reg = regRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsEventRegistration", registrationId));
        reg.setSeed(seed);
        return regRepo.save(reg);
    }

     private void notifyEventParticipants(SportsEvent event, SportsEventStatus newStatus) {
        try {
            List<Long> userIds = regRepo.findByEventId(event.getId()).stream()
                    .filter(r -> r.getUser() != null && r.getUser().getId() != null)
                    .map(r -> r.getUser().getId())
                    .distinct()
                    .toList();
            if (userIds.isEmpty()) return;

            NotificationType type;
            String title;
            String body;
            NotificationPriority priority;

            switch (newStatus) {
                case REGISTRATION_OPEN -> {
                    type = NotificationType.REGISTRATION_OPEN;
                    title = "Registrations Open — " + event.getName();
                    body = "Registrations are now open. Sign up before spots fill!";
                    priority = NotificationPriority.HIGH;
                }
                case CANCELLED -> {
                    type = NotificationType.EVENT_CANCELLED;
                    title = "Event Cancelled — " + event.getName();
                    body = "This event has been cancelled";
                    priority = NotificationPriority.HIGH;
                }
                case COMPLETED -> {
                    type = NotificationType.EVENT_STATUS_CHANGED;
                    title = "Event Completed — " + event.getName();
                    body = "This event has concluded. Thank you for participating!";
                    priority = NotificationPriority.NORMAL;
                }
                default -> {
                    type = NotificationType.EVENT_STATUS_CHANGED;
                    title = event.getName() + " — Status Update";
                    body = "Event status changed to " + newStatus.name().replace('_', ' ').toLowerCase();
                    priority = NotificationPriority.NORMAL;
                }
            }

            notificationService.createBulkNotifications(
                    userIds, type, NotificationCategory.SPORTS,
                    title, body, null,
                    ReferenceType.SPORTS_EVENT, event.getId(),
                    priority, null,
                    event.getCommunity() != null ? event.getCommunity().getId() : null);
        } catch (Exception e) {
            log.warn("Failed to persist event-status notifications for event {}", event.getId(), e);
        }
    }

    private String listToCommaString(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return null;
        return ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
    }

    private void validateEventDatesWithinTournament(LocalDate eventStart, LocalDate eventEnd, SportsTournament tournament) {
        if (tournament == null) return;
        LocalDate tourneyStart = tournament.getEventDateStart();
        LocalDate tourneyEnd = tournament.getEventDateEnd();

        if (tourneyStart != null) {
            if (eventStart != null && eventStart.isBefore(tourneyStart)) {
                throw new InvalidInputException("Event start date cannot be before tournament start date (" + tourneyStart + ")");
            }
            if (eventEnd != null && eventEnd.isBefore(tourneyStart)) {
                throw new InvalidInputException("Event end date cannot be before tournament start date (" + tourneyStart + ")");
            }
        }
        if (tourneyEnd != null) {
            if (eventStart != null && eventStart.isAfter(tourneyEnd)) {
                throw new InvalidInputException("Event start date cannot be after tournament end date (" + tourneyEnd + ")");
            }
            if (eventEnd != null && eventEnd.isAfter(tourneyEnd)) {
                throw new InvalidInputException("Event end date cannot be after tournament end date (" + tourneyEnd + ")");
            }
        }
    }

    private void validateAgeEligibility(int playerAge, SportsEvent event, SportsPlayerCategory category, String entityName) {
        // 1. Overall event age bounds
        int minAge = event.getMinAge() != null ? event.getMinAge() : 0;
        int maxAge = event.getMaxAge() != null ? event.getMaxAge() : 100;
        if (playerAge < minAge || playerAge > maxAge) {
            String sportName = event.getSport() != null ? event.getSport().getName() : event.getName();
            throw new AgeMismatchException(playerAge, minAge, maxAge, sportName + (entityName != null ? " (" + entityName + ")" : ""));
        }

        // 2. Category age bounds
        if (category == null) {
            return;
        }

        int catMinAge = category.getMinAge() != null ? category.getMinAge() : 0;
        int catMaxAge = category.getMaxAge() != null ? category.getMaxAge() : 100;
        boolean allowHigher = event.getAllowHigherAgeCategory() == null || event.getAllowHigherAgeCategory();

        boolean isSeniorCategory = "SENIORS".equalsIgnoreCase(category.getCategory_type())
                || (category.getName() != null && (category.getName().toLowerCase().contains("senior")
                || category.getName().toLowerCase().contains("master")
                || category.getName().contains("40+")
                || category.getName().contains("50+")
                || category.getName().contains("60+")));

        if (allowHigher) {
            // Higher Age Category mode (playing up):
            // a) Player cannot play down into a younger category:
            if (playerAge > catMaxAge) {
                throw new AgeMismatchException(playerAge, catMinAge, catMaxAge, category.getName() + (entityName != null ? " (" + entityName + ")" : ""));
            }
            // b) Senior / Masters categories strictly enforce the minimum age requirement:
            if (isSeniorCategory && playerAge < catMinAge) {
                throw new AgeMismatchException(playerAge, catMinAge, catMaxAge, category.getName() + (entityName != null ? " (" + entityName + ")" : ""));
            }
        } else {
            // Strict category bounds
            if (playerAge < catMinAge || playerAge > catMaxAge) {
                throw new AgeMismatchException(playerAge, catMinAge, catMaxAge, category.getName() + (entityName != null ? " (" + entityName + ")" : ""));
            }
        }
    }

    private void validateOptionBDuplicates(
            AppUser user,
            com.manacommunity.api.user.model.FamilyMember familyMember,
            String participantName,
            SportsEvent currentEvent,
            SportsPlayerCategory currentCategory,
            SportsEvent.MatchFormat currentFormat,
            List<SportsEventRegistration.RegistrationStatus> activeStatuses
    ) {
        if (currentEvent == null || currentEvent.getSport() == null || user == null) return;
        Long sportId = currentEvent.getSport().getId();
        Long tourneyId = currentEvent.getTournament() != null ? currentEvent.getTournament().getId() : null;
        boolean allowMultiCats = currentEvent.getAllowMultipleCategories() == null || currentEvent.getAllowMultipleCategories();

        List<SportsEventRegistration> existingRegs = regRepo.findByUserId(user.getId()).stream()
                .filter(r -> {
                    if (familyMember != null) {
                        return r.getFamilyMember() != null && r.getFamilyMember().getId().equals(familyMember.getId());
                    } else {
                        return r.getFamilyMember() == null;
                    }
                })
                .toList();

        for (SportsEventRegistration r : existingRegs) {
            if (r.getEvent() == null || r.getEvent().getId() == null || currentEvent.getId() == null || r.getEvent().getId().equals(currentEvent.getId())) {
                continue;
            }
            if (r.getStatus() == null || !activeStatuses.contains(r.getStatus())) {
                continue;
            }
            SportsEvent otherEvent = r.getEvent();
            if (otherEvent.getSport() == null || !otherEvent.getSport().getId().equals(sportId)) {
                continue;
            }

            boolean inSameTournament = tourneyId != null && otherEvent.getTournament() != null && tourneyId.equals(otherEvent.getTournament().getId());
            boolean hasDateOverlap = datesOverlap(currentEvent, otherEvent);

            if (inSameTournament || hasDateOverlap) {
                String otherCatName = r.getCategory() != null ? r.getCategory().getName() : "another category";
                String sportName = currentEvent.getSport().getName();

                if (!allowMultiCats) {
                    throw new AlreadyRegisteredException(
                            participantName + " is already registered for " + sportName + " in '" + otherEvent.getName()
                            + "' (" + otherCatName + "). Multiple event registrations for the same sport are not permitted."
                    );
                }

                // Option B: Format-specific single entry (e.g. at most 1 Singles, 1 Doubles)
                if (r.getMatchType() != null && currentFormat != null && r.getMatchType() == currentFormat) {
                    throw new AlreadyRegisteredException(
                            participantName + " is already registered for " + sportName + " " + currentFormat.name().replace('_', ' ')
                            + " in '" + otherEvent.getName() + "' (" + otherCatName + "). A player cannot enter multiple age categories of the same match format."
                    );
                }
            }
        }
    }

    private boolean datesOverlap(SportsEvent e1, SportsEvent e2) {
        LocalDate s1 = e1.getEventDateStart();
        LocalDate eDate1 = e1.getEventDateEnd() != null ? e1.getEventDateEnd() : s1;
        LocalDate s2 = e2.getEventDateStart();
        LocalDate eDate2 = e2.getEventDateEnd() != null ? e2.getEventDateEnd() : s2;
        if (s1 == null || s2 == null) return false;
        return !eDate1.isBefore(s2) && !s1.isAfter(eDate2);
    }
}


