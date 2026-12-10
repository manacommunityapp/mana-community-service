package com.manacommunity.api.unit.identity;

import com.manacommunity.api.cpn.entity.CpnJobReferral;
import com.manacommunity.api.cpn.entity.CpnMemberProfile;
import com.manacommunity.api.cpn.entity.CpnMentorshipBooking;
import com.manacommunity.api.cpn.repository.CpnJobReferralRepository;
import com.manacommunity.api.cpn.repository.CpnMemberProfileRepository;
import com.manacommunity.api.cpn.repository.CpnMentorshipBookingRepository;
import com.manacommunity.api.cpn.service.CpnService;
import com.manacommunity.api.identity.portability.entity.CommunityFederationLink;
import com.manacommunity.api.identity.portability.entity.ResidentReputationScore;
import com.manacommunity.api.identity.portability.repository.CommunityFederationLinkRepository;
import com.manacommunity.api.identity.portability.repository.ResidentPortabilityTokenRepository;
import com.manacommunity.api.identity.portability.repository.ResidentReputationScoreRepository;
import com.manacommunity.api.identity.portability.service.ResidentPortabilityService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.model.UserEngagementScore;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.repository.UserEngagementScoreRepository;
import com.manacommunity.api.sports.model.InterCommunityTournamentLink;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.repository.InterCommunityTournamentLinkRepository;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.sports.service.InterCommunitySportsService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.vendor.dto.FederatedVendorRatingsResponse;
import com.manacommunity.api.vendor.entity.VmsRating;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsRatingRepository;
import com.manacommunity.api.vendor.repository.VmsVendorPerformanceRepository;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import com.manacommunity.api.vendor.service.VmsRatingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InterCommunityNetworkTest {

    @Mock private ResidentPortabilityTokenRepository tokenRepo;
    @Mock private ResidentReputationScoreRepository reputationRepo;
    @Mock private CommunityFederationLinkRepository federationRepo;
    @Mock private AppUserRepository userRepo;
    @Mock private InvoiceRepository invoiceRepo;
    @Mock private UserEngagementScoreRepository engagementRepo;

    @Mock private VmsRatingRepository vmsRatingRepo;
    @Mock private VmsVendorRepository vmsVendorRepo;
    @Mock private VmsVendorPerformanceRepository vmsPerfRepo;

    @Mock private InterCommunityTournamentLinkRepository tourneyLinkRepo;
    @Mock private SportsTournamentRepository tourneyRepo;

    @Mock private CpnMemberProfileRepository cpnProfileRepo;
    @Mock private CpnJobReferralRepository cpnJobRepo;
    @Mock private CpnMentorshipBookingRepository cpnBookingRepo;

    @Test
    void reputationUsesRealInvoicesAndEngagement() {
        ResidentPortabilityService svc = new ResidentPortabilityService(
                tokenRepo, reputationRepo, federationRepo, userRepo);
        svc.setInvoiceRepository(invoiceRepo);
        svc.setEngagementScoreRepository(engagementRepo);

        Community c1 = new Community();
        c1.setId(1L);
        c1.setName("Green Meadows");

        AppUser user = new AppUser();
        user.setId(10L);
        user.setFullName("Asha Rao");
        user.setCreatedAt(LocalDateTime.now().minusMonths(14));

        // 3 on-time PAID invoices -> paymentScore = 100.00 -> CONSISTENT_PAYER badge
        Invoice i1 = Invoice.builder().community(c1).status("PAID")
                .dueDate(LocalDate.now().minusDays(5))
                .paidAt(LocalDateTime.now().minusDays(6)).build();
        Invoice i2 = Invoice.builder().community(c1).status("PAID")
                .dueDate(LocalDate.now().minusDays(35))
                .paidAt(LocalDateTime.now().minusDays(36)).build();
        Invoice i3 = Invoice.builder().community(c1).status("PAID")
                .dueDate(LocalDate.now().minusDays(65))
                .paidAt(LocalDateTime.now().minusDays(66)).build();

        UserEngagementScore eng = UserEngagementScore.builder().totalPoints(200).build();

        when(userRepo.findById(10L)).thenReturn(Optional.of(user));
        when(invoiceRepo.findByResidentIdOrderByGeneratedAtDesc(10L)).thenReturn(List.of(i1, i2, i3));
        when(engagementRepo.findByUserIdAndCommunityId(10L, 1L)).thenReturn(Optional.of(eng));
        when(reputationRepo.findByResidentIdAndCommunityId(10L, 1L)).thenReturn(Optional.empty());
        when(reputationRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ResidentReputationScore result = svc.computeReputationScore(10L, 1L);

        assertEquals(new BigDecimal("100.00"), result.getPaymentScore());
        // tenure = 14 months -> 28 pts; engagement = 200/5 = 40 pts -> participation = 68.00
        assertEquals(new BigDecimal("68.00"), result.getParticipation());
        // composite = 100*0.6 + 68*0.4 = 87.20
        assertEquals(new BigDecimal("87.20"), result.getScore());
        assertTrue(result.getBadges().stream().anyMatch(b -> "CONSISTENT_PAYER".equals(b.get("type"))));
        assertTrue(result.getBadges().stream().anyMatch(b -> "COMMUNITY_HELPER".equals(b.get("type"))));
    }

    @Test
    void reputationDropsOnOverdueInvoicesAndUsesNeutralBaselineWhenNoInvoices() {
        ResidentPortabilityService svc = new ResidentPortabilityService(
                tokenRepo, reputationRepo, federationRepo, userRepo);
        svc.setInvoiceRepository(invoiceRepo);
        svc.setEngagementScoreRepository(engagementRepo);

        AppUser user = new AppUser();
        user.setId(11L);
        user.setCreatedAt(LocalDateTime.now().minusMonths(2));
        when(userRepo.findById(11L)).thenReturn(Optional.of(user));
        when(reputationRepo.findByResidentIdAndCommunityId(11L, 1L)).thenReturn(Optional.empty());
        when(reputationRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(engagementRepo.findByUserIdAndCommunityId(11L, 1L)).thenReturn(Optional.empty());

        // Case A: zero invoices -> neutral 75.00 baseline
        when(invoiceRepo.findByResidentIdOrderByGeneratedAtDesc(11L)).thenReturn(List.of());
        ResidentReputationScore neutral = svc.computeReputationScore(11L, 1L);
        assertEquals(new BigDecimal("75.00"), neutral.getPaymentScore());

        // Case B: 1 PAID on time + 1 OVERDUE -> ((85+15)/2) - 10 = 40.00
        Community c1 = new Community();
        c1.setId(1L);
        Invoice paid = Invoice.builder().community(c1).status("PAID")
                .dueDate(LocalDate.now().minusDays(2))
                .paidAt(LocalDateTime.now().minusDays(3)).build();
        Invoice overdue = Invoice.builder().community(c1).status("OVERDUE")
                .dueDate(LocalDate.now().minusDays(10)).build();
        when(invoiceRepo.findByResidentIdOrderByGeneratedAtDesc(11L)).thenReturn(List.of(paid, overdue));

        ResidentReputationScore penalized = svc.computeReputationScore(11L, 1L);
        assertEquals(new BigDecimal("40.00"), penalized.getPaymentScore());
    }

    @Test
    void bilateralFederationApprovalBlocksInitiatorSelfApproval() {
        ResidentPortabilityService svc = new ResidentPortabilityService(
                tokenRepo, reputationRepo, federationRepo, userRepo);

        CommunityFederationLink pending = CommunityFederationLink.builder()
                .id(7L)
                .communityIdA(1L)
                .communityIdB(2L)
                .linkType("FULL")
                .status("PENDING")
                .initiatedBy(100L)
                .initiatedByCommunityId(1L)
                .build();

        when(federationRepo.findById(7L)).thenReturn(Optional.of(pending));
        when(federationRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Community 1 (initiator) cannot self-approve
        assertThrows(AccessDeniedException.class, () -> svc.approveFederation(7L, 1L, 100L, false));
        // Unrelated community 3 cannot approve
        assertThrows(AccessDeniedException.class, () -> svc.approveFederation(7L, 3L, 300L, false));

        // Counterparty community 2 can approve
        CommunityFederationLink approved = svc.approveFederation(7L, 2L, 200L, false);
        assertEquals("ACTIVE", approved.getStatus());
        assertEquals(200L, approved.getApprovedBy());
    }

    @Test
    void federatedVendorRatingsAggregatesAcrossFederatedCommunitiesAndBlocksOthers() {
        VmsRatingService svc = new VmsRatingService(vmsRatingRepo, vmsVendorRepo, vmsPerfRepo);
        svc.setFederationLinkRepo(federationRepo);

        Community c1 = new Community();
        c1.setId(1L);
        c1.setName("Oakridge");
        Community c2 = new Community();
        c2.setId(2L);
        c2.setName("Pineview");

        AppUser owner = new AppUser();
        owner.setId(55L);
        owner.setFullName("Ravi Plumber");

        VmsVendor v1 = VmsVendor.builder()
                .id(101L)
                .businessName("Sparkle Plumbing")
                .gstNumber("29ABCDE1234F1Z5")
                .community(c1)
                .user(owner)
                .build();
        VmsVendor v2 = VmsVendor.builder()
                .id(102L)
                .businessName("Sparkle Plumbing Pineview")
                .gstNumber("29ABCDE1234F1Z5")
                .community(c2)
                .user(owner)
                .build();

        CommunityFederationLink fed = CommunityFederationLink.builder()
                .id(10L).communityIdA(1L).communityIdB(2L).linkType("VENDOR_RATINGS").status("ACTIVE").build();

        VmsRating r1 = VmsRating.builder()
                .id(1L).vendor(v1).community(c1).user(owner)
                .overallRating(new BigDecimal("4.50")).comment("Punctual").status("PUBLISHED").build();
        VmsRating r2 = VmsRating.builder()
                .id(2L).vendor(v2).community(c2).user(owner)
                .overallRating(new BigDecimal("4.90")).comment("Clean work").status("PUBLISHED").build();

        when(vmsVendorRepo.findById(101L)).thenReturn(Optional.of(v1));
        when(federationRepo.findActiveByCommunityAndLinkTypes(eq(1L), anyCollection()))
                .thenReturn(List.of(fed));
        when(vmsVendorRepo.findByGstNumberAndCommunityIdIn(eq("29ABCDE1234F1Z5"), anyCollection()))
                .thenReturn(List.of(v1, v2));
        when(vmsVendorRepo.findByUserIdAndCommunityIdIn(eq(55L), anyCollection()))
                .thenReturn(List.of(v1, v2));
        Page<VmsRating> page = new PageImpl<>(List.of(r1, r2));
        when(vmsRatingRepo.findPublishedByVendorIdsAndCommunityIds(anyCollection(), anyCollection(), any()))
                .thenReturn(page);
        when(vmsRatingRepo.findAverageRatingAcrossVendorsAndCommunities(anyCollection(), anyCollection()))
                .thenReturn(new BigDecimal("4.70"));
        when(vmsRatingRepo.countPublishedAcrossVendorsAndCommunities(anyCollection(), anyCollection()))
                .thenReturn(2L);

        FederatedVendorRatingsResponse resp = svc.getFederatedVendorRatings(101L, 1L, PageRequest.of(0, 10));
        assertEquals(Set.of(1L, 2L), resp.getIncludedCommunityIds());
        assertEquals(new BigDecimal("4.70"), resp.getAggregatedAverageRating());
        assertEquals(2L, resp.getTotalRatings());
        assertEquals(2, resp.getRatings().getContent().size());
        assertEquals("Pineview", resp.getRatings().getContent().get(1).getCommunityName());

        // Community 99 with no federation link to 1 cannot view vendor 101's federated ratings
        when(federationRepo.findActiveByCommunityAndLinkTypes(eq(99L), anyCollection()))
                .thenReturn(List.of());
        assertThrows(com.manacommunity.api.exception.ResourceNotFoundException.class,
                () -> svc.getFederatedVendorRatings(101L, 99L, PageRequest.of(0, 10)));
    }

    @Test
    void crossCommunitySportsInviteRespondAndListingFlow() {
        InterCommunitySportsService svc = new InterCommunitySportsService(
                tourneyLinkRepo, tourneyRepo, federationRepo);

        Community host = new Community();
        host.setId(1L);
        SportsTournament tournament = SportsTournament.builder()
                .id(50L).name("Inter-Township Premier League").community(host).build();

        CommunityFederationLink sportsFed = CommunityFederationLink.builder()
                .id(12L).communityIdA(1L).communityIdB(2L).linkType("SPORTS_LEAGUE").status("ACTIVE").build();

        when(tourneyRepo.findById(50L)).thenReturn(Optional.of(tournament));
        when(federationRepo.findActiveByCommunityAndLinkTypes(eq(1L), anyCollection()))
                .thenReturn(List.of(sportsFed));
        when(tourneyLinkRepo.findByTournamentIdAndPartnerCommunityId(50L, 2L))
                .thenReturn(Optional.empty());
        when(tourneyLinkRepo.save(any())).thenAnswer(inv -> {
            InterCommunityTournamentLink link = inv.getArgument(0);
            if (link.getId() == null) link.setId(99L);
            return link;
        });

        InterCommunityTournamentLink invite = svc.invitePartnerCommunity(50L, 1L, 2L, 77L);
        assertEquals("INVITED", invite.getStatus());
        assertEquals(12L, invite.getFederationLinkId());

        // Inviting non-federated community 3 fails
        assertThrows(IllegalStateException.class, () -> svc.invitePartnerCommunity(50L, 1L, 3L, 77L));

        // Partner community 2 accepts
        when(tourneyLinkRepo.findByTournamentIdAndPartnerCommunityId(50L, 2L))
                .thenReturn(Optional.of(invite));
        InterCommunityTournamentLink accepted = svc.respondToInvitation(50L, 2L, true, 88L);
        assertEquals("ACCEPTED", accepted.getStatus());
        assertEquals(88L, accepted.getRespondedByUserId());

        // Federated tournament listing returns host + partner view
        when(tourneyLinkRepo.findHostedFederatedLinks(1L)).thenReturn(List.of(accepted));
        when(tourneyLinkRepo.findPartnerInvitationsAndAccepted(1L)).thenReturn(List.of());
        when(tourneyRepo.findAllById(anyCollection())).thenReturn(List.of(tournament));
        when(tourneyLinkRepo.findByTournamentIdOrderByCreatedAtDesc(50L)).thenReturn(List.of(accepted));

        List<InterCommunitySportsService.FederatedTournamentSummary> list = svc.getFederatedTournaments(1L);
        assertEquals(1, list.size());
        assertEquals("HOST", list.get(0).federationRole());
        assertEquals("Inter-Township Premier League", list.get(0).tournamentName());
    }

    @Test
    void cpnAlumniDirectoryJobReferralsAndMentorshipFlow() {
        CpnService svc = new CpnService(cpnProfileRepo, cpnJobRepo, cpnBookingRepo,
                new ResidentPortabilityService(tokenRepo, reputationRepo, federationRepo, userRepo),
                reputationRepo);

        CommunityFederationLink idFed = CommunityFederationLink.builder()
                .id(20L).communityIdA(1L).communityIdB(2L).linkType("IDENTITY_SHARE").status("ACTIVE").build();
        when(federationRepo.findActiveByCommunityAndLinkTypes(eq(1L), anyCollection()))
                .thenReturn(List.of(idFed));

        CpnMemberProfile alumniMentor = CpnMemberProfile.builder()
                .id(301L).userId(701L).communityId(2L).alumniOfCommunityId(1L).isAlumni(true)
                .fullName("Vikram Nair").company("Razorpay").domain("Engineering")
                .mentorshipAvailable(true).openToReferrals(true).yearsExperience(9)
                .reputationScore(new BigDecimal("92.50")).verifiedTenureMonths(24).active(true).build();
        CpnMemberProfile resident = CpnMemberProfile.builder()
                .id(302L).userId(702L).communityId(1L).isAlumni(false)
                .fullName("Meera Iyer").domain("Design").mentorshipAvailable(false)
                .reputationScore(new BigDecimal("81.00")).verifiedTenureMonths(10).active(true).build();

        when(cpnProfileRepo.findVisibleProfiles(Set.of(1L, 2L)))
                .thenReturn(List.of(alumniMentor, resident));

        List<CpnMemberProfile> alumniOnly = svc.getDirectory(1L, null, null, true);
        assertEquals(1, alumniOnly.size());
        assertEquals("Vikram Nair", alumniOnly.get(0).getFullName());

        // Requesting non-federated community 99 throws AccessDeniedException
        assertThrows(AccessDeniedException.class, () -> svc.getDirectory(1L, 99L, null, false));

        // Job referral counter increments inside federated scope
        CpnJobReferral job = CpnJobReferral.builder()
                .id(401L).communityId(2L).postedByUserId(701L).title("Staff Backend Eng")
                .company("Razorpay").referralCount(2).active(true).build();
        when(cpnJobRepo.findById(401L)).thenReturn(Optional.of(job));
        when(cpnJobRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        CpnJobReferral referred = svc.referJob(1L, 401L);
        assertEquals(3, referred.getReferralCount());

        // Mentorship booking + mentor approval
        AppUser mentee = new AppUser();
        mentee.setId(702L);
        mentee.setFullName("Meera Iyer");
        when(cpnProfileRepo.findById(301L)).thenReturn(Optional.of(alumniMentor));
        when(cpnBookingRepo.save(any())).thenAnswer(inv -> {
            CpnMentorshipBooking b = inv.getArgument(0);
            if (b.getId() == null) b.setId(501L);
            return b;
        });

        CpnMentorshipBooking booking = svc.bookMentor(mentee, 1L, 301L,
                new CpnService.BookMentorRequest("System Design review", "Sat 10 AM", "Moving from FE to Fullstack"));
        assertEquals("REQUESTED", booking.getStatus());
        assertEquals(701L, booking.getMentorUserId());

        when(cpnBookingRepo.findById(501L)).thenReturn(Optional.of(booking));
        // Mentee cannot accept own request
        assertThrows(AccessDeniedException.class, () -> svc.updateMentorshipStatus(702L, 501L, "ACCEPTED"));
        // Mentor accepts
        CpnMentorshipBooking accepted = svc.updateMentorshipStatus(701L, 501L, "ACCEPTED");
        assertEquals("ACCEPTED", accepted.getStatus());

        // AI coach insight aggregates real score, jobs, and mentors
        when(cpnProfileRepo.findByUserId(702L)).thenReturn(Optional.of(resident));
        when(reputationRepo.findByResidentIdAndCommunityId(702L, 1L)).thenReturn(Optional.empty());
        when(cpnJobRepo.findByCommunityIdInAndActiveTrueOrderByCreatedAtDesc(Set.of(1L, 2L)))
                .thenReturn(List.of(referred));
        when(cpnProfileRepo.findAvailableMentors(Set.of(1L, 2L))).thenReturn(List.of(alumniMentor));

        CpnService.AiCoachInsight insight = svc.buildAiCoachInsights(702L, 1L, null);
        assertEquals(new BigDecimal("81.00"), insight.reputationScore());
        assertEquals(1L, insight.openReferralsInNetwork());
        assertFalse(insight.recommendations().isEmpty());
    }
}
