package com.manacommunity.api.testing.contract;

import com.manacommunity.api.healthcare.controller.DiagnosticsSlaController;
import com.manacommunity.api.healthcare.controller.DoctorUtilizationController;
import com.manacommunity.api.healthcare.controller.NoShowController;
import com.manacommunity.api.healthcare.controller.ProviderCredentialController;
import com.manacommunity.api.healthcare.entity.AppointmentNoShow;
import com.manacommunity.api.healthcare.entity.DiagnosticsSla;
import com.manacommunity.api.healthcare.entity.ProviderCredential;
import com.manacommunity.api.healthcare.service.DiagnosticsSlaService;
import com.manacommunity.api.healthcare.service.DoctorUtilizationService;
import com.manacommunity.api.healthcare.service.NoShowService;
import com.manacommunity.api.healthcare.service.ProviderCredentialService;
import com.manacommunity.api.platform.tenant.TenantRateLimitService;
import com.manacommunity.api.resident.household.HouseholdController;
import com.manacommunity.api.resident.household.HouseholdService;
import com.manacommunity.api.resident.household.HouseholdVehicleDto;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        HouseholdController.class,
        DoctorUtilizationController.class,
        ProviderCredentialController.class,
        DiagnosticsSlaController.class,
        NoShowController.class
})
class Category6DomainSyncControllerTest extends BaseWebMvcTest {

    @MockitoBean private HouseholdService householdService;
    @MockitoBean private LoggedInUserService loggedInUserService;
    @MockitoBean private DoctorUtilizationService utilizationService;
    @MockitoBean private ProviderCredentialService credentialService;
    @MockitoBean private DiagnosticsSlaService slaService;
    @MockitoBean private NoShowService noShowService;

    private Authentication auth(long userId, long communityId) {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        UserPrincipal principal = new UserPrincipal(
                userId, "resident" + userId + "@mana.test", "secret", authorities, null, communityId);
        return new UsernamePasswordAuthenticationToken(principal, null, authorities);
    }

    @Test
    void householdVehiclesCrudAndHealthcareOpsEndpointsRespondCleanly() throws Exception {
        when(tenantRateLimitService.checkTenant(any()))
                .thenReturn(new TenantRateLimitService.TenantRateLimitResult(true, 600, 599, 9_999_999_999L));

        Authentication userAuth = auth(42L, 10L);
        AppUser appUser = new AppUser();
        appUser.setId(42L);
        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(appUser);

        HouseholdVehicleDto vDto = HouseholdVehicleDto.builder()
                .id(15L)
                .householdId(300L)
                .vehicleNumber("KA01AB1234")
                .vehicleType("CAR")
                .brandModel("Hyundai Creta")
                .isActive(true)
                .build();

        when(householdService.getMyVehicles(appUser)).thenReturn(List.of(vDto));
        when(householdService.addMyVehicle(eq(appUser), any())).thenReturn(vDto);
        when(householdService.updateMyVehicle(eq(appUser), eq(15L), any())).thenReturn(vDto);
        doNothing().when(householdService).removeMyVehicle(appUser, 15L);

        mockMvc.perform(get("/api/households/my/vehicles").with(authentication(userAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].vehicleNumber").value("KA01AB1234"));

        mockMvc.perform(post("/api/households/my/vehicles").with(authentication(userAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleNumber\":\"KA01AB1234\",\"vehicleType\":\"CAR\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(15));

        mockMvc.perform(put("/api/households/my/vehicles/15").with(authentication(userAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"color\":\"White\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(15));

        mockMvc.perform(delete("/api/households/my/vehicles/15").with(authentication(userAuth)).with(csrf()))
                .andExpect(status().isOk());

        when(utilizationService.getSummary(eq(10L), any(), any()))
                .thenReturn(Map.of("totalSlots", 100, "bookedSlots", 80, "utilizationPct", 80.0));
        mockMvc.perform(get("/api/healthcare/utilization/summary")
                        .param("communityId", "10")
                        .with(authentication(userAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.utilizationPct").value(80.0));

        ProviderCredential cred = new ProviderCredential();
        cred.setId(21L);
        cred.setExpiryDate(LocalDate.now().plusDays(10));
        when(credentialService.getExpiring(10L, 30)).thenReturn(List.of(cred));
        when(credentialService.updateCredential(eq(21L), eq(10L), any())).thenReturn(cred);

        mockMvc.perform(get("/api/healthcare/credentials/expiring")
                        .param("communityId", "10")
                        .param("days", "30")
                        .with(authentication(userAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(21));

        mockMvc.perform(put("/api/healthcare/credentials/21").with(authentication(userAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"credentialNumber\":\"MED-99\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(21));

        DiagnosticsSla sla = new DiagnosticsSla();
        sla.setId(31L);
        sla.setBreach(true);
        when(slaService.getBreaches(10L)).thenReturn(List.of(sla));
        when(slaService.getByPatient(10L, 42L)).thenReturn(List.of(sla));
        when(slaService.updateStatus(eq(31L), eq("DELIVERED"), any())).thenReturn(sla);

        mockMvc.perform(get("/api/healthcare/diagnostics/breached").with(authentication(userAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(31));

        mockMvc.perform(get("/api/healthcare/diagnostics/patient/42").with(authentication(userAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(31));

        mockMvc.perform(put("/api/healthcare/diagnostics/31/status").with(authentication(userAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(31));

        AppointmentNoShow ns = new AppointmentNoShow();
        ns.setId(41L);
        ns.setFeeWaived(false);
        ns.setFeeCharged(new BigDecimal("250.00"));
        when(noShowService.confirmNoShow(eq(41L), eq(42L), any())).thenReturn(ns);

        mockMvc.perform(put("/api/healthcare/no-shows/41/confirm").with(authentication(userAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fee\":250}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feeWaived").value(false));
    }
}
