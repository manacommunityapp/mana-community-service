package com.manacommunity.api.unit;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.user.dto.FamilyMemberRequest;
import com.manacommunity.api.user.dto.FamilyMemberResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.FamilyMember;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import com.manacommunity.api.user.service.impl.FamilyMemberServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * IDOR protection tests for FamilyMember — verifies that users cannot modify
 * or delete family members belonging to another user, and verifies tournament DOB locks.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("FamilyMember IDOR Protection & Tournament DOB Lock")
class FamilyMemberIdorTest {

    @Mock
    private FamilyMemberRepository repository;

    @Mock
    private com.manacommunity.api.repository.CommunityRepository communityRepository;

    @Mock
    private SportsEventRegistrationRepository sportsEventRegistrationRepository;

    @Mock
    private AppUserRepository appUserRepository;

    @InjectMocks
    private FamilyMemberServiceImpl service;

    private AppUser ownerUser;
    private AppUser attackerUser;
    private AppUser adminUser;
    private FamilyMember familyMember;

    @BeforeEach
    void setUp() {
        Community community = Community.builder().id(10L).build();

        ownerUser = new AppUser();
        ownerUser.setId(1L);
        ownerUser.setRole("MEMBER");
        ownerUser.setCommunity(community);

        attackerUser = new AppUser();
        attackerUser.setId(99L);
        attackerUser.setRole("MEMBER");
        attackerUser.setCommunity(community);

        adminUser = new AppUser();
        adminUser.setId(5L);
        adminUser.setRole("ADMIN");
        adminUser.setCommunity(community);

        familyMember = FamilyMember.builder()
                .id(42L)
                .user(ownerUser)
                .community(community)
                .name("Test Member")
                .relation("Spouse")
                .dob("2010-01-01")
                .age(14)
                .build();
    }

    @Nested
    @DisplayName("updateFamilyMember")
    class Update {

