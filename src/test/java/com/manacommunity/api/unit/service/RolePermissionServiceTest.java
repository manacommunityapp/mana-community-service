package com.manacommunity.api.unit.service;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.service.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.controller.*;

import com.manacommunity.api.dto.RoleDetailsResponse;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.model.RolePermission;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.repository.RoleRepository;
import com.manacommunity.api.service.impl.RolePermissionServiceImpl;
import com.manacommunity.api.support.TestDataBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("RolePermissionService")
class RolePermissionServiceTest {

    @Mock RoleRepository roleRepo;
    @Mock RolePermissionRepository rolePermissionRepo;
    @Mock AppUserRepository appUserRepo;
    @Mock com.manacommunity.api.security.AuditService auditService;
    @Mock com.manacommunity.api.rbac.history.RoleHistoryService roleHistory;

    @InjectMocks RolePermissionServiceImpl service;

    @Nested
    @DisplayName("updateRolePermissions")
    class UpdateRole {

        @Test
        @DisplayName("clears old permissions and saves new ones")
        void replacesPermissions() {
            Role role = TestDataBuilder.adminRole();
            when(roleRepo.findByNameIgnoreCaseAndCommunityId("ADMIN", 1L))
                    .thenReturn(Optional.of(role));

            service.updateRolePermissions("ADMIN", 1L, List.of("VIEW_SPORTS_MAIN", "CREATE_EDIT_SPORTS_MAIN"));

            verify(roleRepo).save(role);
            assertThat(role.getPermissions()).hasSize(2);
        }

        @Test
        @DisplayName("blank permission strings are filtered out")
        void filtersBlankPermissions() {
            Role role = TestDataBuilder.adminRole();
            when(roleRepo.findByNameIgnoreCaseAndCommunityId(anyString(), anyLong()))
                    .thenReturn(Optional.of(role));

            service.updateRolePermissions("ADMIN", 1L, List.of("VIEW_SPORTS_MAIN", "", "  "));

            verify(roleRepo).save(role);
            assertThat(role.getPermissions()).hasSize(1);
        }

        @Test
        @DisplayName("duplicate permissions are deduplicated before save")
        void deduplicates() {
            Role role = TestDataBuilder.adminRole();
            when(roleRepo.findByNameIgnoreCaseAndCommunityId(anyString(), anyLong()))
                    .thenReturn(Optional.of(role));

            service.updateRolePermissions("ADMIN", 1L,
                    List.of("VIEW_SPORTS_MAIN", "VIEW_SPORTS_MAIN", "CREATE_EDIT_SPORTS_MAIN"));

            verify(roleRepo).save(role);
            assertThat(role.getPermissions()).hasSize(2);
        }
    }

    @Nested
    @DisplayName("updateUserPermissions")
    class UpdateUser {

        @Test
        @DisplayName("clears old user permissions and saves new ones")
        void replacesUserPermissions() {
            AppUser user = TestDataBuilder.memberUser();
            when(appUserRepo.findById(user.getId())).thenReturn(Optional.of(user));

            service.updateUserPermissions(user.getId(), "MEMBER",
                    List.of("VIEW_SPORTS_MAIN", "VIEW_EVENT_REGISTRATIONS"), 1L);

            verify(rolePermissionRepo).deleteByUserId(user.getId());
            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<RolePermission>> captor = ArgumentCaptor.forClass(List.class);
            verify(rolePermissionRepo).saveAll(captor.capture());
            assertThat(captor.getValue())
                    .allMatch(rp -> rp.getUser() != null && rp.getUser().getId().equals(user.getId()));
        }

