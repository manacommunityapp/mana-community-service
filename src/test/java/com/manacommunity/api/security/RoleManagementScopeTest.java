package com.manacommunity.api.security;

import com.manacommunity.api.controller.RolePermissionController;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.rbac.presets.RolePresetController;
import com.manacommunity.api.rbac.presets.RolePresetService;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.service.RoleService;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Role changes made by a society's admin stay in that society; the shared templates are the platform's. */
class RoleManagementScopeTest {

    private final RolePermissionService permissions = mock(RolePermissionService.class);
    private final LoggedInUserService signedIn = mock(LoggedInUserService.class);
    private final RoleService roles = mock(RoleService.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final RolePresetService presets = mock(RolePresetService.class);

    private final CommunityModuleService modules = mock(CommunityModuleService.class);

    private RolePermissionController controller;
    private RolePresetController presetController;
    private AppUser admin;

    @BeforeEach
    void setUp() {
        controller = new RolePermissionController(permissions, signedIn, roles, users, modules,
                mock(com.manacommunity.api.rbac.history.RoleHistoryService.class));
        presetController = new RolePresetController(presets, signedIn);
        admin = TestDataBuilder.appUser(1L, "admin@test.com", "COMMUNITY_ADMIN");
        when(signedIn.resolve(any())).thenReturn(admin);
    }

    @Test
    void aSocietyAdminCreatesAndEditsRolesInTheirSociety() {
        controller.createRole(Map.of("name", "GARDENER"), null);
        controller.updateRolePermissions("GARDENER", List.of("View Feed"), null, null);

        verify(roles).createRole("GARDENER", 1L);
        verify(permissions).updateRolePermissions("GARDENER", 1L, List.of("View Feed"));
    }

    @Test
    void anAdminWithoutASocietyCannotReachTheSharedTemplates() {
        admin.setCommunity(null);

        assertThatThrownBy(() -> controller.createRole(Map.of("name", "X"), null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.updateRolePermissions("MEMBER", List.of(), null, null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> presetController.install("AUDITOR", null)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(roles, permissions, presets);
    }

    @Test
    void thePlatformAdministratorEditsTheSharedTemplates() {
        when(signedIn.resolve(any())).thenReturn(TestDataBuilder.superAdmin());

        controller.updateRolePermissions("MEMBER", List.of("View Feed"), null, null);

        verify(permissions).updateRolePermissions("MEMBER", null, List.of("View Feed"));
    }

    @Test
    void aSocietyAdminCannotChangeAPlatformAdministratorsPermissions() {
        when(users.findById(3L)).thenReturn(Optional.of(TestDataBuilder.superAdmin()));

        assertThatThrownBy(() -> controller.updateRolePermissions("MEMBER", List.of("View Feed"), 3L, null))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(permissions);
    }

    @Test
    void theCatalogueMarksModulesTheSocietyHasSwitchedOff() {
        when(modules.getEnabledModuleKeys(1L)).thenReturn(List.of("EVENTS"));

        var catalogue = controller.getCatalogue(null).getBody();

        assertThat(catalogue).filteredOn(m -> m.enabled()).extracting(m -> m.key()).containsExactly("EVENTS");
        assertThat(catalogue).extracting(m -> m.key()).contains("FINANCE_MGMT", "HRM");
    }

    @Test
    void onlyRoleNamesAreTreatedAsRoles() {
        assertThat(List.of("ROLE_SUPER_ADMIN", "SUPER_ADMIN", "COMMUNITY_ADMIN", "Role_Admin")).allMatch(AccessRules::namesARole);
        assertThat(com.manacommunity.api.constants.PermissionConstants.ALL_PERMISSIONS).noneMatch(AccessRules::namesARole);
        assertThat(List.of("Admin", "Manage Finance", "VIEW_ADMIN")).noneMatch(AccessRules::namesARole);
    }
}
