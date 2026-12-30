package com.manacommunity.api.unit.service;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.service.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.controller.*;

import com.manacommunity.api.dto.RegistrationRequest;
import com.manacommunity.api.exception.EventFullException;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.RegistrationClosedException;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsEventStatus;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.service.RecaptchaService;
import com.manacommunity.api.service.OtpService;
import com.manacommunity.api.sports.service.impl.SportsEventServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SportsEventServiceRegistrationTest {

    @Mock private SportsEventRepository eventRepo;
    @Mock private SportsEventRegistrationRepository regRepo;
    @Mock private SportsMetaRepository sportMetaRepo;
    @Mock private SportsPlayerCategoryRepository categoryRepo;
    @Mock private SportsNotificationSchedulerRepository schedulerRepo;
    @Mock private AppUserRepository userRepo;
    @Mock private CommunityRepository communityRepo;
    @Mock private SportsVenueRepository venueRepo;
    @Mock private SportsAuctionConfigRepository auctionConfigRepo;
    @Mock private SportsAuctionTeamRepository auctionTeamRepo;
    @Mock private SportsAuctionPlayerRepository playerRepo;
    @Mock private SportsTournamentRepository tournamentRepo;
    @Mock private com.manacommunity.api.email.RegistrationEmailService registrationEmailService;
    @Mock private com.manacommunity.api.service.NotificationManagementService notificationService;
    @Mock private RecaptchaService recaptchaService;
    @Mock private OtpService otpService;
    @Mock private ContactRepository contactRepository;
    @Mock private com.manacommunity.api.sports.repository.SportsEventFormatRepository formatRepo;
    @Mock private com.manacommunity.api.user.repository.FamilyMemberRepository familyMemberRepository;
    @Mock private com.manacommunity.api.security.AuditService auditService;
    @Mock private SportsPlayerRankingRepository rankingRepo;

    @InjectMocks
    private SportsEventServiceImpl service;

    @Test
    void registerUser_usesTournamentMaxParticipants_whenEventLimitIsNull() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Cricket");

        SportsTournament tournament = new SportsTournament();
        tournament.setMaxParticipants(3);

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Weekend League");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setMaxParticipants(null);
        event.setTournament(tournament);
        event.setSport(sport);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Test User");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.of(1995, 1, 1));

        com.manacommunity.api.sports.model.SportsPlayerCategory cat = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        cat.setId(10L);
        cat.setName("Open Men");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(cat));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.countByEventId(1L)).thenReturn(3L);

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(EventFullException.class)
                .hasMessageContaining("3");
    }

    @Test
    void respondToPartnerInvitation_accept_success() {
        AppUser primaryUser = new AppUser();
        primaryUser.setId(10L);
        primaryUser.setFullName("Primary Player");

        AppUser partnerUser = new AppUser();
        partnerUser.setId(20L);
        partnerUser.setFullName("Partner Player");

        SportsEvent event = new SportsEvent();
        event.setId(100L);
        event.setName("Badminton Championship");

        com.manacommunity.api.sports.model.SportsEventRegistration reg = com.manacommunity.api.sports.model.SportsEventRegistration.builder()
                .id(500L)
                .event(event)
                .user(primaryUser)
                .partner(partnerUser)
                .status(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.PENDING)
                .partnerConfirmationStatus(com.manacommunity.api.sports.model.SportsEventRegistration.PartnerConfirmationStatus.PENDING)
                .build();

        when(regRepo.findById(500L)).thenReturn(Optional.of(reg));
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration result = service.respondToPartnerInvitation(500L, 20L, true, null);

        org.assertj.core.api.Assertions.assertThat(result.getPartnerConfirmationStatus())
                .isEqualTo(com.manacommunity.api.sports.model.SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED);
        org.assertj.core.api.Assertions.assertThat(result.getPartnerConfirmedAt()).isNotNull();
        org.assertj.core.api.Assertions.assertThat(result.getPartnerDeclineReason()).isNull();

        org.mockito.Mockito.verify(auditService).record(
                org.mockito.ArgumentMatchers.eq(com.manacommunity.api.security.AuditAction.PARTNER_CONFIRMED),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("SportsEventRegistration"),
                org.mockito.ArgumentMatchers.eq("500"),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()
        );
    }

    @Test
    void respondToPartnerInvitation_decline_marksRejected() {
        AppUser primaryUser = new AppUser();
        primaryUser.setId(10L);
        primaryUser.setFullName("Primary Player");

        AppUser partnerUser = new AppUser();
        partnerUser.setId(20L);
        partnerUser.setFullName("Partner Player");

        SportsEvent event = new SportsEvent();
        event.setId(100L);
        event.setName("Badminton Championship");

        com.manacommunity.api.sports.model.SportsEventRegistration reg = com.manacommunity.api.sports.model.SportsEventRegistration.builder()
                .id(500L)
                .event(event)
                .user(primaryUser)
                .partner(partnerUser)
                .status(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.PENDING)
                .partnerConfirmationStatus(com.manacommunity.api.sports.model.SportsEventRegistration.PartnerConfirmationStatus.PENDING)
                .build();

        when(regRepo.findById(500L)).thenReturn(Optional.of(reg));
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration result = service.respondToPartnerInvitation(500L, 20L, false, "Not available this weekend");

        org.assertj.core.api.Assertions.assertThat(result.getPartnerConfirmationStatus())
                .isEqualTo(com.manacommunity.api.sports.model.SportsEventRegistration.PartnerConfirmationStatus.DECLINED);
        org.assertj.core.api.Assertions.assertThat(result.getStatus())
                .isEqualTo(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.PENDING);
        org.assertj.core.api.Assertions.assertThat(result.getPartnerDeclineReason())
                .contains("Not available this weekend");
        org.assertj.core.api.Assertions.assertThat(result.getPartner()).isNull();

        org.mockito.Mockito.verify(auditService).record(
                org.mockito.ArgumentMatchers.eq(com.manacommunity.api.security.AuditAction.PARTNER_DECLINED),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("SportsEventRegistration"),
                org.mockito.ArgumentMatchers.eq("500"),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()
        );
    }

    @Test
    void respondToPartnerInvitation_unauthorizedPartner_throws() {
        AppUser partnerUser = new AppUser();
        partnerUser.setId(20L);

        com.manacommunity.api.sports.model.SportsEventRegistration reg = com.manacommunity.api.sports.model.SportsEventRegistration.builder()
                .id(500L)
                .partner(partnerUser)
                .status(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.PENDING)
                .partnerConfirmationStatus(com.manacommunity.api.sports.model.SportsEventRegistration.PartnerConfirmationStatus.PENDING)
                .build();

        when(regRepo.findById(500L)).thenReturn(Optional.of(reg));

        assertThatThrownBy(() -> service.respondToPartnerInvitation(500L, 999L, true, null))
                .isInstanceOf(com.manacommunity.api.exception.UnauthorizedActionException.class)
                .hasMessageContaining("not the designated partner");
    }

    @Test
    void respondToPartnerInvitation_alreadyResponded_throws() {
        AppUser partnerUser = new AppUser();
        partnerUser.setId(20L);

        com.manacommunity.api.sports.model.SportsEventRegistration reg = com.manacommunity.api.sports.model.SportsEventRegistration.builder()
                .id(500L)
                .partner(partnerUser)
                .status(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.PENDING)
                .partnerConfirmationStatus(com.manacommunity.api.sports.model.SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED)
                .build();

        when(regRepo.findById(500L)).thenReturn(Optional.of(reg));

        assertThatThrownBy(() -> service.respondToPartnerInvitation(500L, 20L, true, null))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("already been CONFIRMED");
    }

    @Test
    void respondToPartnerInvitation_accept_bothFamilyMembers_notifiesBothHeadsSeparately() {
        AppUser primaryUser = new AppUser();
        primaryUser.setId(10L);
        primaryUser.setFullName("John Smith");
        primaryUser.setBlock("T1");
        primaryUser.setFlatNo("101");

        com.manacommunity.api.user.model.FamilyMember primMember = com.manacommunity.api.user.model.FamilyMember.builder()
                .id(101L)
                .name("Alice Smith")
                .relation("Daughter")
                .user(primaryUser)
                .build();

        AppUser partnerUser = new AppUser();
        partnerUser.setId(20L);
        partnerUser.setFullName("Suresh Sharma");
        partnerUser.setBlock("T2");
        partnerUser.setFlatNo("402");

        com.manacommunity.api.user.model.FamilyMember partnerMember = com.manacommunity.api.user.model.FamilyMember.builder()
                .id(202L)
                .name("Rohan Sharma")
                .relation("Son")
                .user(partnerUser)
                .build();

        SportsEvent event = new SportsEvent();
        event.setId(100L);
        event.setName("Badminton Championship");

        SportsPlayerCategory cat = new SportsPlayerCategory();
        cat.setId(1L);
        cat.setName("Mixed Doubles");

        SportsEventRegistration reg = SportsEventRegistration.builder()
                .id(500L)
                .event(event)
                .category(cat)
                .user(primaryUser)
                .familyMember(primMember)
                .playerName("Alice Smith")
                .relation("Daughter")
                .partner(partnerUser)
                .partnerFamilyMember(partnerMember)
                .status(SportsEventRegistration.RegistrationStatus.PENDING)
                .partnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING)
                .build();

        when(regRepo.findById(500L)).thenReturn(Optional.of(reg));
        when(regRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration result = service.respondToPartnerInvitation(500L, 20L, true, null);

        assertThat(result.getPartnerConfirmationStatus())
                .isEqualTo(SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED);

        // 1. Verify notification sent to Primary Head (John Smith)
        verify(notificationService).createNotification(
                eq(10L),
                eq(com.manacommunity.api.model.NotificationType.PARTNER_CONFIRMED),
                eq(com.manacommunity.api.model.NotificationCategory.SPORTS),
                eq("Doubles Partner Accepted for Alice Smith — Badminton Championship (Mixed Doubles)"),
                contains("Suresh Sharma (Block T2, Flat 402) accepted the partner invitation for their son Rohan Sharma to team up with your daughter Alice Smith for Badminton Championship (Mixed Doubles)."),
                eq("/sports?tab=my-sports"),
                eq(com.manacommunity.api.model.ReferenceType.SPORTS_EVENT),
                eq(100L),
                eq(com.manacommunity.api.model.NotificationPriority.HIGH),
                anyString(),
                any()
        );

        // 2. Verify symmetrical confirmation notification sent to Partner Head (Suresh Sharma)
        verify(notificationService).createNotification(
                eq(20L),
                eq(com.manacommunity.api.model.NotificationType.PARTNER_CONFIRMED),
                eq(com.manacommunity.api.model.NotificationCategory.SPORTS),
                eq("Doubles Partnership Confirmed for Rohan Sharma — Badminton Championship (Mixed Doubles)"),
                contains("You confirmed the doubles partnership for your son Rohan Sharma to team up with John Smith (Block T1, Flat 101)'s daughter Alice Smith for Badminton Championship (Mixed Doubles)."),
                eq("/sports?tab=my-sports"),
                eq(com.manacommunity.api.model.ReferenceType.SPORTS_EVENT),
                eq(100L),
                eq(com.manacommunity.api.model.NotificationPriority.HIGH),
                anyString(),
                any()
        );
    }

    @Test
    void respondToPartnerInvitation_decline_bothFamilyMembers_notifiesPrimaryHeadWithDistinctNames() {
        AppUser primaryUser = new AppUser();
        primaryUser.setId(10L);
        primaryUser.setFullName("John Smith");
        primaryUser.setBlock("T1");
        primaryUser.setFlatNo("101");

        com.manacommunity.api.user.model.FamilyMember primMember = com.manacommunity.api.user.model.FamilyMember.builder()
                .id(101L)
                .name("Alice Smith")
                .relation("Daughter")
                .user(primaryUser)
                .build();

        AppUser partnerUser = new AppUser();
        partnerUser.setId(20L);
        partnerUser.setFullName("Suresh Sharma");
        partnerUser.setBlock("T2");
        partnerUser.setFlatNo("402");

        com.manacommunity.api.user.model.FamilyMember partnerMember = com.manacommunity.api.user.model.FamilyMember.builder()
                .id(202L)
                .name("Rohan Sharma")
                .relation("Son")
                .user(partnerUser)
                .build();

        SportsEvent event = new SportsEvent();
        event.setId(100L);
        event.setName("Badminton Championship");

        SportsEventRegistration reg = SportsEventRegistration.builder()
                .id(500L)
                .event(event)
                .user(primaryUser)
                .familyMember(primMember)
                .playerName("Alice Smith")
                .relation("Daughter")
                .partner(partnerUser)
                .partnerFamilyMember(partnerMember)
                .status(SportsEventRegistration.RegistrationStatus.PENDING)
                .partnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING)
                .build();

        when(regRepo.findById(500L)).thenReturn(Optional.of(reg));
        when(regRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration result = service.respondToPartnerInvitation(500L, 20L, false, "Busy this weekend");

        assertThat(result.getPartnerConfirmationStatus())
                .isEqualTo(SportsEventRegistration.PartnerConfirmationStatus.DECLINED);

        // Verify decline notification to Primary Head
        verify(notificationService).createNotification(
                eq(10L),
                eq(com.manacommunity.api.model.NotificationType.PARTNER_DECLINED),
                eq(com.manacommunity.api.model.NotificationCategory.SPORTS),
                eq("Doubles Partner Declined for Alice Smith — Badminton Championship"),
                contains("Suresh Sharma (Block T2, Flat 402) declined the partner invitation for their son Rohan Sharma to team up with your daughter Alice Smith for Badminton Championship. Reason: Busy this weekend. Alice Smith remains in the Open Pairing Pool and you may nominate another partner."),
                eq("/sports?tab=my-sports"),
                eq(com.manacommunity.api.model.ReferenceType.SPORTS_EVENT),
                eq(100L),
                eq(com.manacommunity.api.model.NotificationPriority.HIGH),
                anyString(),
                any()
        );
    }

    @Test
    void nominatePartner_byAdmin_autoConfirm_confirmsAndNotifiesBothPlayers() {
        AppUser primaryUser = new AppUser();
        primaryUser.setId(10L);
        primaryUser.setFullName("Primary Player");

        AppUser partnerUser = new AppUser();
        partnerUser.setId(20L);
        partnerUser.setFullName("Partner Player");
        partnerUser.setDateOfBirth(java.time.LocalDate.now().minusYears(25));

        SportsEvent event = new SportsEvent();
        event.setId(100L);
        event.setName("Table Tennis Doubles");

        SportsEventRegistration reg = SportsEventRegistration.builder()
                .id(500L)
                .event(event)
                .user(primaryUser)
                .status(SportsEventRegistration.RegistrationStatus.CONFIRMED)
                .matchType(SportsEvent.MatchFormat.DOUBLES)
                .build();

        when(regRepo.findById(500L)).thenReturn(Optional.of(reg));
        when(userRepo.findById(20L)).thenReturn(Optional.of(partnerUser));
        when(regRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Admin (user 999) reassigns partner with autoConfirm = true
        SportsEventRegistration result = service.nominatePartner(500L, 999L, 20L, null, true, true);

        assertThat(result.getPartner()).isEqualTo(partnerUser);
        assertThat(result.getPartnerConfirmationStatus())
                .isEqualTo(SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED);
        assertThat(result.getPartnerConfirmedAt()).isNotNull();

        // Verifies notification sent to primary player
        verify(notificationService).createNotification(
                eq(10L),
                eq(com.manacommunity.api.model.NotificationType.PARTNER_CONFIRMED),
                eq(com.manacommunity.api.model.NotificationCategory.SPORTS),
                contains("Doubles Partner Assigned"),
                contains("Tournament organizers have assigned Partner Player as your doubles partner"),
                eq("/sports?tab=my-sports"),
                eq(com.manacommunity.api.model.ReferenceType.SPORTS_EVENT),
                eq(100L),
                eq(com.manacommunity.api.model.NotificationPriority.NORMAL),
                isNull(),
                isNull()
        );
    }

    @Test
    void withdraw_byPartner_dissolvesPartnershipAndRetainsPrimaryRegistration() {
        AppUser primaryUser = new AppUser();
        primaryUser.setId(10L);
        primaryUser.setFullName("Primary Player");

        AppUser partnerUser = new AppUser();
        partnerUser.setId(20L);
        partnerUser.setFullName("Partner Player");

        com.manacommunity.api.sports.model.SportsEvent event = new com.manacommunity.api.sports.model.SportsEvent();
        event.setId(100L);
        event.setName("Table Tennis Doubles");
        event.setEventDateStart(java.time.LocalDate.now().plusDays(5));

        com.manacommunity.api.sports.model.SportsEventRegistration reg = com.manacommunity.api.sports.model.SportsEventRegistration.builder()
                .id(501L)
                .event(event)
                .user(primaryUser)
                .partner(partnerUser)
                .status(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED)
                .partnerConfirmationStatus(com.manacommunity.api.sports.model.SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED)
                .build();

        when(regRepo.findById(501L)).thenReturn(Optional.of(reg));
        when(regRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Partner withdraws
        service.withdraw(501L, 20L, false, "Unavailable on match day");

        // Verification: partner unlinked, status declined, primary registration retains CONFIRMED
        org.assertj.core.api.Assertions.assertThat(reg.getPartner()).isNull();
        org.assertj.core.api.Assertions.assertThat(reg.getPartnerConfirmationStatus())
                .isEqualTo(com.manacommunity.api.sports.model.SportsEventRegistration.PartnerConfirmationStatus.DECLINED);
        org.assertj.core.api.Assertions.assertThat(reg.getStatus())
                .isEqualTo(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED);
        org.assertj.core.api.Assertions.assertThat(reg.getPartnerDeclineReason())
                .isEqualTo("Unavailable on match day");

        // Primary player notified
        verify(notificationService).createNotification(
                eq(10L),
                eq(com.manacommunity.api.model.NotificationType.PARTNER_DECLINED),
                eq(com.manacommunity.api.model.NotificationCategory.SPORTS),
                contains("Partner Withdrew"),
                contains("Partner Player has withdrawn as doubles partner for you from Table Tennis Doubles"),
                eq("/sports?tab=my-sports"),
                eq(com.manacommunity.api.model.ReferenceType.SPORTS_EVENT),
                eq(100L),
                eq(com.manacommunity.api.model.NotificationPriority.HIGH),
                isNull(),
                isNull()
        );
    }

    @Test
    void withdraw_byUnauthorizedUser_throws() {
        AppUser primaryUser = new AppUser();
        primaryUser.setId(10L);

        AppUser partnerUser = new AppUser();
        partnerUser.setId(20L);

        com.manacommunity.api.sports.model.SportsEventRegistration reg = com.manacommunity.api.sports.model.SportsEventRegistration.builder()
                .id(502L)
                .user(primaryUser)
                .partner(partnerUser)
                .status(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED)
                .build();

        when(regRepo.findById(502L)).thenReturn(Optional.of(reg));

        assertThatThrownBy(() -> service.withdraw(502L, 999L, false, null))
                .isInstanceOf(com.manacommunity.api.exception.UnauthorizedActionException.class)
                .hasMessageContaining("only withdraw your own registration");
    }

    @Test
    void withdraw_whenEventRegistrationIsOpen_allowsWithdrawEvenIfStartDateIsTodayOrPast() {
        AppUser user = new AppUser();
        user.setId(10L);
        user.setFullName("Cricket Player");

        com.manacommunity.api.sports.model.SportsTournament tournament = new com.manacommunity.api.sports.model.SportsTournament();
        tournament.setId(1L);
        tournament.setEventDateStart(java.time.LocalDate.now().minusDays(3));
        tournament.setRegistrationStatus(com.manacommunity.api.sports.model.SportsEventStatus.REGISTRATION_OPEN);

        com.manacommunity.api.sports.model.SportsEvent event = new com.manacommunity.api.sports.model.SportsEvent();
        event.setId(200L);
        event.setName("Cricket Tournament");
        event.setStatus(com.manacommunity.api.sports.model.SportsEventStatus.REGISTRATION_OPEN);
        event.setActive(true);
        event.setTournament(tournament);
        event.setEventDateStart(java.time.LocalDate.now()); // today

        com.manacommunity.api.sports.model.SportsEventRegistration reg = com.manacommunity.api.sports.model.SportsEventRegistration.builder()
                .id(910L)
                .event(event)
                .user(user)
                .status(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.REGISTERED)
                .build();

        when(regRepo.findById(910L)).thenReturn(Optional.of(reg));
        when(regRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.withdraw(910L, 10L, false, "Change of plans");

        org.assertj.core.api.Assertions.assertThat(reg.getStatus())
                .isEqualTo(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.WITHDRAWN);
    }

    @Test
    void withdraw_whenEventIsLiveOrCompleted_blocksWithdrawal() {
        AppUser user = new AppUser();
        user.setId(10L);

        com.manacommunity.api.sports.model.SportsEvent event = new com.manacommunity.api.sports.model.SportsEvent();
        event.setId(201L);
        event.setName("Live Cricket Match");
        event.setStatus(com.manacommunity.api.sports.model.SportsEventStatus.LIVE);

        com.manacommunity.api.sports.model.SportsEventRegistration reg = com.manacommunity.api.sports.model.SportsEventRegistration.builder()
                .id(911L)
                .event(event)
                .user(user)
                .status(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.REGISTERED)
                .build();

        when(regRepo.findById(911L)).thenReturn(Optional.of(reg));

        assertThatThrownBy(() -> service.withdraw(911L, 10L, false, null))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("already started");
    }

    @Test
    void withdraw_whenRegistrationIsClosed_blocksWithdrawal() {
        AppUser user = new AppUser();
        user.setId(10L);

        com.manacommunity.api.sports.model.SportsEvent event = new com.manacommunity.api.sports.model.SportsEvent();
        event.setId(202L);
        event.setName("Closed Volleyball Event");
        event.setStatus(com.manacommunity.api.sports.model.SportsEventStatus.REGISTRATION_CLOSED);

        com.manacommunity.api.sports.model.SportsEventRegistration reg = com.manacommunity.api.sports.model.SportsEventRegistration.builder()
                .id(912L)
                .event(event)
                .user(user)
                .status(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.REGISTERED)
                .build();

        when(regRepo.findById(912L)).thenReturn(Optional.of(reg));

        assertThatThrownBy(() -> service.withdraw(912L, 10L, false, null))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("Registration is closed for this event");
    }

    @Test
    void registerUser_mixedDoubles_mandatoryTrue_rejectsSameGender() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("MIXED_DOUBLES");
        req.setPartnerUserId(30L);
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Badminton");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Mixed Doubles Tournament");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setSport(sport);
        event.setMandatoryMixedDoubles(true);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Male User 1");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.of(1995, 1, 1));

        AppUser partner = new AppUser();
        partner.setId(30L);
        partner.setFullName("Male User 2");
        partner.setGender("MALE");
        partner.setDateOfBirth(LocalDate.of(1996, 1, 1));

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Mixed Doubles Category");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(userRepo.findById(30L)).thenReturn(Optional.of(partner));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("Mixed Doubles requires one Male and one Female player");
    }

    @Test
    void registerUser_mixedDoubles_mandatoryFalse_allowsSameGender() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("MIXED_DOUBLES");
        req.setPartnerUserId(30L);
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Badminton");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Open Mixed Tournament");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setSport(sport);
        event.setMandatoryMixedDoubles(false);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Male User 1");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.of(1995, 1, 1));

        AppUser partner = new AppUser();
        partner.setId(30L);
        partner.setFullName("Male User 2");
        partner.setGender("MALE");
        partner.setDateOfBirth(LocalDate.of(1996, 1, 1));

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Mixed Doubles Category");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(userRepo.findById(30L)).thenReturn(Optional.of(partner));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration saved = service.registerUser(req, 2L);
        org.assertj.core.api.Assertions.assertThat(saved).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getPartner()).isEqualTo(partner);
    }

    @Test
    void registerUser_historicalAgeConflict_blocksJuniorRegistrationForPriorAdult() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Cricket");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Youth Cricket Cup");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setMinAge(8);
        event.setMaxAge(18);
        event.setSport(sport);

        // User currently claiming to be 10 years old
        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Adult Turned Kid");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.now().minusYears(10));

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Cricket Youth (8 - 18)");
        category.setMinAge(8);
        category.setMaxAge(18);

        // Historical registration with age 33
        com.manacommunity.api.sports.model.SportsEvent pastEvent = new com.manacommunity.api.sports.model.SportsEvent();
        pastEvent.setName("Summer Cricket Cup 2025");
        com.manacommunity.api.sports.model.SportsEventRegistration pastReg = new com.manacommunity.api.sports.model.SportsEventRegistration();
        pastReg.setEvent(pastEvent);
        pastReg.setAge(33);

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.findByUserId(2L)).thenReturn(List.of(pastReg));
        when(regRepo.existsByUserIdAndAgeGreaterThanEqual(2L, 18)).thenReturn(true);

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("Age conflict detected: Historical records show prior participation in Adult categories");
    }

    @Test
    void registerUser_familyMember_successWithChildAge() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("parent@example.com");
        req.setFamilyMemberId(100L);

        SportsMeta sport = new SportsMeta();
        sport.setName("Cricket");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Youth Cricket Cup");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setMinAge(8);
        event.setMaxAge(18);
        event.setSport(sport);

        // Parent user (35 yrs)
        AppUser parent = new AppUser();
        parent.setId(2L);
        parent.setFullName("Sandeep Parent");
        parent.setEmail("parent@example.com");
        parent.setFlatNo("B-402");
        parent.setDateOfBirth(LocalDate.now().minusYears(35));

        // Child family member (10 yrs)
        com.manacommunity.api.user.model.FamilyMember child = com.manacommunity.api.user.model.FamilyMember.builder()
                .id(100L)
                .user(parent)
                .name("Aarav Child")
                .relation("Son")
                .gender("MALE")
                .dob(LocalDate.now().minusYears(10).toString())
                .age(10)
                .build();

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Cricket Youth (8 - 18)");
        category.setMinAge(8);
        category.setMaxAge(18);

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(parent));
        when(familyMemberRepository.findByIdAndUserId(100L, 2L)).thenReturn(Optional.of(child));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration saved = service.registerUser(req, 2L);
        org.assertj.core.api.Assertions.assertThat(saved).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getPlayerName()).isEqualTo("Aarav Child");
        org.assertj.core.api.Assertions.assertThat(saved.getAge()).isEqualTo(10);
        org.assertj.core.api.Assertions.assertThat(saved.getRelation()).isEqualTo("Son");
        org.assertj.core.api.Assertions.assertThat(saved.getFamilyMember()).isEqualTo(child);
    }

    @Test
    void registerUser_familyMember_alreadyRegistered_throwsException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("parent@example.com");
        req.setFamilyMemberId(100L);

        SportsMeta sport = new SportsMeta();
        sport.setName("Cricket");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Youth Cricket Cup");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setMinAge(8);
        event.setMaxAge(18);
        event.setSport(sport);

        AppUser parent = new AppUser();
        parent.setId(2L);
        parent.setFullName("Sandeep Parent");
        parent.setEmail("parent@example.com");
        parent.setFlatNo("B-402");
        parent.setDateOfBirth(LocalDate.now().minusYears(35));

        com.manacommunity.api.user.model.FamilyMember child = com.manacommunity.api.user.model.FamilyMember.builder()
                .id(100L)
                .user(parent)
                .name("Aarav Child")
                .relation("Son")
                .gender("MALE")
                .dob(LocalDate.now().minusYears(10).toString())
                .age(10)
                .build();

        com.manacommunity.api.sports.model.SportsPlayerCategory cat = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        cat.setId(10L);
        cat.setName("Junior Boys");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(parent));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(cat));
        when(familyMemberRepository.findByIdAndUserId(100L, 2L)).thenReturn(Optional.of(child));
        when(regRepo.existsByEventIdAndFamilyMemberIdAndMatchTypeAndStatusIn(
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.eq(100L),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyList())).thenReturn(true);

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.AlreadyRegisteredException.class)
                .hasMessageContaining("Aarav Child (Son) has already been registered for this event");
    }

    @Test
    void registerUser_missingDateOfBirth_throwsInvalidInputException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("player@example.com");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Summer League");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("User No DOB");
        user.setGender("MALE");
        user.setDateOfBirth(null);

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("Please update your Date of Birth in your Profile");
    }

    @Test
    void registerUser_missingGender_throwsInvalidInputException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("player@example.com");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Summer League");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("User No Gender");
        user.setGender(null);
        user.setDateOfBirth(LocalDate.of(1995, 5, 20));

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("Please update your Gender in your Profile");
    }

    @Test
    void registerUser_missingBothGenderAndDob_throwsInvalidInputException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("player@example.com");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Summer League");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("User Incomplete");
        user.setGender(null);
        user.setDateOfBirth(null);

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("Please update your Gender and Date of Birth in your Profile");
    }

    @Test
    void registerUser_familyMember_withPartnerFamilyMember_success() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("DOUBLES");
        req.setEmail("parent@example.com");
        req.setFamilyMemberId(100L);
        req.setPartnerFamilyMemberId(200L);

        SportsMeta sport = new SportsMeta();
        sport.setName("Badminton");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Junior Badminton Cup");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setMinAge(4);
        event.setMaxAge(18);
        event.setSport(sport);

        AppUser parent1 = new AppUser();
        parent1.setId(2L);
        parent1.setFullName("Parent One");
        parent1.setDateOfBirth(LocalDate.of(1988, 1, 1));

        AppUser parent2 = new AppUser();
        parent2.setId(5L);
        parent2.setFullName("Parent Two");
        parent2.setDateOfBirth(LocalDate.of(1989, 1, 1));

        com.manacommunity.api.user.model.FamilyMember child1 = com.manacommunity.api.user.model.FamilyMember.builder()
                .id(100L)
                .user(parent1)
                .name("Aarav Child")
                .relation("Son")
                .gender("MALE")
                .age(10)
                .build();

        com.manacommunity.api.user.model.FamilyMember child2 = com.manacommunity.api.user.model.FamilyMember.builder()
                .id(200L)
                .user(parent2)
                .name("Rohan Partner Child")
                .relation("Son")
                .gender("MALE")
                .age(11)
                .build();

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Badminton Boys Under 12");
        category.setMinAge(4);
        category.setMaxAge(11);

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(parent1));
        when(familyMemberRepository.findByIdAndUserId(100L, 2L)).thenReturn(Optional.of(child1));
        when(familyMemberRepository.findById(200L)).thenReturn(Optional.of(child2));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration saved = service.registerUser(req, 2L);
        org.assertj.core.api.Assertions.assertThat(saved).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getFamilyMember()).isEqualTo(child1);
        org.assertj.core.api.Assertions.assertThat(saved.getPartnerFamilyMember()).isEqualTo(child2);
        org.assertj.core.api.Assertions.assertThat(saved.getPartner()).isEqualTo(parent2);
    }

    @Test
    void registerUser_partnerOverageForCategory_throwsAgeMismatchException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("DOUBLES");
        req.setPartnerUserId(30L);
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Badminton");

        // Tournament allows 4 to 100
        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Badminton Open Tournament");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setMinAge(4);
        event.setMaxAge(100);
        event.setSport(sport);

        // Primary player is 10
        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Junior Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.now().minusYears(10));

        // Partner is 25 (adult)
        AppUser partner = new AppUser();
        partner.setId(30L);
        partner.setFullName("Adult Partner");
        partner.setGender("MALE");
        partner.setDateOfBirth(LocalDate.now().minusYears(25));

        // Category is strictly Under 12 (4-11)
        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Badminton Boys Under 12");
        category.setMinAge(4);
        category.setMaxAge(11);

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(userRepo.findById(30L)).thenReturn(Optional.of(partner));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.AgeMismatchException.class)
                .hasMessageContaining("Badminton Boys Under 12 (Partner)");
    }

    @Test
    void registerUser_mensDoubles_rejectsFemalePartner() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("DOUBLES");
        req.setPartnerUserId(30L);
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Badminton");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Badminton Championship");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setSport(sport);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Male Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.of(1995, 1, 1));

        AppUser partner = new AppUser();
        partner.setId(30L);
        partner.setFullName("Female Partner");
        partner.setGender("FEMALE");
        partner.setDateOfBirth(LocalDate.of(1996, 1, 1));

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Badminton Men");
        category.setGender("MALE");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(userRepo.findById(30L)).thenReturn(Optional.of(partner));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("Badminton Men requires both players to be Male");
    }

    @Test
    void registerUser_openDoubles_allowsAnyGenderCombination() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("DOUBLES");
        req.setPartnerUserId(30L);
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Carroms");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Carroms Open Doubles");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setSport(sport);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Male Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.of(1995, 1, 1));

        AppUser partner = new AppUser();
        partner.setId(30L);
        partner.setFullName("Female Partner");
        partner.setGender("FEMALE");
        partner.setDateOfBirth(LocalDate.of(1996, 1, 1));

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Carroms Open Doubles (15+)");
        category.setGender("ALL");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(userRepo.findById(30L)).thenReturn(Optional.of(partner));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration saved = service.registerUser(req, 2L);
        org.assertj.core.api.Assertions.assertThat(saved).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getPartner()).isEqualTo(partner);
    }

    @Test
    void registerUser_ageOutsideCategoryLimits_throwsAgeMismatchException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("junior@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Badminton");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Badminton Junior Tournament");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setSport(sport);
        event.setMinAge(5);
        event.setMaxAge(60);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Senior Player");
        user.setGender("MALE");
        // User is 25 years old
        user.setDateOfBirth(LocalDate.now().minusYears(25));

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Under 14 Boys");
        category.setMinAge(6);
        category.setMaxAge(14);
        category.setGender("MALE");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.AgeMismatchException.class)
                .hasMessageContaining("Under 14 Boys")
                .hasMessageContaining("Required age: 6");
    }

    @Test
    void registerUser_categoryNotEligibleForEvent_throwsInvalidInputException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(20L);
        req.setMatchType("SINGLES");
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Badminton");

        com.manacommunity.api.sports.model.SportsPlayerCategory eventCategory = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        eventCategory.setId(10L);
        eventCategory.setName("Adults Men (18-40)");

        com.manacommunity.api.sports.model.SportsPlayerCategory otherCategory = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        otherCategory.setId(20L);
        otherCategory.setName("Veterans (50+)");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Badminton Adults Only");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setSport(sport);
        event.setCategories(java.util.Set.of(eventCategory));

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Adult Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.now().minusYears(25));

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(20L)).thenReturn(Optional.of(otherCategory));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("not eligible for event");
    }

    @Test
    void registerUser_partnerMissingDob_throwsInvalidInputException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("DOUBLES");
        req.setPartnerUserId(30L);
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Tennis");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Tennis Doubles");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setSport(sport);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Primary Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.of(1995, 1, 1));

        AppUser partner = new AppUser();
        partner.setId(30L);
        partner.setFullName("Partner Without DOB");
        partner.setGender("MALE");
        partner.setDateOfBirth(null); // Missing DOB

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Men Doubles (18+)");
        category.setMinAge(18);
        category.setMaxAge(60);

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(userRepo.findById(30L)).thenReturn(Optional.of(partner));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class)
                .hasMessageContaining("must update their Date of Birth");
    }

    @Test
    void registerUser_playingUpInHigherAgeCategory_succeeds() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("youngpro@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Badminton");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Badminton Open Youth Championship");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setSport(sport);
        event.setAllowHigherAgeCategory(true);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Young Prodigy");
        user.setGender("MALE");
        // User is 12 years old
        user.setDateOfBirth(LocalDate.now().minusYears(12));

        // Category is U16 (minAge 14, maxAge 16)
        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(10L);
        category.setName("Under 16 Boys");
        category.setMinAge(14);
        category.setMaxAge(16);
        category.setGender("MALE");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.findByUserId(2L)).thenReturn(List.of());
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration saved = service.registerUser(req, 2L);
        org.assertj.core.api.Assertions.assertThat(saved).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getAge()).isEqualTo(12);
        org.assertj.core.api.Assertions.assertThat(saved.getCategory().getName()).isEqualTo("Under 16 Boys");
    }

    @Test
    void registerUser_optionB_duplicateSameMatchFormatInSameTournament_isBlocked() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(2L);
        req.setCategoryId(20L);
        req.setMatchType("SINGLES");
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setId(5L);
        sport.setName("Badminton");

        SportsTournament tournament = new SportsTournament();
        tournament.setId(100L);
        tournament.setName("Badminton Annual Tournament");

        // Event 2: U16 Singles in Tournament 100
        SportsEvent event2 = new SportsEvent();
        event2.setId(2L);
        event2.setName("Badminton U16 Singles");
        event2.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event2.setSport(sport);
        event2.setTournament(tournament);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Multi Category Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.now().minusYears(14));

        com.manacommunity.api.sports.model.SportsPlayerCategory category2 = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category2.setId(20L);
        category2.setName("Under 16 Boys");
        category2.setMinAge(14);
        category2.setMaxAge(16);
        category2.setGender("MALE");

        // Existing registration in Event 1 (U14 Singles) for the SAME tournament and SAME format (SINGLES)
        SportsEvent event1 = new SportsEvent();
        event1.setId(1L);
        event1.setName("Badminton U14 Singles");
        event1.setSport(sport);
        event1.setTournament(tournament);

        com.manacommunity.api.sports.model.SportsPlayerCategory category1 = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category1.setName("Under 14 Boys");

        com.manacommunity.api.sports.model.SportsEventRegistration existingReg = new com.manacommunity.api.sports.model.SportsEventRegistration();
        existingReg.setEvent(event1);
        existingReg.setCategory(category1);
        existingReg.setMatchType(SportsEvent.MatchFormat.SINGLES);
        existingReg.setStatus(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED);

        when(eventRepo.findById(2L)).thenReturn(Optional.of(event2));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(20L)).thenReturn(Optional.of(category2));
        when(regRepo.findByEventId(2L)).thenReturn(List.of());
        when(regRepo.findByUserId(2L)).thenReturn(List.of(existingReg));

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(com.manacommunity.api.exception.AlreadyRegisteredException.class)
                .hasMessageContaining("already registered for Badminton SINGLES in 'Badminton U14 Singles'")
                .hasMessageContaining("cannot enter multiple age categories of the same match format");
    }

    @Test
    void registerUser_optionB_differentMatchFormatsInSameTournament_isAllowed() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(2L);
        req.setCategoryId(20L);
        req.setMatchType("DOUBLES");
        req.setPartnerUserId(30L);
        req.setEmail("player@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setId(5L);
        sport.setName("Badminton");

        SportsTournament tournament = new SportsTournament();
        tournament.setId(100L);
        tournament.setName("Badminton Annual Tournament");

        // Event 2: Doubles in Tournament 100
        SportsEvent event2 = new SportsEvent();
        event2.setId(2L);
        event2.setName("Badminton Open Doubles");
        event2.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event2.setSport(sport);
        event2.setTournament(tournament);
        event2.setAllowMultipleCategories(true);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Multi Format Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.now().minusYears(20));

        AppUser partner = new AppUser();
        partner.setId(30L);
        partner.setFullName("Partner Player");
        partner.setGender("MALE");
        partner.setDateOfBirth(LocalDate.now().minusYears(22));

        com.manacommunity.api.sports.model.SportsPlayerCategory category2 = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category2.setId(20L);
        category2.setName("Open Doubles");
        category2.setMinAge(16);
        category2.setMaxAge(50);
        category2.setGender("ALL");

        // Existing registration in Event 1: SINGLES format in same tournament
        SportsEvent event1 = new SportsEvent();
        event1.setId(1L);
        event1.setName("Badminton Men Singles");
        event1.setSport(sport);
        event1.setTournament(tournament);

        com.manacommunity.api.sports.model.SportsEventRegistration existingReg = new com.manacommunity.api.sports.model.SportsEventRegistration();
        existingReg.setEvent(event1);
        existingReg.setMatchType(SportsEvent.MatchFormat.SINGLES);
        existingReg.setStatus(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED);

        when(eventRepo.findById(2L)).thenReturn(Optional.of(event2));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(anyString());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(userRepo.findById(30L)).thenReturn(Optional.of(partner));
        when(categoryRepo.findById(20L)).thenReturn(Optional.of(category2));
        when(regRepo.findByEventId(2L)).thenReturn(List.of());
        when(regRepo.findByUserId(2L)).thenReturn(List.of(existingReg));
        when(regRepo.findByUserId(30L)).thenReturn(List.of());
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration saved = service.registerUser(req, 2L);
        org.assertj.core.api.Assertions.assertThat(saved).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getMatchType()).isEqualTo(SportsEvent.MatchFormat.DOUBLES);
        org.assertj.core.api.Assertions.assertThat(saved.getPartner()).isEqualTo(partner);
    }

    @Test
    void registerUser_withFormatId_setsFormatAndMatchTypeOnRegistration() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(5L);
        req.setCategoryId(15L);
        req.setFormatId(101L);
        req.setPlayerName("Format Tester");
        req.setAge(25);

        SportsEvent event = new SportsEvent();
        event.setId(5L);
        event.setName("Table Tennis Open");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        SportsMeta sport = new SportsMeta();
        sport.setId(2L);
        sport.setName("Table Tennis");
        event.setSport(sport);

        com.manacommunity.api.sports.model.SportsEventFormat eventFormat = com.manacommunity.api.sports.model.SportsEventFormat.builder()
                .id(101L)
                .event(event)
                .format(SportsEvent.MatchFormat.SINGLES)
                .build();
        event.setEventFormats(List.of(eventFormat));

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Format Tester");
        user.setGender("MALE");
        user.setEmail("tester@gmail.com");
        user.setDateOfBirth(LocalDate.now().minusYears(25));

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(15L);
        category.setName("Men Singles");
        category.setMinAge(18);
        category.setMaxAge(60);
        category.setGender("MALE");

        when(eventRepo.findById(5L)).thenReturn(Optional.of(event));
        when(formatRepo.findById(101L)).thenReturn(Optional.of(eventFormat));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(org.mockito.ArgumentMatchers.any());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(15L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(5L)).thenReturn(List.of());
        when(regRepo.findByUserId(2L)).thenReturn(List.of());
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration saved = service.registerUser(req, 2L);
        org.assertj.core.api.Assertions.assertThat(saved).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getMatchType()).isEqualTo(SportsEvent.MatchFormat.SINGLES);
        org.assertj.core.api.Assertions.assertThat(saved.getEventFormat()).isEqualTo(eventFormat);
        org.assertj.core.api.Assertions.assertThat(saved.getEventFormat().getId()).isEqualTo(101L);
    }

    @Test
    void registerUser_allowsDoublesRegistrationWhenAlreadyRegisteredForSingles() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(5L);
        req.setCategoryId(15L);
        req.setMatchType("DOUBLES");
        req.setPlayerName("Mady");
        req.setEmail("mady@gmail.com");
        req.setFlatNumber("Block D, Flat 107");
        req.setPartnerUserId(3L);

        SportsEvent event = new SportsEvent();
        event.setId(5L);
        event.setName("Badminton Championship 2026");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        SportsMeta sport = new SportsMeta();
        sport.setId(2L);
        sport.setName("Badminton");
        event.setSport(sport);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Mady");
        user.setGender("MALE");
        user.setEmail("mady@gmail.com");
        user.setFlatNo("Block D, Flat 107");
        user.setDateOfBirth(LocalDate.now().minusYears(28));

        AppUser partner = new AppUser();
        partner.setId(3L);
        partner.setFullName("John Partner");
        partner.setGender("MALE");
        partner.setEmail("john@gmail.com");
        partner.setFlatNo("Block A, Flat 201");
        partner.setDateOfBirth(LocalDate.now().minusYears(29));

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(15L);
        category.setName("Men Open");
        category.setMinAge(18);
        category.setMaxAge(60);
        category.setGender("MALE");

        when(eventRepo.findById(5L)).thenReturn(Optional.of(event));
        doNothing().when(recaptchaService).verify(null, null);
        doNothing().when(otpService).assertEmailVerified(org.mockito.ArgumentMatchers.any());
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(userRepo.findById(3L)).thenReturn(Optional.of(partner));
        when(categoryRepo.findById(15L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(5L)).thenReturn(List.of());
        when(regRepo.findByUserId(2L)).thenReturn(List.of());
        when(regRepo.findByUserId(3L)).thenReturn(List.of());

        // Ensure duplicate check for DOUBLES returns false (even if user is registered for SINGLES)
        when(regRepo.existsDuplicateRegistration(5L, "Mady", "mady@gmail.com", "Block D, Flat 107", SportsEvent.MatchFormat.DOUBLES))
                .thenReturn(false);
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        com.manacommunity.api.sports.model.SportsEventRegistration saved = service.registerUser(req, 2L);
        org.assertj.core.api.Assertions.assertThat(saved).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getMatchType()).isEqualTo(SportsEvent.MatchFormat.DOUBLES);
        org.assertj.core.api.Assertions.assertThat(saved.getPartner().getId()).isEqualTo(3L);
    }

    @Test
    void registerUser_autoConfirmsSameHouseholdFamilyMemberPartner() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(6L);
        req.setCategoryId(20L);
        req.setMatchType("DOUBLES");
        req.setPartnerFamilyMemberId(101L);

        SportsEvent event = new SportsEvent();
        event.setId(6L);
        event.setName("Badminton Doubles");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        SportsMeta sport = new SportsMeta();
        sport.setId(2L);
        sport.setName("Badminton");
        event.setSport(sport);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Parent Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.now().minusYears(35));

        com.manacommunity.api.user.model.FamilyMember child = new com.manacommunity.api.user.model.FamilyMember();
        child.setId(101L);
        child.setUser(user); // same household
        child.setName("Child Player");
        child.setGender("MALE");
        child.setRelation("Son");
        child.setDob(LocalDate.now().minusYears(10).toString());

        SportsPlayerCategory cat = new SportsPlayerCategory();
        cat.setId(20L);
        cat.setName("Open Doubles");
        cat.setMinAge(5);
        cat.setMaxAge(70);
        cat.setGender("ALL");

        when(eventRepo.findById(6L)).thenReturn(Optional.of(event));
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(20L)).thenReturn(Optional.of(cat));
        when(familyMemberRepository.findById(101L)).thenReturn(Optional.of(child));
        when(regRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration saved = service.registerUser(req, 2L);
        org.assertj.core.api.Assertions.assertThat(saved).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getPartnerConfirmationStatus())
                .isEqualTo(SportsEventRegistration.PartnerConfirmationStatus.CONFIRMED);
        org.assertj.core.api.Assertions.assertThat(saved.getPartnerConfirmedAt()).isNotNull();
    }

    @Test
    void respondToPartnerInvitation_onDecline_dissolvesPartner_andRetainsConfirmedInOpenPool() {
        SportsEvent event = new SportsEvent();
        event.setId(7L);
        event.setName("Tennis Doubles");

        AppUser primary = new AppUser();
        primary.setId(10L);
        primary.setFullName("Primary Registrant");

        AppUser partner = new AppUser();
        partner.setId(11L);
        partner.setFullName("Partner Player");

        SportsEventRegistration reg = new SportsEventRegistration();
        reg.setId(201L);
        reg.setEvent(event);
        reg.setUser(primary);
        reg.setPartner(partner);
        reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING);
        reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
        reg.setMatchType(SportsEvent.MatchFormat.DOUBLES);

        when(regRepo.findById(201L)).thenReturn(Optional.of(reg));
        when(regRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration result = service.respondToPartnerInvitation(201L, 11L, false, "Busy with work");
        org.assertj.core.api.Assertions.assertThat(result.getPartner()).isNull();
        org.assertj.core.api.Assertions.assertThat(result.getPartnerFamilyMember()).isNull();
        org.assertj.core.api.Assertions.assertThat(result.getPartnerConfirmationStatus())
                .isEqualTo(SportsEventRegistration.PartnerConfirmationStatus.DECLINED);
        org.assertj.core.api.Assertions.assertThat(result.getPartnerDeclineReason()).isEqualTo("Busy with work");
        org.assertj.core.api.Assertions.assertThat(result.getStatus())
                .isEqualTo(SportsEventRegistration.RegistrationStatus.CONFIRMED);
    }

    @Test
    void respondToPartnerInvitation_onAccept_blocksIfPartnerAlreadyRegistered() {
        SportsEvent event = new SportsEvent();
        event.setId(8L);
        event.setName("Table Tennis Doubles");

        AppUser primary = new AppUser();
        primary.setId(20L);
        primary.setFullName("TT Player 1");

        AppUser partner = new AppUser();
        partner.setId(21L);
        partner.setFullName("TT Player 2");

        SportsEventRegistration reg = new SportsEventRegistration();
        reg.setId(301L);
        reg.setEvent(event);
        reg.setUser(primary);
        reg.setPartner(partner);
        reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING);
        reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
        reg.setMatchType(SportsEvent.MatchFormat.DOUBLES);

        when(regRepo.findById(301L)).thenReturn(Optional.of(reg));
        when(regRepo.existsByEventIdAndUserIdAndMatchTypeAndStatusIn(eq(8L), eq(21L), eq(SportsEvent.MatchFormat.DOUBLES), any()))
                .thenReturn(true);

        assertThatThrownBy(() -> service.respondToPartnerInvitation(301L, 21L, true, null))
                .isInstanceOf(com.manacommunity.api.exception.AlreadyRegisteredException.class)
                .hasMessageContaining("already registered");
    }

    @Test
    void nominatePartner_switchesToOpenPool_whenPartnerIsNull() {
        SportsEvent event = new SportsEvent();
        event.setId(9L);
        event.setName("Badminton Doubles");

        AppUser primary = new AppUser();
        primary.setId(30L);
        primary.setFullName("Primary User");

        AppUser oldPartner = new AppUser();
        oldPartner.setId(31L);

        SportsEventRegistration reg = new SportsEventRegistration();
        reg.setId(401L);
        reg.setEvent(event);
        reg.setUser(primary);
        reg.setPartner(oldPartner);
        reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING);
        reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
        reg.setMatchType(SportsEvent.MatchFormat.DOUBLES);

        when(regRepo.findById(401L)).thenReturn(Optional.of(reg));
        when(regRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration result = service.nominatePartner(401L, 30L, null, null);
        org.assertj.core.api.Assertions.assertThat(result.getPartner()).isNull();
        org.assertj.core.api.Assertions.assertThat(result.getPartnerConfirmationStatus()).isNull();
        org.assertj.core.api.Assertions.assertThat(result.getStatus()).isEqualTo(SportsEventRegistration.RegistrationStatus.CONFIRMED);
    }

    @Test
    void nominatePartner_sendsInvitation_forExternalPartner() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Squash Doubles");

        AppUser primary = new AppUser();
        primary.setId(40L);
        primary.setFullName("Primary User");
        primary.setGender("MALE");

        AppUser newPartner = new AppUser();
        newPartner.setId(41L);
        newPartner.setFullName("New Partner");
        newPartner.setGender("MALE");
        newPartner.setDateOfBirth(LocalDate.now().minusYears(25));

        SportsPlayerCategory category = new SportsPlayerCategory();
        category.setId(50L);
        category.setName("Men Open Doubles");
        category.setMinAge(18);
        category.setMaxAge(60);
        category.setGender("MALE");

        SportsEventRegistration reg = new SportsEventRegistration();
        reg.setId(501L);
        reg.setEvent(event);
        reg.setCategory(category);
        reg.setUser(primary);
        reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
        reg.setMatchType(SportsEvent.MatchFormat.DOUBLES);

        when(regRepo.findById(501L)).thenReturn(Optional.of(reg));
        when(userRepo.findById(41L)).thenReturn(Optional.of(newPartner));
        when(regRepo.existsOtherActivePartnerByUserId(eq(10L), eq(501L), eq(41L), eq(SportsEvent.MatchFormat.DOUBLES), any()))
                .thenReturn(false);
        when(regRepo.existsByEventIdAndUserIdAndMatchTypeAndStatusIn(eq(10L), eq(41L), eq(SportsEvent.MatchFormat.DOUBLES), any()))
                .thenReturn(false);
        when(regRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration result = service.nominatePartner(501L, 40L, 41L, null);
        org.assertj.core.api.Assertions.assertThat(result.getPartner()).isNotNull();
        org.assertj.core.api.Assertions.assertThat(result.getPartner().getId()).isEqualTo(41L);
        org.assertj.core.api.Assertions.assertThat(result.getPartnerConfirmationStatus())
                .isEqualTo(SportsEventRegistration.PartnerConfirmationStatus.PENDING);
    }

    @Test
    void confirmRegistration_createsDistinctAuctionPlayersForUserAndFamilyMember() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Emperia Cricket Carnival");

        AppUser parent = new AppUser();
        parent.setId(50L);
        parent.setFullName("Amit Sharma");

        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(100L)
                .event(event)
                .basePrice(1000)
                .build();

        when(auctionConfigRepo.findByEventId(10L)).thenReturn(Optional.of(config));

        // 1. Parent's own registration confirmation
        SportsEventRegistration parentReg = new SportsEventRegistration();
        parentReg.setId(201L);
        parentReg.setEvent(event);
        parentReg.setUser(parent);
        parentReg.setPlayerName(null);
        parentReg.setRole("Batsman");
        parentReg.setStatus(SportsEventRegistration.RegistrationStatus.PENDING);

        when(regRepo.findById(201L)).thenReturn(Optional.of(parentReg));
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        SportsAuctionPlayer parentPlayer = SportsAuctionPlayer.builder()
                .id(1L)
                .config(config)
                .user(parent)
                .playerName("Amit Sharma")
                .status(SportsAuctionPlayer.PlayerStatus.QUEUED)
                .build();

        when(playerRepo.findByConfigId(100L)).thenReturn(java.util.Collections.emptyList());
        when(playerRepo.countByConfigId(100L)).thenReturn(0L);

        service.confirmRegistration(201L);

        org.mockito.ArgumentCaptor<SportsAuctionPlayer> captor = org.mockito.ArgumentCaptor.forClass(SportsAuctionPlayer.class);
        verify(playerRepo).save(captor.capture());
        assertThat(captor.getValue().getPlayerName()).isEqualTo("Amit Sharma");
        assertThat(captor.getValue().getUser().getId()).isEqualTo(50L);

        // 2. Family member (child) registration confirmation under same parent user
        com.manacommunity.api.user.model.FamilyMember childMember = new com.manacommunity.api.user.model.FamilyMember();
        childMember.setId(77L);
        childMember.setName("Rohan Sharma");

        SportsEventRegistration childReg = new SportsEventRegistration();
        childReg.setId(202L);
        childReg.setEvent(event);
        childReg.setUser(parent);
        childReg.setFamilyMember(childMember);
        childReg.setPlayerName("Rohan Sharma");
        childReg.setRole("Bowler");
        childReg.setStatus(SportsEventRegistration.RegistrationStatus.PENDING);

        when(regRepo.findById(202L)).thenReturn(Optional.of(childReg));
        when(playerRepo.findByConfigId(100L)).thenReturn(List.of(parentPlayer));
        when(playerRepo.countByConfigId(100L)).thenReturn(1L);

        service.confirmRegistration(202L);

        verify(playerRepo, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getValue().getPlayerName()).isEqualTo("Rohan Sharma");
        assertThat(captor.getValue().getUser().getId()).isEqualTo(50L);
        assertThat(captor.getValue().getCategory()).isEqualTo("Bowler");
    }

    @Test
    void withdrawRegistration_removesFamilyMemberAuctionPlayerWhileKeepingParent() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Emperia Cricket Carnival");

        AppUser parent = new AppUser();
        parent.setId(50L);
        parent.setFullName("Amit Sharma");

        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(100L)
                .event(event)
                .build();

        SportsAuctionPlayer parentPlayer = SportsAuctionPlayer.builder()
                .id(1L)
                .config(config)
                .user(parent)
                .playerName("Amit Sharma")
                .status(SportsAuctionPlayer.PlayerStatus.QUEUED)
                .build();

        SportsAuctionPlayer childPlayer = SportsAuctionPlayer.builder()
                .id(2L)
                .config(config)
                .user(parent)
                .playerName("Rohan Sharma")
                .status(SportsAuctionPlayer.PlayerStatus.QUEUED)
                .build();

        when(auctionConfigRepo.findByEventId(10L)).thenReturn(Optional.of(config));
        when(playerRepo.findByConfigId(100L)).thenReturn(List.of(parentPlayer, childPlayer));

        com.manacommunity.api.user.model.FamilyMember childMember = new com.manacommunity.api.user.model.FamilyMember();
        childMember.setId(77L);
        childMember.setName("Rohan Sharma");
        childMember.setUser(parent);

        SportsEventRegistration childReg = new SportsEventRegistration();
        childReg.setId(301L);
        childReg.setEvent(event);
        childReg.setUser(parent);
        childReg.setFamilyMember(childMember);
        childReg.setPlayerName("Rohan Sharma");
        childReg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);

        when(regRepo.findById(301L)).thenReturn(Optional.of(childReg));
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        service.withdraw(301L, 50L, false, "Schedule clash");

        verify(playerRepo).delete(childPlayer);
        org.mockito.Mockito.verify(playerRepo, org.mockito.Mockito.never()).delete(parentPlayer);
        assertThat(childReg.getStatus()).isEqualTo(SportsEventRegistration.RegistrationStatus.WITHDRAWN);
    }

    @Test
    void withdrawRegistration_blocksWhenAuctionPlayerIsAlreadySold() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Emperia Cricket Carnival");

        AppUser parent = new AppUser();
        parent.setId(50L);
        parent.setFullName("Amit Sharma");

        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(100L)
                .event(event)
                .build();

        SportsAuctionPlayer childPlayer = SportsAuctionPlayer.builder()
                .id(2L)
                .config(config)
                .user(parent)
                .playerName("Rohan Sharma")
                .status(SportsAuctionPlayer.PlayerStatus.SOLD)
                .build();

        when(auctionConfigRepo.findByEventId(10L)).thenReturn(Optional.of(config));
        when(playerRepo.findByConfigId(100L)).thenReturn(List.of(childPlayer));

        SportsEventRegistration childReg = new SportsEventRegistration();
        childReg.setId(302L);
        childReg.setEvent(event);
        childReg.setUser(parent);
        childReg.setPlayerName("Rohan Sharma");
        childReg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);

        when(regRepo.findById(302L)).thenReturn(Optional.of(childReg));

        assertThatThrownBy(() -> service.withdraw(302L, 50L, false, "Withdrawing sold player"))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("already part of the auction (sold)");

        org.mockito.Mockito.verify(playerRepo, org.mockito.Mockito.never()).delete(any());
    }

    @Test
    void nominateCaptain_setsOwnerNameAndDefaultTeamNameUsingResolvedCaptainName() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Emperia Cricket Carnival");
        event.setCaptainNominationOpen(true);

        AppUser parent = new AppUser();
        parent.setId(50L);
        parent.setFullName("Amit Sharma");

        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(100L)
                .event(event)
                .budgetPerTeam(50000L)
                .build();

        when(auctionConfigRepo.findByEventId(10L)).thenReturn(Optional.of(config));
        when(auctionTeamRepo.findByConfigIdAndOwnerUserId(100L, 50L)).thenReturn(Optional.empty());
        when(auctionTeamRepo.save(any(SportsAuctionTeam.class))).thenAnswer(i -> {
            SportsAuctionTeam t = i.getArgument(0);
            t.setId(88L);
            return t;
        });

        SportsEventRegistration childReg = new SportsEventRegistration();
        childReg.setId(401L);
        childReg.setEvent(event);
        childReg.setUser(parent);
        childReg.setPlayerName("Rohan Sharma");

        when(regRepo.findById(401L)).thenReturn(Optional.of(childReg));
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration result = service.nominateCaptain(401L, 50L, false, true, null);

        org.mockito.ArgumentCaptor<SportsAuctionTeam> teamCaptor = org.mockito.ArgumentCaptor.forClass(SportsAuctionTeam.class);
        verify(auctionTeamRepo).save(teamCaptor.capture());

        assertThat(teamCaptor.getValue().getOwnerName()).isEqualTo("Rohan Sharma");
        assertThat(teamCaptor.getValue().getTeamName()).isEqualTo("Rohan Sharma's Team");
        assertThat(result.getCaptainNomination()).isTrue();
    }

    @Test
    void confirmCaptain_withdrawsUnder18FamilyMemberFromAuctionPoolWhileKeepingSibling() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Under-18 Cricket Tennis");

        AppUser parent = new AppUser();
        parent.setId(50L);
        parent.setFullName("Amit Sharma");

        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(100L)
                .event(event)
                .budgetPerTeam(50000L)
                .build();

        SportsAuctionPlayer childCaptainPlayer = SportsAuctionPlayer.builder()
                .id(1L).config(config).user(parent).playerName("Rohan Sharma")
                .playerRole("Batsman").status(SportsAuctionPlayer.PlayerStatus.QUEUED).build();
        SportsAuctionPlayer siblingPlayer = SportsAuctionPlayer.builder()
                .id(2L).config(config).user(parent).playerName("Neha Sharma")
                .playerRole("Bowler").status(SportsAuctionPlayer.PlayerStatus.QUEUED).build();

        when(auctionConfigRepo.findByEventId(10L)).thenReturn(Optional.of(config));
        when(auctionTeamRepo.findByConfigIdAndOwnerUserId(100L, 50L)).thenReturn(Optional.empty());
        when(auctionTeamRepo.save(any(SportsAuctionTeam.class))).thenAnswer(i -> {
            SportsAuctionTeam t = i.getArgument(0);
            t.setId(88L);
            return t;
        });
        when(playerRepo.findByConfigId(100L)).thenReturn(List.of(childCaptainPlayer, siblingPlayer));

        SportsEventRegistration childReg = new SportsEventRegistration();
        childReg.setId(401L);
        childReg.setEvent(event);
        childReg.setUser(parent);
        childReg.setPlayerName("Rohan Sharma");

        when(regRepo.findById(401L)).thenReturn(Optional.of(childReg));
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        service.confirmCaptain(401L, true);

        assertThat(childCaptainPlayer.getStatus()).isEqualTo(SportsAuctionPlayer.PlayerStatus.WITHDRAWN);
        assertThat(siblingPlayer.getStatus()).isEqualTo(SportsAuctionPlayer.PlayerStatus.QUEUED);
    }

    @Test
    void confirmRegistration_skipsAddingCaptainRoleToAuctionPool() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        SportsAuctionConfig config = SportsAuctionConfig.builder().id(100L).event(event).basePrice(1000).build();
        AppUser user = new AppUser();
        user.setId(50L);
        user.setFullName("Amit Sharma");

        SportsEventRegistration captainReg = new SportsEventRegistration();
        captainReg.setId(205L);
        captainReg.setEvent(event);
        captainReg.setUser(user);
        captainReg.setPlayerName("Rohan Sharma");
        captainReg.setRole("Captain");
        captainReg.setStatus(SportsEventRegistration.RegistrationStatus.PENDING);

        when(auctionConfigRepo.findByEventId(10L)).thenReturn(Optional.of(config));
        when(regRepo.findById(205L)).thenReturn(Optional.of(captainReg));
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        service.confirmRegistration(205L);

        org.mockito.Mockito.verify(playerRepo, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void respondToPartnerInvitation_whenEventRegistrationClosed_throwsInvalidInputException() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Emperia Badminton Championship");
        event.setStatus(SportsEventStatus.REGISTRATION_CLOSED);

        AppUser primaryUser = new AppUser();
        primaryUser.setId(50L);
        primaryUser.setFullName("Sunil Reddy");

        AppUser partnerUser = new AppUser();
        partnerUser.setId(60L);
        partnerUser.setFullName("Ravi Teja");

        SportsEventRegistration reg = new SportsEventRegistration();
        reg.setId(501L);
        reg.setEvent(event);
        reg.setUser(primaryUser);
        reg.setPartner(partnerUser);
        reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
        reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING);

        when(regRepo.findById(501L)).thenReturn(Optional.of(reg));

        assertThatThrownBy(() -> service.respondToPartnerInvitation(501L, 60L, true, null))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Registration is closed for this event");
    }

    @Test
    void respondToPartnerInvitation_whenRegistrationDeadlinePassed_throwsInvalidInputException() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Emperia Badminton Championship");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setRegistrationDateEnd(LocalDate.now().minusDays(1));

        AppUser primaryUser = new AppUser();
        primaryUser.setId(50L);
        primaryUser.setFullName("Sunil Reddy");

        AppUser partnerUser = new AppUser();
        partnerUser.setId(60L);
        partnerUser.setFullName("Ravi Teja");

        SportsEventRegistration reg = new SportsEventRegistration();
        reg.setId(502L);
        reg.setEvent(event);
        reg.setUser(primaryUser);
        reg.setPartner(partnerUser);
        reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
        reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING);

        when(regRepo.findById(502L)).thenReturn(Optional.of(reg));

        assertThatThrownBy(() -> service.respondToPartnerInvitation(502L, 60L, true, null))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Registration deadline has passed");
    }

    @Test
    void respondToPartnerInvitation_whenEventClosed_canStillDecline() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Emperia Badminton Championship");
        event.setStatus(SportsEventStatus.REGISTRATION_CLOSED);

        AppUser primaryUser = new AppUser();
        primaryUser.setId(50L);
        primaryUser.setFullName("Sunil Reddy");

        AppUser partnerUser = new AppUser();
        partnerUser.setId(60L);
        partnerUser.setFullName("Ravi Teja");

        SportsEventRegistration reg = new SportsEventRegistration();
        reg.setId(503L);
        reg.setEvent(event);
        reg.setUser(primaryUser);
        reg.setPartner(partnerUser);
        reg.setStatus(SportsEventRegistration.RegistrationStatus.CONFIRMED);
        reg.setPartnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING);

        when(regRepo.findById(503L)).thenReturn(Optional.of(reg));
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration result = service.respondToPartnerInvitation(503L, 60L, false, "Unavailable on match dates");

        assertThat(result.getPartnerConfirmationStatus()).isEqualTo(SportsEventRegistration.PartnerConfirmationStatus.DECLINED);
        assertThat(result.getPartner()).isNull();
        assertThat(result.getPartnerDeclineReason()).isEqualTo("Unavailable on match dates");
    }

    @Test
    void registerUser_whenEventClosed_andNotAdmin_throwsRegistrationClosedException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("resident@example.com");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Badminton Championship");
        event.setStatus(SportsEventStatus.REGISTRATION_CLOSED);

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));

        assertThatThrownBy(() -> service.registerUser(req, 2L, false))
                .isInstanceOf(RegistrationClosedException.class)
                .hasMessageContaining("Badminton Championship");
    }

    @Test
    void registerUser_whenEventClosed_andAdmin_succeeds() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("admin@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Badminton");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Badminton Championship");
        event.setStatus(SportsEventStatus.REGISTRATION_CLOSED);
        event.setSport(sport);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Admin Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));

        SportsPlayerCategory cat = new SportsPlayerCategory();
        cat.setId(10L);
        cat.setName("Men's Singles");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(cat));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration saved = service.registerUser(req, 2L, true);

        assertThat(saved).isNotNull();
        assertThat(saved.getUser().getId()).isEqualTo(2L);
    }

    @Test
    void registerUser_whenTournamentClosed_andNotAdmin_throwsRegistrationClosedException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("resident@example.com");

        SportsTournament tournament = new SportsTournament();
        tournament.setId(100L);
        tournament.setRegistrationStatus(SportsEventStatus.REGISTRATION_CLOSED);

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Table Tennis Open");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setTournament(tournament);

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));

        assertThatThrownBy(() -> service.registerUser(req, 2L, false))
                .isInstanceOf(RegistrationClosedException.class)
                .hasMessageContaining("Table Tennis Open");
    }

    @Test
    void registerUser_whenTournamentClosed_andAdmin_succeeds() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("admin@example.com");

        SportsTournament tournament = new SportsTournament();
        tournament.setId(100L);
        tournament.setRegistrationStatus(SportsEventStatus.REGISTRATION_CLOSED);

        SportsMeta sport = new SportsMeta();
        sport.setName("Table Tennis");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Table Tennis Open");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setTournament(tournament);
        event.setSport(sport);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Admin Player");
        user.setGender("MALE");
        user.setDateOfBirth(LocalDate.of(1992, 5, 10));

        SportsPlayerCategory cat = new SportsPlayerCategory();
        cat.setId(10L);
        cat.setName("Open TT");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(cat));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration saved = service.registerUser(req, 2L, true);

        assertThat(saved).isNotNull();
        assertThat(saved.getUser().getId()).isEqualTo(2L);
    }

    @Test
    void registerUser_whenDeadlinePassed_andNotAdmin_throwsRegistrationClosedException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("resident@example.com");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Squash Cup");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setRegistrationDateEnd(LocalDate.now().minusDays(2));

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));

        assertThatThrownBy(() -> service.registerUser(req, 2L, false))
                .isInstanceOf(RegistrationClosedException.class)
                .hasMessageContaining("Squash Cup");
    }

    @Test
    void registerUser_whenDeadlinePassed_andAdmin_succeeds() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setEmail("admin@example.com");

        SportsMeta sport = new SportsMeta();
        sport.setName("Squash");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Squash Cup");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setRegistrationDateEnd(LocalDate.now().minusDays(2));
        event.setSport(sport);

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Admin Player");
        user.setGender("FEMALE");
        user.setDateOfBirth(LocalDate.of(1994, 3, 15));

        SportsPlayerCategory cat = new SportsPlayerCategory();
        cat.setId(10L);
        cat.setName("Women's Squash");

        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(cat));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration saved = service.registerUser(req, 2L, true);

        assertThat(saved).isNotNull();
        assertThat(saved.getUser().getId()).isEqualTo(2L);
    }

    @Test
    void registerOthers_whenEventClosed_andNotAdmin_throwsRegistrationClosedException() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setParticipantUserId(30L);

        com.manacommunity.api.model.Community comm = new com.manacommunity.api.model.Community();
        comm.setId(5L);

        AppUser requester = new AppUser();
        requester.setId(2L);
        requester.setCommunity(comm);
        requester.setEmail("requester@example.com");

        AppUser participant = new AppUser();
        participant.setId(30L);
        participant.setCommunity(comm);
        participant.setFullName("Other Player");
        participant.setGender("MALE");
        participant.setDateOfBirth(LocalDate.of(1995, 2, 20));

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Tennis Championship");
        event.setStatus(SportsEventStatus.REGISTRATION_CLOSED);
        event.setCommunity(comm);

        when(userRepo.findById(2L)).thenReturn(Optional.of(requester));
        when(userRepo.findById(30L)).thenReturn(Optional.of(participant));
        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));

        assertThatThrownBy(() -> service.registerOthers(req, 2L, false))
                .isInstanceOf(RegistrationClosedException.class)
                .hasMessageContaining("Tennis Championship");
    }

    @Test
    void registerOthers_whenEventClosed_andAdmin_succeeds() {
        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(1L);
        req.setCategoryId(10L);
        req.setMatchType("SINGLES");
        req.setParticipantUserId(30L);

        com.manacommunity.api.model.Community comm = new com.manacommunity.api.model.Community();
        comm.setId(5L);

        AppUser requester = new AppUser();
        requester.setId(2L);
        requester.setCommunity(comm);
        requester.setEmail("sportsadmin@example.com");

        AppUser participant = new AppUser();
        participant.setId(30L);
        participant.setCommunity(comm);
        participant.setFullName("Other Player");
        participant.setGender("MALE");
        participant.setDateOfBirth(LocalDate.of(1995, 2, 20));

        SportsMeta sport = new SportsMeta();
        sport.setName("Tennis");

        SportsEvent event = new SportsEvent();
        event.setId(1L);
        event.setName("Tennis Championship");
        event.setStatus(SportsEventStatus.REGISTRATION_CLOSED);
        event.setCommunity(comm);
        event.setSport(sport);

        SportsPlayerCategory cat = new SportsPlayerCategory();
        cat.setId(10L);
        cat.setName("Men's Singles");

        when(userRepo.findById(2L)).thenReturn(Optional.of(requester));
        when(userRepo.findById(30L)).thenReturn(Optional.of(participant));
        when(eventRepo.findById(1L)).thenReturn(Optional.of(event));
        when(categoryRepo.findById(10L)).thenReturn(Optional.of(cat));
        when(regRepo.findByEventId(1L)).thenReturn(List.of());
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));

        SportsEventRegistration saved = service.registerOthers(req, 2L, true);

        assertThat(saved).isNotNull();
        assertThat(saved.getUser().getId()).isEqualTo(30L);
        assertThat(saved.getPlayerName()).isEqualTo("Other Player");
    }

    @Test
    void withdraw_byOwner_clearsPartnerFieldsWhileNotifyingPartner() {
        AppUser owner = new AppUser();
        owner.setId(135L);
        owner.setFullName("MKV Raju");

        AppUser partner = new AppUser();
        partner.setId(172L);
        partner.setFullName("Phani Chandra Areti");

        SportsEvent event = new SportsEvent();
        event.setId(46L);
        event.setName("Badminton — Senior Mens");
        event.setActive(true);
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);

        SportsEventRegistration reg = SportsEventRegistration.builder()
                .id(1011L)
                .event(event)
                .user(owner)
                .playerName("MKV Raju")
                .partner(partner)
                .status(SportsEventRegistration.RegistrationStatus.CONFIRMED)
                .partnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING)
                .build();

        when(regRepo.findById(1011L)).thenReturn(Optional.of(reg));
        when(regRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.withdraw(1011L, 135L, false, "Switched to solo");

        assertThat(reg.getStatus()).isEqualTo(SportsEventRegistration.RegistrationStatus.WITHDRAWN);
        assertThat(reg.getPartner()).isNull();
        assertThat(reg.getPartnerFamilyMember()).isNull();
        assertThat(reg.getPartnerConfirmationStatus()).isNull();
        verify(notificationService).createNotification(
                eq(172L),
                eq(com.manacommunity.api.model.NotificationType.REGISTRATION_WITHDRAWN),
                eq(com.manacommunity.api.model.NotificationCategory.SPORTS),
                eq("Partner Withdrew"),
                contains("MKV Raju has withdrawn"),
                isNull(),
                eq(com.manacommunity.api.model.ReferenceType.SPORTS_EVENT),
                eq(46L),
                eq(com.manacommunity.api.model.NotificationPriority.NORMAL),
                isNull(),
                isNull()
        );
    }

    @Test
    void nominatePartner_toOpenPool_clearsReciprocalLinksInSameEvent() {
        AppUser phani = new AppUser();
        phani.setId(172L);
        phani.setFullName("Phani Chandra Areti");

        AppUser mkv = new AppUser();
        mkv.setId(135L);
        mkv.setFullName("MKV Raju");

        SportsEvent event = new SportsEvent();
        event.setId(46L);
        event.setName("Badminton — Senior Mens");

        SportsEventRegistration phaniReg = SportsEventRegistration.builder()
                .id(1017L)
                .event(event)
                .user(phani)
                .matchType(SportsEvent.MatchFormat.DOUBLES)
                .status(SportsEventRegistration.RegistrationStatus.CONFIRMED)
                .build();

        SportsEventRegistration mkvWithdrawnReg = SportsEventRegistration.builder()
                .id(1011L)
                .event(event)
                .user(mkv)
                .partner(phani)
                .matchType(SportsEvent.MatchFormat.DOUBLES)
                .status(SportsEventRegistration.RegistrationStatus.WITHDRAWN)
                .partnerConfirmationStatus(SportsEventRegistration.PartnerConfirmationStatus.PENDING)
                .build();

        when(regRepo.findById(1017L)).thenReturn(Optional.of(phaniReg));
        when(regRepo.findByEventId(46L)).thenReturn(List.of(phaniReg, mkvWithdrawnReg));
        when(regRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.nominatePartner(1017L, 999L, null, null, true, true);

        assertThat(mkvWithdrawnReg.getPartner()).isNull();
        assertThat(mkvWithdrawnReg.getPartnerConfirmationStatus()).isNull();
    }

    @Test
    void getTournamentAllRegistrations_groupsCaptaincyHydrationByEventInsteadOfPerRow() {
        AppUser p1 = AppUser.builder().id(11L).fullName("Player One").build();
        AppUser p2 = AppUser.builder().id(12L).fullName("Player Two").build();
        AppUser p3 = AppUser.builder().id(13L).fullName("Player Three").build();

        SportsEvent ev1 = SportsEvent.builder().id(101L).name("Cricket").build();
        SportsEvent ev2 = SportsEvent.builder().id(102L).name("Badminton").build();

        SportsEventRegistration r1 = SportsEventRegistration.builder().id(1L).event(ev1).user(p1).playerName("Player One").build();
        SportsEventRegistration r2 = SportsEventRegistration.builder().id(2L).event(ev1).user(p2).playerName("Player Two").build();
        SportsEventRegistration r3 = SportsEventRegistration.builder().id(3L).event(ev2).user(p3).playerName("Player Three").build();

        when(regRepo.findActiveByTournamentOrEventId(6L)).thenReturn(List.of(r1, r2, r3));
        when(auctionConfigRepo.findByEventId(anyLong())).thenReturn(Optional.empty());

        List<SportsEventRegistration> result = service.getTournamentAllRegistrations(6L);

        assertThat(result).hasSize(3);
        verify(auctionConfigRepo, org.mockito.Mockito.times(1)).findByEventId(101L);
        verify(auctionConfigRepo, org.mockito.Mockito.times(1)).findByEventId(102L);
    }

    @Test
    void getTournamentAllRegistrations_withParticipantUserId_queriesFilteredRepo() {
        AppUser p1 = AppUser.builder().id(42L).fullName("Resident 42").build();
        SportsEvent ev1 = SportsEvent.builder().id(101L).name("Cricket").build();
        SportsEventRegistration r1 = SportsEventRegistration.builder().id(1L).event(ev1).user(p1).playerName("Resident 42").build();

        when(regRepo.findActiveByTournamentOrEventIdAndParticipantUserId(6L, 42L)).thenReturn(List.of(r1));
        when(auctionConfigRepo.findByEventId(101L)).thenReturn(Optional.empty());

        List<SportsEventRegistration> result = service.getTournamentAllRegistrations(6L, 42L);

        assertThat(result).containsExactly(r1);
        verify(regRepo).findActiveByTournamentOrEventIdAndParticipantUserId(6L, 42L);
    }

    @Test
    void confirmRegistration_autoCreatesAuctionPlayerWithEmptyStatsJson() {
        SportsEvent event = new SportsEvent();
        event.setId(10L);
        event.setName("Emperia Cricket League");

        AppUser playerUser = new AppUser();
        playerUser.setId(50L);
        playerUser.setFullName("Test Player");

        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(100L)
                .event(event)
                .basePrice(1000)
                .build();

        SportsEventRegistration reg = new SportsEventRegistration();
        reg.setId(205L);
        reg.setEvent(event);
        reg.setUser(playerUser);
        reg.setPlayerName("Test Player");
        reg.setRole("Batsman");
        reg.setStatus(SportsEventRegistration.RegistrationStatus.PENDING);

        when(regRepo.findById(205L)).thenReturn(Optional.of(reg));
        when(regRepo.save(any(SportsEventRegistration.class))).thenAnswer(i -> i.getArgument(0));
        when(auctionConfigRepo.findByEventId(10L)).thenReturn(Optional.of(config));
        when(playerRepo.findByConfigId(100L)).thenReturn(java.util.Collections.emptyList());
        when(playerRepo.countByConfigId(100L)).thenReturn(0L);

        service.confirmRegistration(205L);

        org.mockito.ArgumentCaptor<SportsAuctionPlayer> captor =
                org.mockito.ArgumentCaptor.forClass(SportsAuctionPlayer.class);
        verify(playerRepo).save(captor.capture());
        assertThat(captor.getValue().getStatsJson()).isEqualTo("{}");
    }

    @Test
    void registerUser_formatTheEventDoesNotOffer_isRefusedForMembers() {
        RegistrationRequest req = formatRequest("SINGLES", SportsEvent.MatchFormat.MIXED_DOUBLES);

        assertThatThrownBy(() -> service.registerUser(req, 2L))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("does not offer SINGLES");
    }

    @Test
    void registerUser_formatTheEventDoesNotOffer_isLeftToAdministrators() {
        RegistrationRequest req = formatRequest("SINGLES", SportsEvent.MatchFormat.DOUBLES);

        org.assertj.core.api.Assertions.assertThat(service.registerUser(req, 2L, true)).isNotNull();
    }

    @Test
    void registerUser_teamEvent_acceptsOnePersonAsSingles() {
        RegistrationRequest req = formatRequest("SINGLES", SportsEvent.MatchFormat.TEAM);

        org.assertj.core.api.Assertions.assertThat(service.registerUser(req, 2L)).isNotNull();
    }

    @Test
    void registerUser_eventWithoutFormats_acceptsAny() {
        RegistrationRequest req = formatRequest("SINGLES");

        org.assertj.core.api.Assertions.assertThat(service.registerUser(req, 2L)).isNotNull();
    }

    /** A valid request by user 2 for an open event that offers the given formats. */
    private RegistrationRequest formatRequest(String matchType, SportsEvent.MatchFormat... offered) {
        SportsMeta sport = new SportsMeta();
        sport.setId(2L);
        sport.setName("Badminton");
        SportsEvent event = new SportsEvent();
        event.setId(5L);
        event.setName("Badminton Open");
        event.setStatus(SportsEventStatus.REGISTRATION_OPEN);
        event.setSport(sport);
        event.setFormat(List.of(offered));

        AppUser user = new AppUser();
        user.setId(2L);
        user.setFullName("Format Tester");
        user.setGender("MALE");
        user.setEmail("tester@example.test");
        user.setDateOfBirth(LocalDate.now().minusYears(25));

        com.manacommunity.api.sports.model.SportsPlayerCategory category = new com.manacommunity.api.sports.model.SportsPlayerCategory();
        category.setId(15L);
        category.setName("Open");
        category.setMinAge(18);
        category.setMaxAge(60);
        category.setGender("ALL");

        when(eventRepo.findById(5L)).thenReturn(Optional.of(event));
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(categoryRepo.findById(15L)).thenReturn(Optional.of(category));
        when(regRepo.findByEventId(5L)).thenReturn(List.of());
        when(regRepo.findByUserId(2L)).thenReturn(List.of());
        when(regRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));

        RegistrationRequest req = new RegistrationRequest();
        req.setEventId(5L);
        req.setCategoryId(15L);
        req.setMatchType(matchType);
        return req;
    }
}
