package com.manacommunity.api.unit.service;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.service.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.controller.*;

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
            verify(rolePermissionRepo, times(2)).findByUserId(user.getId());
        }
    }
}