        @Test
        @DisplayName("throws ResourceNotFoundException for unknown user")
        void unknownUser() {
            when(appUserRepo.findById(anyLong())).thenReturn(Optional.empty());

            assertThatThrownBy(() ->
                    service.updateUserPermissions(999L, "MEMBER", List.of("VIEW_SPORTS_MAIN"), 1L))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("throws AccessDeniedException when caller is in a different community")
        void crossCommunityAccessDenied() {
            AppUser user = TestDataBuilder.memberUser();
            when(appUserRepo.findById(user.getId())).thenReturn(Optional.of(user));

            assertThatThrownBy(() ->
                    service.updateUserPermissions(user.getId(), "MEMBER", List.of("VIEW_SPORTS_MAIN"), 999L))
                    .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        }

        @Test
        @DisplayName("caches user permission overrides across repeated lookups and evicts on update")
        void cachesAndEvictsUserOverrides() {
            AppUser user = TestDataBuilder.memberUser();
            RolePermission override = RolePermission.builder()
                    .role("MEMBER")
                    .permissionKey("VIEW_SPORTS_MAIN")
                    .user(user)
                    .build();
            when(rolePermissionRepo.findByUserId(user.getId())).thenReturn(List.of(override));
            when(appUserRepo.findById(user.getId())).thenReturn(Optional.of(user));

            List<String> first = service.getEffectivePermissionsForUser(user, 1L);
            List<String> second = service.getEffectivePermissionsForUser(user, 1L);

            assertThat(first).containsExactly("VIEW_SPORTS_MAIN");
            assertThat(second).containsExactly("VIEW_SPORTS_MAIN");
            verify(rolePermissionRepo, times(1)).findByUserId(user.getId());

            service.updateUserPermissions(user.getId(), "MEMBER", List.of("VIEW_EVENTS"), 1L);
            RolePermission updatedOverride = RolePermission.builder()
                    .role("MEMBER")
                    .permissionKey("VIEW_EVENTS")
                    .user(user)
                    .build();
            when(rolePermissionRepo.findByUserId(user.getId())).thenReturn(List.of(updatedOverride));

            List<String> afterUpdate = service.getEffectivePermissionsForUser(user, 1L);
            assertThat(afterUpdate).containsExactly("VIEW_EVENTS");
            // Once by the change itself, to record what it replaces, and once because the cache was cleared.
            verify(rolePermissionRepo, times(3)).findByUserId(user.getId());
        }
    }

    @Nested
    @DisplayName("personal grants and role changes")
    class GrantsAndRoles {

        private RolePermission personal(AppUser user, String key) {
            return RolePermission.builder().role("MEMBER").permissionKey(key).user(user).build();
        }

        private void memberRoleGives(String... keys) {
            Role role = TestDataBuilder.memberRole();
            when(rolePermissionRepo.findAllRoleTemplatesWithRoleEntity()).thenReturn(java.util.Arrays.stream(keys)
                    .map(k -> RolePermission.builder().role("MEMBER").roleEntity(role).permissionKey(k).build()).toList());
        }

        @Test
        @DisplayName("a role name is refused as a permission")
        void roleNamesAreNotPermissions() {
            for (String key : List.of("ROLE_SUPER_ADMIN", "role_admin", "SUPER_ADMIN", " ROLE_ADMIN")) {
                assertThatThrownBy(() -> service.updateRolePermissions("STAFF", 1L, List.of("View Feed", key)))
                        .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class);
                assertThatThrownBy(() -> service.updateUserPermissions(2L, "STAFF", List.of(key), 1L))
                        .isInstanceOf(com.manacommunity.api.exception.InvalidInputException.class);
            }
            verifyNoInteractions(roleRepo, rolePermissionRepo);
        }

        @Test
        @DisplayName("saving what the roles already give stores no personal grant")
        void repeatingTheRolesIsNotPersonal() {
            AppUser user = TestDataBuilder.memberUser();
            memberRoleGives("View Feed", "View Events");
            when(appUserRepo.findById(user.getId())).thenReturn(Optional.of(user));

            service.updateUserPermissions(user.getId(), "MEMBER", List.of("View Events", "View Feed"), 1L);

            verify(rolePermissionRepo).deleteByUserId(user.getId());
            verify(rolePermissionRepo, never()).saveAll(any());
        }

        @Test
        @DisplayName("a copy of built-in permissions is kept when the role has none stored")
        void builtInPermissionsAreNotACopyOfTheRole() {
            AppUser user = TestDataBuilder.memberUser();
            when(rolePermissionRepo.findAllRoleTemplatesWithRoleEntity()).thenReturn(List.of());
            when(appUserRepo.findById(user.getId())).thenReturn(Optional.of(user));

            service.updateUserPermissions(user.getId(), "MEMBER",
                    com.manacommunity.api.constants.PermissionConstants.getPermissionsForRole("MEMBER"), 1L);

            verify(rolePermissionRepo).saveAll(any());
        }

        @Test
        @DisplayName("changing a role reaches holders with a copy of it, and leaves personal grants alone")
        void roleChangeReachesHolders() {
            AppUser copied = TestDataBuilder.memberUser();
            AppUser special = TestDataBuilder.appUser(5L, "five@test.com", "MEMBER");
            memberRoleGives("View Feed", "View Events");
            when(roleRepo.findByNameIgnoreCaseAndCommunityId("MEMBER", 1L))
                    .thenReturn(Optional.of(TestDataBuilder.memberRole()));
            when(rolePermissionRepo.findPersonalGrantsOfHolders("MEMBER", 1L)).thenReturn(List.of(
                    personal(copied, "View Feed"), personal(copied, "View Events"),
                    personal(special, "View Feed"), personal(special, "Manage Billing")));

            service.updateRolePermissions("MEMBER", 1L, List.of("View Feed"));

            verify(rolePermissionRepo).deleteByUserId(copied.getId());
            verify(rolePermissionRepo, never()).deleteByUserId(special.getId());
        }

