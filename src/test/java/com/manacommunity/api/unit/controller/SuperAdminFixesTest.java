package com.manacommunity.api.unit.controller;

import com.manacommunity.api.analytics.controller.PilotKpiController;
import com.manacommunity.api.analytics.dto.PilotKpisResponse;
import com.manacommunity.api.analytics.service.PilotKpiService;
import com.manacommunity.api.education.service.EducationAccessSupport;
import com.manacommunity.api.education.service.EducationSuperAdminService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SuperAdminFixesTest {

    @Test
    void pilotKpisDefaultsDateRangeWhenFromAndToOmitted() {
        PilotKpiService kpiService = mock(PilotKpiService.class);
        PilotKpisResponse expected = PilotKpisResponse.builder().build();
        when(kpiService.getPilotKpis(any(), any(), any(), any(), any(), any())).thenReturn(expected);

        PilotKpiController controller = new PilotKpiController(kpiService);
        UserPrincipal principal = mock(UserPrincipal.class);
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))).when(principal).getAuthorities();
        when(principal.getCommunityId()).thenReturn(1L);

        ResponseEntity<PilotKpisResponse> ok = controller.getPilotKpis(null, null, null, null, null, null, principal);
        assertThat(ok.getStatusCode().value()).isEqualTo(200);
        assertThat(ok.getBody()).isSameAs(expected);

        ArgumentCaptor<LocalDate> fromCap = ArgumentCaptor.forClass(LocalDate.class);
        ArgumentCaptor<LocalDate> toCap = ArgumentCaptor.forClass(LocalDate.class);
        verify(kpiService).getPilotKpis(eq(1L), fromCap.capture(), toCap.capture(), isNull(), isNull(), isNull());
        assertThat(toCap.getValue()).isEqualTo(LocalDate.now());
        assertThat(fromCap.getValue()).isEqualTo(LocalDate.now().minusDays(29));

        ResponseEntity<PilotKpisResponse> badRange = controller.getPilotKpis(
                1L, LocalDate.of(2026, 5, 10), LocalDate.of(2026, 5, 1), null, null, null, principal);
        assertThat(badRange.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void educationSuperAdminQueriesUseActualSchemaColumns() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EducationAccessSupport access = mock(EducationAccessSupport.class);
        UserPrincipal actor = mock(UserPrincipal.class);
        when(access.superAdmin(actor)).thenReturn(true);
        when(jdbc.queryForList(anyString())).thenReturn(List.of());
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of("id", 1L)));

        EducationSuperAdminService service = new EducationSuperAdminService(jdbc, access);
        service.directory(actor, null, "academy");
        service.verifications(actor, null);
        service.groupAnalytics(actor, 1L);

        ArgumentCaptor<String> varargSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(3)).queryForList(varargSql.capture(), any(Object[].class));
        assertThat(varargSql.getAllValues().get(0))
                .contains("i.address AS city")
                .contains("COALESCE(i.address,'')")
                .doesNotContain("i.city");
        assertThat(varargSql.getAllValues().get(2))
                .contains("i.address AS city")
                .doesNotContain("i.city");

        ArgumentCaptor<String> verSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(verSql.capture());
        assertThat(verSql.getValue())
                .contains("v.review_note AS notes")
                .doesNotContain("v.notes");
    }
}
