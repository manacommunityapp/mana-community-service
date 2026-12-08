package com.manacommunity.api.rbac.presets;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.service.RolePermissionService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReadOnlyRoleTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletResponse run(String method, String uri, String... roles) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("u", "x",
                java.util.Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList()));
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        new ReadOnlyRoleFilter().doFilter(request, response, chain);
        response.setCharacterEncoding("UTF-8");
        if (response.getStatus() == 200) {
            verify(chain).doFilter(any(), any());
        } else {
            verify(chain, never()).doFilter(any(), any());
        }
        return response;
    }

    @Test
    @DisplayName("a view-only admin can look but nothing changes: every write is refused, except signing out")
    void viewOnlyCannotChange() throws Exception {
        assertThat(run("GET", "/api/notices", "ROLE_VIEW_ONLY_ADMIN").getStatus()).isEqualTo(200);
        MockHttpServletResponse refused = run("POST", "/api/notices", "ROLE_VIEW_ONLY_ADMIN");
        assertThat(refused.getStatus()).isEqualTo(403);
        assertThat(refused.getContentAsString()).contains("view information but not change");
        assertThat(run("PUT", "/api/users/5", "ROLE_VIEW_ONLY_ADMIN").getStatus()).isEqualTo(403);
        assertThat(run("DELETE", "/api/pets/1", "ROLE_VIEW_ONLY_ADMIN").getStatus()).isEqualTo(403);
        assertThat(run("POST", "/api/auth/logout", "ROLE_VIEW_ONLY_ADMIN").getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("downloads are blocked for a view-only admin; an auditor may download accounting files only")
    void downloads() throws Exception {
        assertThat(run("GET", "/api/finance/maintenance/statement/export", "ROLE_VIEW_ONLY_ADMIN").getStatus()).isEqualTo(403);
        assertThat(run("GET", "/api/finance/maintenance/statement/export", "ROLE_AUDITOR").getStatus()).isEqualTo(200);
        assertThat(run("GET", "/api/invoices/12/pdf", "ROLE_VIEW_ONLY_ADMIN").getStatus()).isEqualTo(403);
        assertThat(run("GET", "/api/residents/export/csv", "ROLE_AUDITOR").getStatus()).isEqualTo(403);
        assertThat(run("GET", "/api/documents/9/download", "ROLE_AUDITOR").getStatus()).isEqualTo(403);
        assertThat(run("GET", "/api/finance/reports/trial-balance", "ROLE_AUDITOR").getStatus()).isEqualTo(200);
        assertThat(run("POST", "/api/finance/expenses", "ROLE_AUDITOR").getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("files handed out by plainly named addresses are downloads too")
    void unnamedDownloads() throws Exception {
        for (String uri : new String[] {"/api/finance/maintenance/bills/statement", "/api/calendar/ics",
                "/api/vendor/documents/4/file", "/api/events/reports/jobs/abc", "/api/residents/%65xport",
                "/api/residents/export;v=1"}) {
            assertThat(run("GET", uri, "ROLE_VIEW_ONLY_ADMIN").getStatus()).as(uri).isEqualTo(403);
        }
        assertThat(run("GET", "/api/finance/maintenance/bills/statement", "ROLE_AUDITOR").getStatus()).isEqualTo(200);
        assertThat(ReadOnlyPolicy.check("GET", "/api/v1/kitty-ledger/cycles/1/statement", false, "CSV").allowed()).isFalse();
        assertThat(ReadOnlyPolicy.check("GET", "/api/v1/kitty-ledger/cycles/1/statement", false, "json").allowed()).isTrue();
        assertThat(run("GET", "/api/files/12", "ROLE_VIEW_ONLY_ADMIN").getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("other roles are untouched, and a super admin is never held to a read-only role")
    void othersPass() throws Exception {
        assertThat(run("POST", "/api/notices", "ROLE_COMMUNITY_ADMIN").getStatus()).isEqualTo(200);
        assertThat(run("POST", "/api/notices", "ROLE_SUPER_ADMIN", "ROLE_AUDITOR").getStatus()).isEqualTo(200);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/notices");
        FilterChain chain = mock(FilterChain.class);
        new ReadOnlyRoleFilter().doFilter(request, new MockHttpServletResponse(), chain);
        verify(chain).doFilter(any(), any());
    }

    @Test
    @DisplayName("presets are built from the permissions that exist and installed into the society")
    void presets() {
        RolePermissionService permissions = mock(RolePermissionService.class);
        when(permissions.getAllRolePermissions(5L)).thenReturn(Map.of("ADMIN", List.of("View Finance", "Manage Finance",
                "View Notices", "Create Notices", "View Sports", "View Polls", "Manage Polls", "View Audit Logs")));
        when(permissions.getAllRolePermissions(null)).thenReturn(Map.of("TEMPLATE", List.of("View Expenses", "View Gate")));
        RolePresetService service = new RolePresetService(permissions);

        assertThat(service.permissionsFor("VIEW_ONLY_ADMIN", 5L)).containsExactlyInAnyOrder("View Finance", "View Notices",
                "View Sports", "View Polls", "View Audit Logs", "View Expenses", "View Gate");
        assertThat(service.permissionsFor("AUDITOR", 5L)).containsExactlyInAnyOrder("View Finance", "View Audit Logs", "View Expenses");
        assertThat(service.permissionsFor("UTILITY_MANAGER", 5L)).containsExactlyInAnyOrder("View Notices", "Create Notices",
                "View Polls", "Manage Polls");

        RolePresetService.Installed installed = service.install("auditor", 5L);
        assertThat(installed.name()).isEqualTo("AUDITOR");
        verify(permissions).updateRolePermissions(eq("AUDITOR"), eq(5L), any());
        assertThatThrownBy(() -> service.install("CHAIRMAN", 5L)).isInstanceOf(InvalidInputException.class);

        RolePresetService empty = new RolePresetService(mock(RolePermissionService.class));
        assertThatThrownBy(() -> empty.install("AUDITOR", 5L)).hasMessageContaining("no permissions");
    }
}
