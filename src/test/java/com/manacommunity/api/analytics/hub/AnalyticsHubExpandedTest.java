package com.manacommunity.api.analytics.hub;

import com.manacommunity.api.analytics.hub.provider.EducationWorkspaceAnalyticsProvider;
import com.manacommunity.api.analytics.hub.provider.MyActivityAnalyticsProvider;
import com.manacommunity.api.analytics.hub.provider.MyEducationAnalyticsProvider;
import com.manacommunity.api.analytics.hub.provider.MyWorkAnalyticsProvider;
import com.manacommunity.api.analytics.hub.provider.PartnerWorkspaceAnalyticsProvider;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AnalyticsHubExpandedTest {

    @Test
    void personalAndWorkspaceProvidersAuthorizeCorrectly() {
        AnalyticsSql sql = mock(AnalyticsSql.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PermissionCheckService perms = mock(PermissionCheckService.class);
        CommunityModuleService modules = mock(CommunityModuleService.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);

        MyEducationAnalyticsProvider myEdu = new MyEducationAnalyticsProvider(sql);
        MyActivityAnalyticsProvider myAct = new MyActivityAnalyticsProvider(sql);
        MyWorkAnalyticsProvider myWork = new MyWorkAnalyticsProvider(sql);
        EducationWorkspaceAnalyticsProvider eduWs = new EducationWorkspaceAnalyticsProvider(sql, jdbc);
        PartnerWorkspaceAnalyticsProvider partnerWs = new PartnerWorkspaceAnalyticsProvider(sql);

        AnalyticsHubService service = new AnalyticsHubService(
                List.of(myEdu, myAct, myWork, eduWs, partnerWs), perms, modules, loggedIn);

        // Resident / Parent (not staff, not vendor) -> sees PERSONAL modules only
        UserPrincipal residentPrincipal = mock(UserPrincipal.class);
        AppUser resident = mock(AppUser.class);
        when(resident.getId()).thenReturn(42L);
        when(resident.hasRole(anyString())).thenReturn(false);
        when(loggedIn.resolve(residentPrincipal)).thenReturn(resident);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(42L))).thenReturn(0);

        List<String> residentKeys = service.modulesFor(residentPrincipal).stream().map(AnalyticsModule::key).toList();
        assertTrue(residentKeys.containsAll(List.of("my-education", "my-activity", "my-work")));
        assertFalse(residentKeys.contains("education-workspace"));
        assertFalse(residentKeys.contains("partner-workspace"));

        // School Principal / Teacher (active education_institution_members row) -> also sees education-workspace
        UserPrincipal teacherPrincipal = mock(UserPrincipal.class);
        AppUser teacher = mock(AppUser.class);
        when(teacher.getId()).thenReturn(99L);
        when(teacher.hasRole(anyString())).thenReturn(false);
        when(loggedIn.resolve(teacherPrincipal)).thenReturn(teacher);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(99L))).thenReturn(1);

        List<String> teacherKeys = service.modulesFor(teacherPrincipal).stream().map(AnalyticsModule::key).toList();
        assertTrue(teacherKeys.contains("education-workspace"));
        assertFalse(teacherKeys.contains("partner-workspace"));

        // Vendor -> sees partner-workspace + personal modules
        UserPrincipal vendorPrincipal = mock(UserPrincipal.class);
        AppUser vendor = mock(AppUser.class);
        when(vendor.getId()).thenReturn(77L);
        when(vendor.hasRole("VENDOR")).thenReturn(true);
        when(loggedIn.resolve(vendorPrincipal)).thenReturn(vendor);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(77L))).thenReturn(0);

        List<String> vendorKeys = service.modulesFor(vendorPrincipal).stream().map(AnalyticsModule::key).toList();
        assertTrue(vendorKeys.contains("partner-workspace"));
        assertFalse(vendorKeys.contains("education-workspace"));
    }
}
