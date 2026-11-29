package com.manacommunity.api.unit.service;

import com.manacommunity.api.chat.engine.ChatModerationEngine;
import com.manacommunity.api.forum.ContentModerationService;
import com.manacommunity.api.forum.ContentReport;
import com.manacommunity.api.forum.ContentReportRepository;
import com.manacommunity.api.forum.ForumCommentRepository;
import com.manacommunity.api.forum.ForumController;
import com.manacommunity.api.forum.ForumPost;
import com.manacommunity.api.forum.ForumPostLike;
import com.manacommunity.api.forum.ForumPostLikeRepository;
import com.manacommunity.api.forum.ForumPostRepository;
import com.manacommunity.api.graph.controller.CommunityGraphController;
import com.manacommunity.api.graph.entity.UserConnection;
import com.manacommunity.api.graph.repository.UserConnectionRepository;
import com.manacommunity.api.helpdesk.entity.HelpdeskTicket;
import com.manacommunity.api.helpdesk.service.SlaEscalationService;
import com.manacommunity.api.intelligence.service.ManaIntelligenceService;
import com.manacommunity.api.marketplace.dto.MarketListingRequest;
import com.manacommunity.api.marketplace.repository.MarketListingImageRepository;
import com.manacommunity.api.marketplace.repository.MarketListingRepository;
import com.manacommunity.api.marketplace.service.MarketListingService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.privacy.UserPrivacySettingsService;
import com.manacommunity.api.privacy.dto.UserPrivacySettingsDto;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.social.entity.SocialGroup;
import com.manacommunity.api.social.entity.SocialGroupMember;
import com.manacommunity.api.social.repository.GroupEventRepository;
import com.manacommunity.api.social.repository.GroupEventRsvpRepository;
import com.manacommunity.api.social.repository.GroupExpenseRepository;
import com.manacommunity.api.social.repository.GroupExpenseSplitRepository;
import com.manacommunity.api.social.repository.GroupMessageRepository;
import com.manacommunity.api.social.repository.SocialGroupMemberRepository;
import com.manacommunity.api.social.repository.SocialGroupRepository;
import com.manacommunity.api.social.service.SocialGroupService;
import com.manacommunity.api.socialcircle.entity.KittyPartyCircle;
import com.manacommunity.api.socialcircle.entity.KittyPartyMember;
import com.manacommunity.api.socialcircle.repository.KittyPartyCircleRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyMemberRepository;
import com.manacommunity.api.tenancy.repository.MoveOutSagaRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.tenancy.service.MoveOutSagaService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Social Circles, Privacy, Move-Out Retention & Moderation Hardening Tests")
class SocialNetworkHardeningTest {

    private static Community community(long id) {
        Community c = new Community();
        c.setId(id);
        return c;
    }

