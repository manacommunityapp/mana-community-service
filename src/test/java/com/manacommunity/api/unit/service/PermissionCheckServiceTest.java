package com.manacommunity.api.unit.service;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.service.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.controller.*;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.model.RolePermission;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.support.TestDataBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("PermissionCheckService")
class PermissionCheckServiceTest {

    @Mock RolePermissionRepository rolePermissionRepository;
    @Mock LoggedInUserService loggedInUserService;

    @InjectMocks PermissionCheckService permissionCheckService;

    private UserPrincipal principal(AppUser user) {
        return new UserPrincipal(user.getId(), user.getEmail(), "pw",
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())));
    }

    @Nested
    @DisplayName("hasAnyPermission")
    class HasAny {

        @Test
        @DisplayName("SUPER_ADMIN always returns true without hitting DB")
        void superAdminBypass() {
            AppUser superAdmin = TestDataBuilder.superAdmin();
            when(loggedInUserService.resolve(any())).thenReturn(superAdmin);

            boolean result = permissionCheckService.hasAnyPermission(
                    principal(superAdmin), "VIEW_SPORTS_MAIN");

            assertThat(result).isTrue();
            verifyNoInteractions(rolePermissionRepository);
        }

        @Test
        @DisplayName("ADMIN always returns true without hitting DB")
        void adminBypass() {
            AppUser admin = TestDataBuilder.adminUser();
            when(loggedInUserService.resolve(any())).thenReturn(admin);

            boolean result = permissionCheckService.hasAnyPermission(
                    principal(admin), "VIEW_SPORTS_MAIN");

            assertThat(result).isTrue();
            verifyNoInteractions(rolePermissionRepository);
        }

        @Test
        @DisplayName("COMMUNITY_ADMIN always returns true without hitting DB")
        void communityAdminBypass() {
            AppUser commAdmin = TestDataBuilder.appUser(5L, "comm@test.com", "COMMUNITY_ADMIN");
            when(loggedInUserService.resolve(any())).thenReturn(commAdmin);

            boolean result = permissionCheckService.hasAnyPermission(
                    principal(commAdmin), "VIEW_SPORTS_MAIN");

            assertThat(result).isTrue();
            verifyNoInteractions(rolePermissionRepository);
        }

        @Test
        @DisplayName("user with matching user-specific permission returns true")
        void userSpecificPermission() {
            AppUser staff = TestDataBuilder.appUser(10L, "staff@test.com", "STAFF");
            Role role = TestDataBuilder.role(15L, "STAFF", 1L);
            RolePermission rp = TestDataBuilder.rolePermission(role, "VIEW_SPORTS_MAIN");
            rp.setUser(staff);

            when(loggedInUserService.resolve(any())).thenReturn(staff);
            when(rolePermissionRepository.findByUserId(staff.getId())).thenReturn(List.of(rp));

            assertThat(permissionCheckService.hasAnyPermission(
                    principal(staff), "VIEW_SPORTS_MAIN")).isTrue();
        }

        @Test
        @DisplayName("user with no matching permission returns false")
        void noMatchingPermission() {
            AppUser member = TestDataBuilder.memberUser();
            when(loggedInUserService.resolve(any())).thenReturn(member);
            when(rolePermissionRepository.findByUserId(member.getId())).thenReturn(List.of());
            when(rolePermissionRepository.findPermissionKeysForRole("MEMBER", 1L)).thenReturn(List.of());

            assertThat(permissionCheckService.hasAnyPermission(
                    principal(member), "CREATE_EDIT_SPORTS_MAIN")).isFalse();
        }

        @Test
        @DisplayName("role-based permission used as fallback when no user-specific rows exist")
        void roleBasedFallback() {
            AppUser member = TestDataBuilder.memberUser();
            Role role = TestDataBuilder.memberRole();
            RolePermission rp = TestDataBuilder.rolePermission(role, "VIEW_SPORTS_MAIN");

            when(loggedInUserService.resolve(any())).thenReturn(member);
            when(rolePermissionRepository.findByUserId(member.getId())).thenReturn(List.of());
            when(rolePermissionRepository.findPermissionKeysForRole("MEMBER", 1L)).thenReturn(List.of(rp.getPermissionKey()));

            assertThat(permissionCheckService.hasAnyPermission(
                    principal(member), "VIEW_SPORTS_MAIN")).isTrue();
        }

        @Test
        @DisplayName("comma-separated non-admin roles match permissions correctly")
        void commaSeparatedRoles() {
            AppUser user = TestDataBuilder.memberUser();
            user.setRole("RESIDENT, VOLUNTEER");
            Role role = TestDataBuilder.role(20L, "VOLUNTEER", 1L);
            RolePermission rp = TestDataBuilder.rolePermission(role, "VIEW_SPORTS_MAIN");

            when(loggedInUserService.resolve(any())).thenReturn(user);
            when(rolePermissionRepository.findByUserId(user.getId())).thenReturn(List.of());
            when(rolePermissionRepository.findPermissionKeysForRole("RESIDENT", 1L)).thenReturn(List.of());
            when(rolePermissionRepository.findPermissionKeysForRole("VOLUNTEER", 1L)).thenReturn(List.of(rp.getPermissionKey()));

            assertThat(permissionCheckService.hasAnyPermission(
                    principal(user), "VIEW_SPORTS_MAIN")).isTrue();
        }
    }

    @Nested
    @DisplayName("requireAnyPermission")
    class RequireAny {

        @Test
        @DisplayName("throws AccessDeniedException when permission is missing")
        void throwsWhenMissing() {
            AppUser member = TestDataBuilder.memberUser();
            when(loggedInUserService.resolve(any())).thenReturn(member);
            when(rolePermissionRepository.findByUserId(anyLong())).thenReturn(List.of());
            when(rolePermissionRepository.findPermissionKeysForRole(anyString(), any())).thenReturn(List.of());

            assertThatThrownBy(() ->
                    permissionCheckService.requireAnyPermission(
                            principal(member), "CREATE_EDIT_SPORTS_MAIN"))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessageContaining("CREATE_EDIT_SPORTS_MAIN");
        }

        @Test
        @DisplayName("does not throw when user has any of the required permissions")
        void doesNotThrowWhenGranted() {
            AppUser staff = TestDataBuilder.appUser(10L, "staff@test.com", "STAFF");
            Role role = TestDataBuilder.role(15L, "STAFF", 1L);
            RolePermission rp = TestDataBuilder.rolePermission(role, "CREATE_EDIT_SPORTS_MAIN");

            when(loggedInUserService.resolve(any())).thenReturn(staff);
            when(rolePermissionRepository.findByUserId(staff.getId())).thenReturn(List.of(rp));

            assertThatCode(() ->
                    permissionCheckService.requireAnyPermission(
                            principal(staff), "CREATE_EDIT_SPORTS_MAIN", "VIEW_SPORTS_MAIN"))
                    .doesNotThrowAnyException();
        }
    }
}