        @Test
        @DisplayName("owner can update their own family member")
        void ownerCanUpdate() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));
            when(repository.save(any())).thenReturn(familyMember);

            service.updateFamilyMember(42L, familyMember, ownerUser, 10L);

            verify(repository).save(familyMember);
        }

        @Test
        @DisplayName("admin can update any family member")
        void adminCanUpdate() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));
            when(repository.save(any())).thenReturn(familyMember);

            service.updateFamilyMember(42L, familyMember, adminUser, 10L);

            verify(repository).save(familyMember);
        }

        @Test
        @DisplayName("non-owner cannot update another user's family member (IDOR blocked)")
        void nonOwnerCannotUpdate() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));

            assertThatThrownBy(() ->
                    service.updateFamilyMember(42L, familyMember, attackerUser, 10L))
                    .isInstanceOf(UnauthorizedActionException.class)
                    .hasMessageContaining("You are not authorized to update this family member");

            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("owner cannot update DOB when family member has active tournament registration")
        void ownerCannotUpdateDobWhenActiveTournamentsExist() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));
            when(sportsEventRegistrationRepository.existsActiveRegistrationForFamilyMember(eq(42L), any())).thenReturn(true);

            FamilyMemberRequest req = FamilyMemberRequest.builder()
                    .dob("2012-05-15")
                    .build();

            assertThatThrownBy(() ->
                    service.updateFamilyMember(42L, req, ownerUser, 10L))
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessageContaining("Date of birth cannot be modified while this family member has active registrations");

            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("owner can update DOB when family member has no active tournament registrations")
        void ownerCanUpdateDobWhenNoActiveTournaments() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));
            when(sportsEventRegistrationRepository.existsActiveRegistrationForFamilyMember(eq(42L), any())).thenReturn(false);
            when(repository.save(any())).thenReturn(familyMember);

            FamilyMemberRequest req = FamilyMemberRequest.builder()
                    .dob("2012-05-15")
                    .build();

            service.updateFamilyMember(42L, req, ownerUser, 10L);

            verify(repository).save(familyMember);
        }

        @Test
        @DisplayName("admin can update DOB even if family member has active tournament registration")
        void adminCanUpdateDobEvenWithActiveTournaments() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));
            when(repository.save(any())).thenReturn(familyMember);

            FamilyMemberRequest req = FamilyMemberRequest.builder()
                    .dob("2012-05-15")
                    .build();

            service.updateFamilyMember(42L, req, adminUser, 10L);

            verify(repository).save(familyMember);
            verify(sportsEventRegistrationRepository, never()).existsActiveRegistrationForFamilyMember(any(), any());
        }

        @Test
        @DisplayName("owner can set DOB for the first time even if registered")
        void ownerCanSetDobFirstTime() {
            familyMember.setDob(null);
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));
            when(repository.save(any())).thenReturn(familyMember);

            FamilyMemberRequest req = FamilyMemberRequest.builder()
                    .dob("2012-05-15")
                    .build();

            service.updateFamilyMember(42L, req, ownerUser, 10L);

            verify(repository).save(familyMember);
            verify(sportsEventRegistrationRepository, never()).existsActiveRegistrationForFamilyMember(any(), any());
        }
    }

    @Nested
    @DisplayName("deleteFamilyMember")
    class Delete {

        @Test
        @DisplayName("owner can delete their own family member")
        void ownerCanDelete() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));

            service.deleteFamilyMember(42L, ownerUser, 10L);

            verify(repository).delete(familyMember);
        }

        @Test
        @DisplayName("admin can delete any family member")
        void adminCanDelete() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));

            service.deleteFamilyMember(42L, adminUser, 10L);

            verify(repository).delete(familyMember);
        }

        @Test
        @DisplayName("attacker cannot delete another user's family member (IDOR blocked)")
        void attackerCannotDelete() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));

            assertThatThrownBy(() ->
                    service.deleteFamilyMember(42L, attackerUser, 10L))
                    .isInstanceOf(UnauthorizedActionException.class)
                    .hasMessageContaining("You are not authorized to delete this family member");

            verify(repository, never()).delete(any(FamilyMember.class));
        }

        @Test
        @DisplayName("owner cannot delete family member when active tournament registrations exist")
        void cannotDeleteMemberWithActiveTournamentRegistration() {
            when(repository.findById(42L)).thenReturn(Optional.of(familyMember));
            when(sportsEventRegistrationRepository.existsActiveRegistrationForFamilyMember(eq(42L), anyList()))
                    .thenReturn(true);

            assertThatThrownBy(() ->
                    service.deleteFamilyMember(42L, ownerUser, 10L))
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessageContaining("Cannot delete family member while they have active registrations");

            verify(repository, never()).delete(any(FamilyMember.class));
        }

        @Test
        @DisplayName("deleting non-existent member throws ResourceNotFoundException")
        void deleteMissingMember() {
            when(repository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() ->
                    service.deleteFamilyMember(999L, ownerUser, 10L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("not found");
        }
    }

    @Nested
    @DisplayName("adminAddFamilyMemberForUser")
    class AdminAddForOtherUser {

        @Test
        @DisplayName("same-community admin saves family member under target resident user, not admin")
        void adminAddsFamilyMemberForTargetUser() {
            when(appUserRepository.findById(1L)).thenReturn(Optional.of(ownerUser));
            when(repository.save(any(FamilyMember.class))).thenAnswer(inv -> {
                FamilyMember m = inv.getArgument(0);
                m.setId(77L);
                return m;
            });

            FamilyMemberRequest req = FamilyMemberRequest.builder()
                    .name("Priya Sharma")
                    .relation("Spouse")
                    .gender("Female")
                    .dob("1995-04-10")
                    .build();

            FamilyMemberResponse created = service.addFamilyMemberForUser(1L, req, adminUser, 10L);

            ArgumentCaptor<FamilyMember> captor = ArgumentCaptor.forClass(FamilyMember.class);
            verify(repository).save(captor.capture());
            assertThat(captor.getValue().getUser()).isEqualTo(ownerUser);
            assertThat(captor.getValue().getUser().getId()).isEqualTo(1L);
            assertThat(captor.getValue().getCommunity().getId()).isEqualTo(10L);
            assertThat(created.getUserId()).isEqualTo(1L);
            assertThat(created.getName()).isEqualTo("Priya Sharma");
        }

        @Test
        @DisplayName("non-admin user cannot add family member for another user")
        void nonAdminBlockedFromAddingForOtherUser() {
            when(appUserRepository.findById(1L)).thenReturn(Optional.of(ownerUser));

            FamilyMemberRequest req = FamilyMemberRequest.builder().name("Intruder").build();

            assertThatThrownBy(() ->
                    service.addFamilyMemberForUser(1L, req, attackerUser, 10L))
                    .isInstanceOf(UnauthorizedActionException.class)
                    .hasMessageContaining("not authorized");

            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("admin from another community cannot add family member across tenants")
        void crossCommunityAdminBlocked() {
            AppUser otherAdmin = new AppUser();
            otherAdmin.setId(88L);
            otherAdmin.setRole("COMMUNITY_ADMIN");
            otherAdmin.setCommunity(Community.builder().id(20L).build());

            when(appUserRepository.findById(1L)).thenReturn(Optional.of(ownerUser));

            FamilyMemberRequest req = FamilyMemberRequest.builder().name("Cross Tenant").build();

            assertThatThrownBy(() ->
                    service.addFamilyMemberForUser(1L, req, otherAdmin, 20L))
                    .isInstanceOf(UnauthorizedActionException.class)
                    .hasMessageContaining("not authorized");

            verify(repository, never()).save(any());
        }
    }
}