    private static AppUser user(long id, String name, long communityId, String flatNo, String role) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setFullName(name);
        u.setCommunity(community(communityId));
        u.setFlatNo(flatNo);
        u.setRole(role);
        u.setIsActive(true);
        return u;
    }

    @Nested
    @DisplayName("1. Verified Community Membership in Social Groups")
    class SocialGroupVerificationTests {

        @Mock SocialGroupRepository groupRepo;
        @Mock SocialGroupMemberRepository memberRepo;
        @Mock GroupMessageRepository messageRepo;
        @Mock GroupEventRepository eventRepo;
        @Mock GroupEventRsvpRepository rsvpRepo;
        @Mock GroupExpenseRepository expenseRepo;
        @Mock GroupExpenseSplitRepository splitRepo;
        @Mock SimpMessagingTemplate ws;
        @Mock FlatMembershipRepository flatMembershipRepository;

        @Test
        @DisplayName("Blocks outsider/revoked user from creating or joining groups, allows active verified resident")
        void enforcesVerifiedCommunityResidency() {
            SocialGroupService service = new SocialGroupService(
                    groupRepo, memberRepo, messageRepo, eventRepo, rsvpRepo, expenseRepo, splitRepo, ws);
            ReflectionTestUtils.setField(service, "flatMembershipRepository", flatMembershipRepository);
            ReflectionTestUtils.setField(service, "chatModerationEngine", new ChatModerationEngine());

            CommunityFlat flatA = new CommunityFlat();
            flatA.setId(1L);
            flatA.setCommunity(community(100L));
            flatA.setFlatNumber("A-101");

            FlatMembership activeIn100 = FlatMembership.builder()
                    .id(1L).flat(flatA).appAccessStatus("FULL_ACCESS").build();
            FlatMembership revokedIn100 = FlatMembership.builder()
                    .id(2L).flat(flatA).appAccessStatus("REVOKED").build();

            when(flatMembershipRepository.findByUserIdWithFlatAndCommunity(10L)).thenReturn(List.of(activeIn100));
            when(flatMembershipRepository.findByUserIdWithFlatAndCommunity(20L)).thenReturn(List.of(revokedIn100));
            when(flatMembershipRepository.findByUserIdWithFlatAndCommunity(30L)).thenReturn(List.of());

            assertThatThrownBy(() -> service.createGroup(100L, 20L, "Photography", "Pics", "INTEREST", true, 20))
                    .isInstanceOf(SecurityException.class)
                    .hasMessageContaining("verified community residents");

            when(groupRepo.save(any(SocialGroup.class))).thenAnswer(inv -> {
                SocialGroup g = inv.getArgument(0);
                g.setId(50L);
                return g;
            });

            SocialGroup privateGroup = service.createGroup(100L, 10L, "Book Club", "Books", "INTEREST", true, 20);
            assertThat(privateGroup.getId()).isEqualTo(50L);

            when(groupRepo.findById(50L)).thenReturn(Optional.of(privateGroup));
            when(memberRepo.findByGroupIdAndUserId(50L, 10L))
                    .thenReturn(Optional.of(SocialGroupMember.builder().groupId(50L).userId(10L).role("ADMIN").build()));

            // Outsider cannot be invited even by admin
            assertThatThrownBy(() -> service.inviteMember(50L, 10L, 30L))
                    .isInstanceOf(SecurityException.class)
                    .hasMessageContaining("verified community residents");

            // Banned message content rejected even for member
            when(memberRepo.existsByGroupIdAndUserId(50L, 10L)).thenReturn(true);
            assertThatThrownBy(() -> service.sendMessage(50L, 10L, "Click this scam offer now", "TEXT"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("prohibited");
        }
    }

    @Nested
    @DisplayName("2. Profile Privacy, Persisted Neighbor Graph & Move-Out Retention")
    class PrivacyGraphAndMoveOutTests {

        @Mock AppUserRepository appUserRepo;
        @Mock LoggedInUserService loggedInUserService;
        @Mock ManaIntelligenceService intelligenceService;
        @Mock UserConnectionRepository connectionRepo;
        @Mock UserPrivacySettingsService privacySettingsService;

        @Mock MoveOutSagaRepository sagaRepo;
        @Mock TenantRecordRepository tenantRepo;
        @Mock SocialGroupMemberRepository socialGroupMemberRepo;
        @Mock SocialGroupRepository socialGroupRepo;
        @Mock KittyPartyMemberRepository kittyMemberRepo;
        @Mock KittyPartyCircleRepository kittyCircleRepo;

        @Test
        @DisplayName("CommunityGraphController enforces UserPrivacySettings, persists connections, and exposes alumni status")
        void graphEnforcesPrivacyAndPersistsConnections() {
            CommunityGraphController controller = new CommunityGraphController(
                    appUserRepo, loggedInUserService, intelligenceService);
            ReflectionTestUtils.setField(controller, "connectionRepo", connectionRepo);
            ReflectionTestUtils.setField(controller, "privacySettingsService", privacySettingsService);

            AppUser me = user(1L, "Asha", 100L, "A-101", "USER");
            AppUser visibleNeighborMaskedFlat = user(2L, "Ravi", 100L, "B-202", "USER");
            AppUser hiddenNeighbor = user(3L, "Meera", 100L, "C-303", "USER");
            UserPrincipal principal = org.mockito.Mockito.mock(UserPrincipal.class);

            when(loggedInUserService.resolve(principal)).thenReturn(me);
            when(appUserRepo.findByCommunityIdAndIsActiveTrue(100L))
                    .thenReturn(List.of(me, visibleNeighborMaskedFlat, hiddenNeighbor));

            when(privacySettingsService.getSettings(1L)).thenReturn(UserPrivacySettingsDto.builder()
                    .userId(1L).activityVisibility("COMMUNITY").showFlatInDirectory(true)
                    .showPhoneToNeighbours(false).showEmailToNeighbours(false).build());
            when(privacySettingsService.getSettings(2L)).thenReturn(UserPrivacySettingsDto.builder()
                    .userId(2L).activityVisibility("COMMUNITY").showFlatInDirectory(false).build());
            when(privacySettingsService.getSettings(3L)).thenReturn(UserPrivacySettingsDto.builder()
                    .userId(3L).activityVisibility("PRIVATE").showFlatInDirectory(false).build());

            ResponseEntity<Map<String, Object>> discover = controller.discover(principal);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> neighbors = (List<Map<String, Object>>) discover.getBody().get("neighbors");
            assertThat(neighbors).hasSize(1);
            assertThat(neighbors.get(0).get("name")).isEqualTo("Ravi");
            assertThat(neighbors.get(0).get("flatNumber")).isNull();

            ResponseEntity<Map<String, Object>> visibility = controller.getVisibility(principal);
            assertThat(visibility.getBody().get("visibility")).isEqualTo("COMMUNITY");
            assertThat(visibility.getBody().get("showPhoneToNeighbours")).isEqualTo(false);

            // Connect persists UserConnection with retainOnMoveOut=true
            when(connectionRepo.findBetweenUsers(1L, 2L)).thenReturn(Optional.empty());
            when(connectionRepo.save(any(UserConnection.class))).thenAnswer(inv -> {
                UserConnection c = inv.getArgument(0);
                c.setId(900L);
                return c;
            });

            ResponseEntity<?> connectResp = controller.connectWithNeighbor(2L, Map.of("retainOnMoveOut", true), principal);
            assertThat(((Map<?, ?>) connectResp.getBody()).get("connectionId")).isEqualTo(900L);

            // Later user 2 moved to Community 200 -> flagged as alumni/external retained connection
            AppUser movedRavi = user(2L, "Ravi", 200L, "Z-99", "USER");
            UserConnection persisted = UserConnection.builder()
                    .id(900L).requesterId(1L).addresseeId(2L).originCommunityId(100L)
                    .status("CONNECTED").retainOnMoveOut(true).build();
            when(connectionRepo.findActiveConnectionsForUser(1L)).thenReturn(List.of(persisted));
            when(appUserRepo.findById(2L)).thenReturn(Optional.of(movedRavi));

            ResponseEntity<List<Map<String, Object>>> rels = controller.getRelationships(principal);
            assertThat(rels.getBody()).hasSize(1);
            assertThat(rels.getBody().get(0).get("isAlumniOrExternal")).isEqualTo(true);
            assertThat(rels.getBody().get(0).get("retainOnMoveOut")).isEqualTo(true);
        }

        @Test
        @DisplayName("MoveOutSagaService offboards internal SocialGroups and keeps external-eligible circles as Alumni")
        void moveOutReconcilesSocialAndCircleMemberships() {
            MoveOutSagaService sagaService = new MoveOutSagaService(sagaRepo, tenantRepo);
            sagaService.setSocialGroupMemberRepository(socialGroupMemberRepo);
            sagaService.setSocialGroupRepository(socialGroupRepo);
            sagaService.setKittyPartyMemberRepository(kittyMemberRepo);
            sagaService.setKittyPartyCircleRepository(kittyCircleRepo);

            SocialGroup internalGroup = SocialGroup.builder().id(10L).communityId(100L).memberCount(5).build();
            SocialGroupMember groupMember = SocialGroupMember.builder().id(1L).groupId(10L).userId(42L).role("MEMBER").build();
            when(socialGroupMemberRepo.findGroupIdsByUserId(42L)).thenReturn(List.of(10L));
            when(socialGroupRepo.findById(10L)).thenReturn(Optional.of(internalGroup));
            when(socialGroupMemberRepo.findByGroupIdAndUserId(10L, 42L)).thenReturn(Optional.of(groupMember));

            AppUser sponsor = user(99L, "Sponsor", 100L, "A-102", "USER");
            AppUser movingUser = user(42L, "Mover", 100L, "A-402", "USER");

            KittyPartyCircle openExternalCircle = KittyPartyCircle.builder()
                    .id(70L).allowExternalMembers(true).maxExternalMembers(3).createdBy(sponsor).build();
            KittyPartyCircle residentsOnlyCircle = KittyPartyCircle.builder()
                    .id(71L).allowExternalMembers(false).createdBy(sponsor).build();

            KittyPartyMember mExternalEligible = KittyPartyMember.builder()
                    .id(201L).circle(openExternalCircle).user(movingUser).membershipStatus("ACTIVE").isExternal(false).build();
            KittyPartyMember mResidentsOnly = KittyPartyMember.builder()
                    .id(202L).circle(residentsOnlyCircle).user(movingUser).membershipStatus("ACTIVE").isExternal(false).build();

            when(kittyMemberRepo.findByUserIdAndCommunityIdAndMembershipStatus(42L, 100L, "ACTIVE"))
                    .thenReturn(List.of(mExternalEligible, mResidentsOnly));
            when(kittyMemberRepo.countByCircleIdAndIsExternalTrueAndMembershipStatus(70L, "ACTIVE"))
                    .thenReturn(1L);

            MoveOutSagaService.SocialOffboardingSummary summary = sagaService.offboardSocialMemberships(42L, 100L);

            assertThat(summary.removedSocialGroups()).isEqualTo(1);
            assertThat(summary.retainedCirclesAsExternal()).isEqualTo(1);
            assertThat(summary.revokedCircles()).isEqualTo(1);
            assertThat(internalGroup.getMemberCount()).isEqualTo(4);
            assertThat(mExternalEligible.getIsExternal()).isTrue();
            assertThat(mExternalEligible.getExternalSocietyName()).isEqualTo("Alumni");
            assertThat(mExternalEligible.getSponsorUser()).isEqualTo(sponsor);
            assertThat(mResidentsOnly.getMembershipStatus()).isEqualTo("MOVED_OUT");
        }
    }

    @Nested
    @DisplayName("3. Forum Likes, Anti-Spam/Fraud & Report Escalation")
    class ForumModerationAndLikesTests {

        @Mock ForumPostRepository postRepo;
        @Mock ForumCommentRepository commentRepo;
        @Mock LoggedInUserService loggedInUserService;
        @Mock ForumPostLikeRepository likeRepo;
        @Mock ContentReportRepository reportRepo;
        @Mock SlaEscalationService slaEscalationService;

        @Mock MarketListingRepository marketListingRepo;
        @Mock MarketListingImageRepository marketListingImageRepo;

        @Test
        @DisplayName("Forum enforces community isolation, toggles likes, blocks phishing/duplicate spam, and escalates abuse reports")
        void forumLikesSpamIsolationAndReportEscalation() {
            ContentModerationService moderationService = new ContentModerationService(reportRepo, postRepo);
            ReflectionTestUtils.setField(moderationService, "chatModerationEngine", new ChatModerationEngine());
            ReflectionTestUtils.setField(moderationService, "slaEscalationService", slaEscalationService);

            ForumController controller = new ForumController(postRepo, commentRepo, loggedInUserService);
            ReflectionTestUtils.setField(controller, "likeRepo", likeRepo);
            ReflectionTestUtils.setField(controller, "moderationService", moderationService);

            AppUser resident = user(1L, "Resident", 100L, "A-101", "USER");
            AppUser outsider = user(2L, "Outsider", 200L, "B-202", "USER");
            AppUser admin = user(3L, "Admin", 100L, "A-001", "ADMIN");
            UserPrincipal pRes = org.mockito.Mockito.mock(UserPrincipal.class);
            UserPrincipal pOut = org.mockito.Mockito.mock(UserPrincipal.class);
            UserPrincipal pAdmin = org.mockito.Mockito.mock(UserPrincipal.class);

            ForumPost post = ForumPost.builder()
                    .id(10L).title("Water outage").content("Tank cleaning at 3pm")
                    .author(resident).community(community(100L)).likeCount(0).build();

            // 1. Cross-community read blocked
            when(loggedInUserService.resolve(pOut)).thenReturn(outsider);
            when(postRepo.findById(10L)).thenReturn(Optional.of(post));
            assertThat(controller.getPost(pOut, 10L).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

            // 2. Like toggle adds then removes
            when(loggedInUserService.resolve(pRes)).thenReturn(resident);
            when(likeRepo.findByPostIdAndUserId(10L, 1L)).thenReturn(Optional.empty());
            when(postRepo.save(any(ForumPost.class))).thenAnswer(inv -> inv.getArgument(0));
            ResponseEntity<Map<String, Object>> likedResp = controller.toggleLike(pRes, 10L);
            assertThat(likedResp.getBody().get("likeCount")).isEqualTo(1);
            assertThat(likedResp.getBody().get("liked")).isEqualTo(true);

            when(likeRepo.findByPostIdAndUserId(10L, 1L))
                    .thenReturn(Optional.of(ForumPostLike.builder().id(55L).postId(10L).userId(1L).build()));
            ResponseEntity<Map<String, Object>> unlikedResp = controller.toggleLike(pRes, 10L);
            assertThat(unlikedResp.getBody().get("likeCount")).isEqualTo(0);
            assertThat(unlikedResp.getBody().get("liked")).isEqualTo(false);

            // 3. Anti-fraud / phishing blocking on forum createPost and MarketListingService
            assertThatThrownBy(() -> controller.createPost(pRes, Map.of(
                    "title", "Win Prize", "content", "Claim now at http://bit.ly/fake")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("anti-fraud");

            MarketListingService marketService = new MarketListingService(marketListingRepo, marketListingImageRepo);
            ReflectionTestUtils.setField(marketService, "moderationService", moderationService);
            MarketListingRequest fraudListing = MarketListingRequest.builder()
                    .title("iPhone Cheap").description("Send advance to get delivery today")
                    .price(BigDecimal.valueOf(5000)).category("ELECTRONICS").build();
            assertThatThrownBy(() -> marketService.create(fraudListing, resident, community(100L)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("anti-fraud");

            // 4. Duplicate post throttling
            when(postRepo.findByAuthorIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(post));
            assertThatThrownBy(() -> controller.createPost(pRes, Map.of(
                    "title", "Water outage", "content", "Tank cleaning at 3pm")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Duplicate spam");

            // 5. Auto-escalation on 3rd report creates HelpdeskTicket and locks post
            when(reportRepo.existsByTargetTypeAndTargetIdAndReporterId("FORUM_POST", 10L, 1L)).thenReturn(false);
            when(reportRepo.save(any(ContentReport.class))).thenAnswer(inv -> {
                ContentReport r = inv.getArgument(0);
                if (r.getId() == null) r.setId(77L);
                return r;
            });
            when(reportRepo.countByTargetTypeAndTargetIdAndStatusIn(eq("FORUM_POST"), eq(10L), any()))
                    .thenReturn(3L);
            when(slaEscalationService.createTicket(any(HelpdeskTicket.class)))
                    .thenReturn(HelpdeskTicket.builder().id(888L).build());

            ResponseEntity<ContentReport> reportResp = controller.reportPost(
                    pRes, 10L, Map.of("reason", "FRAUD_AD", "details", "Suspicious external promo"));
            assertThat(reportResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(reportResp.getBody().getStatus()).isEqualTo("ESCALATED");
            assertThat(reportResp.getBody().getEscalatedTicketId()).isEqualTo(888L);
            assertThat(post.isClosed()).isTrue();

            // 6. Moderator takedown in same community succeeds
            when(loggedInUserService.resolve(pAdmin)).thenReturn(admin);
            assertThat(controller.deletePost(pAdmin, 10L).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
            verify(postRepo).delete(post);
        }
    }
}
