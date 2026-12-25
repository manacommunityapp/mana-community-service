package com.manacommunity.api.analytics.hub;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnalyticsHubServiceTest {

    private final PermissionCheckService permissions = mock(PermissionCheckService.class);
    private final CommunityModuleService modules = mock(CommunityModuleService.class);
    private final LoggedInUserService users = mock(LoggedInUserService.class);
    private final UserPrincipal principal = mock(UserPrincipal.class);
    private final AppUser user = mock(AppUser.class);

    private final AnalyticsProvider helpdesk = provider("helpdesk", AnalyticsModule.Scope.COMMUNITY, "HELPDESK");
    private final AnalyticsProvider platform = provider("platform", AnalyticsModule.Scope.PLATFORM, null);
    private final AnalyticsProvider personal = provider("me", AnalyticsModule.Scope.PERSONAL, null);
    private final AnalyticsHubService service = new AnalyticsHubService(
            List.of(helpdesk, platform, personal), permissions, modules, users);

    @BeforeEach
    void resident() {
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(7L);
        when(user.getId()).thenReturn(70L);
        when(user.getCommunity()).thenReturn(community);
        when(users.resolve(principal)).thenReturn(user);
        when(modules.getEnabledModuleKeys(7L)).thenReturn(List.of("HELPDESK"));
    }

    @Test
    void residentSeesOnlyTheirOwnFigures() {
        assertThat(keys()).containsExactly("me");
        assertThatThrownBy(() -> service.report(principal, "helpdesk", "overview", null, null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.report(principal, "platform", "overview", null, null))
                .isInstanceOf(AccessDeniedException.class);
        verify(helpdesk, never()).build(any(), any(), any());
    }

    @Test
    void permissionHolderGetsTheirOwnSocietyWhileTheModuleIsOn() {
        when(permissions.hasAnyPermission(eq(principal), any(String[].class))).thenReturn(true);
        assertThat(keys()).containsExactlyInAnyOrder("helpdesk", "me");

        service.report(principal, "helpdesk", "overview", null, LocalDate.of(2026, 3, 31));
        ArgumentCaptor<AnalyticsQuery> query = ArgumentCaptor.forClass(AnalyticsQuery.class);
        verify(helpdesk).build(eq("overview"), query.capture(), any());
        assertThat(query.getValue()).isEqualTo(
                new AnalyticsQuery(7L, 70L, LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 31)));

        when(modules.getEnabledModuleKeys(7L)).thenReturn(List.of());
        assertThat(keys()).containsExactly("me");
    }

    @Test
    void superAdministratorGetsPlatformFigures() {
        when(user.hasRole("SUPER_ADMIN")).thenReturn(true);
        assertThat(keys()).contains("platform");
    }

    @Test
    void unknownPagesAndPeriodsAreRefused() {
        assertThatThrownBy(() -> service.report(principal, "me", "nothing", null, null))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        LocalDate day = LocalDate.of(2026, 1, 1);
        assertThatThrownBy(() -> service.report(principal, "me", "overview", day, day.minusDays(1)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        assertThatThrownBy(() -> service.report(principal, "me", "overview", day, day.plusYears(2)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }

    private List<String> keys() {
        return service.modulesFor(principal).stream().map(AnalyticsModule::key).toList();
    }

    private static AnalyticsProvider provider(String key, AnalyticsModule.Scope scope, String moduleKey) {
        AnalyticsProvider provider = mock(AnalyticsProvider.class);
        when(provider.module()).thenReturn(new AnalyticsModule(key, key, "Group", "", scope,
                moduleKey == null ? List.of() : List.of(moduleKey), List.of("Some Permission"),
                List.of(new AnalyticsModule.Page("overview", "Overview", ""))));
        return provider;
    }
}