        @Test
        @DisplayName("reassigned roles take effect at once and are audited")
        void reassignedRoles() {
            AppUser user = TestDataBuilder.memberUser();
            memberRoleGives("View Feed");
            when(rolePermissionRepo.findByUserId(user.getId()))
                    .thenReturn(List.of(personal(user, "Manage Billing"))).thenReturn(List.of());
            assertThat(service.getEffectivePermissionsForUser(user, 1L)).containsExactly("Manage Billing");

            service.rolesReassigned(user.getId(), "STAFF", "MEMBER");

            assertThat(service.getEffectivePermissionsForUser(user, 1L)).containsExactly("View Feed");
            verify(auditService).record(com.manacommunity.api.security.AuditAction.ROLE_CHANGED,
                    com.manacommunity.api.security.AuditModule.ADMIN, "AppUser", "2", "STAFF", "MEMBER");
        }
    }

    @Nested
    @DisplayName("role details and deleting a role")
    class DetailsAndDelete {

        private Role role(long id, String name, Long communityId, String... keys) {
            Role role = TestDataBuilder.role(id, name, communityId);
            role.setPermissions(new java.util.HashSet<>());
            for (String key : keys) {
                role.getPermissions().add(RolePermission.builder().id(id * 100 + role.getPermissions().size())
                        .role(name).roleEntity(role).permissionKey(key).build());
            }
            return role;
        }

        @Test
        @DisplayName("an empty society copy shows the shared permissions that still apply")
        void emptyCopyShowsTheSharedPermissions() {
            when(roleRepo.findAll()).thenReturn(List.of(role(1L, "GARDENER", null, "View Feed"), role(2L, "GARDENER", 1L)));

            var details = service.getRoleDetails(1L);

            assertThat(details).singleElement().satisfies(d -> {
                assertThat(d.getPermissions()).containsExactly("View Feed");
                assertThat(d.getSource()).isEqualTo("SHARED");
                assertThat(d.isResettable()).isTrue();
                assertThat(d.isStandard()).isTrue();
            });
        }

        @Test
        @DisplayName("a society's own settings win, and a custom role has nothing to reset to")
        void ownSettingsWin() {
            when(roleRepo.findAll()).thenReturn(List.of(role(2L, "GARDENER", 1L, "View Events")));

            assertThat(service.getRoleDetails(1L)).singleElement().satisfies(d -> {
                assertThat(d.getPermissions()).containsExactly("View Events");
                assertThat(d.getSource()).isEqualTo("SOCIETY");
                assertThat(d.isResettable()).isFalse();
                assertThat(d.isStandard()).isFalse();
            });
        }

        @Test
        @DisplayName("a template that comes with the app goes back to its built-in set, one the platform added does not")
        void platformTemplates() {
            when(roleRepo.findAll()).thenReturn(List.of(role(1L, "TREASURER", null, "View Feed"), role(2L, "GARDENER", null, "View Feed")));

            assertThat(service.getRoleDetails(null))
                    .extracting(RoleDetailsResponse::getName, RoleDetailsResponse::isResettable, RoleDetailsResponse::isStandard)
                    .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("TREASURER", true, true),
                            org.assertj.core.groups.Tuple.tuple("GARDENER", false, false));
        }

        @Test
        @DisplayName("only an unused custom role can be deleted")
        void deletesOnlyUnusedCustomRoles() {
            Role gardener = role(2L, "GARDENER", 1L);
            when(roleRepo.findByNameIgnoreCaseAndCommunityId("GARDENER", 1L)).thenReturn(Optional.of(gardener));
            when(roleRepo.findByNameIgnoreCaseAndCommunityId("MEMBER", 1L)).thenReturn(Optional.of(role(3L, "MEMBER", 1L)));
            when(appUserRepo.countHoldersOfRole(2L)).thenReturn(1L, 0L);

            assertThatThrownBy(() -> service.deleteRole("MEMBER", 1L)).hasMessageContaining("standard role");
            assertThatThrownBy(() -> service.deleteRole("GARDENER", 1L)).hasMessageContaining("People still hold");
            verify(roleRepo, never()).delete(any());

            service.deleteRole("gardener", 1L);
            verify(roleRepo).delete(gardener);
        }
    }
}
