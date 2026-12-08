package com.manacommunity.api.testing.contract;

import com.manacommunity.api.adtech.controller.AdTechController;
import com.manacommunity.api.adtech.dto.AdTechDtos.*;
import com.manacommunity.api.adtech.service.AdServingService;
import com.manacommunity.api.adtech.service.AdTechCampaignManagementService;
import com.manacommunity.api.communityops.dashboard.CommunityOpsDashboardController;
import com.manacommunity.api.communityops.dashboard.CommunityOpsDashboardService;
import com.manacommunity.api.communityops.dashboard.CommunityOpsSnapshot;
import com.manacommunity.api.mobile.schoolbus.*;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.pet.controller.PetController;
import com.manacommunity.api.pet.dto.PetServiceDtos.*;
import com.manacommunity.api.pet.repository.PetRepository;
import com.manacommunity.api.pet.service.PetServiceMarketplaceService;
import com.manacommunity.api.platform.tenant.TenantRateLimitService;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.vendor.controller.VmsProcurementController;
import com.manacommunity.api.vendor.dto.VmsProcurementDtos.*;
import com.manacommunity.api.vendor.service.VmsProcurementService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        AdTechController.class,
        PetController.class,
        SchoolBusController.class,
        CommunityOpsDashboardController.class,
        VmsProcurementController.class
})
@org.springframework.context.annotation.Import(Category7DomainSyncControllerTest.MethodSecurityTestConfig.class)
class Category7DomainSyncControllerTest extends BaseWebMvcTest {

    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity(prePostEnabled = true)
    static class MethodSecurityTestConfig {
    }

    @MockitoBean private AdServingService adServingService;
    @MockitoBean private AdTechCampaignManagementService adTechManagementService;
    @MockitoBean private PetRepository petRepository;
    @MockitoBean private PetServiceMarketplaceService petServiceMarketplaceService;
    @MockitoBean private SchoolBusRepository busRepo;
    @MockitoBean private RegisteredChildRepository childRepo;
    @MockitoBean private BusTripLogRepository tripRepo;
    @MockitoBean private SchoolBusGeofenceConfigRepository geofenceRepo;
    @MockitoBean private CommunityOpsDashboardService opsDashboardService;
    @MockitoBean private CommunityRepository communityRepository;
    @MockitoBean private PermissionCheckService permissionCheckService;
    @MockitoBean private VmsProcurementService vmsProcurementService;
    @MockitoBean private LoggedInUserService loggedInUserService;

    private Authentication auth(long userId, long communityId, String role) {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role));
        UserPrincipal principal = new UserPrincipal(
                userId, "user" + userId + "@mana.test", "secret", authorities, null, communityId);
        return new UsernamePasswordAuthenticationToken(principal, null, authorities);
    }

    private void stubRateLimit() {
        when(tenantRateLimitService.checkTenant(any()))
                .thenReturn(new TenantRateLimitService.TenantRateLimitResult(true, 600, 599, 9_999_999_999L));
    }

    @Test
    void adTechAuthoringLeadsActivationsAndSecurityBoundariesWork() throws Exception {
        stubRateLimit();
        Authentication adminAuth = auth(1L, 10L, "COMMUNITY_ADMIN");
        Authentication userAuth = auth(42L, 10L, "USER");

        AppUser resident = new AppUser();
        resident.setId(42L);
        Community c10 = new Community();
        c10.setId(10L);
        resident.setCommunity(c10);
        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(resident);

        String campaignId = UUID.randomUUID().toString();
        String leadId = UUID.randomUUID().toString();

        when(adTechManagementService.listPlacements()).thenReturn(List.of(
                new AdPlacementDto("community_feed", "Community Feed", "IN_APP_WEB",
                        List.of("BANNER"), "Feed card", 1200, 400, 12000L, true)));
        when(adTechManagementService.createCampaign(any(), eq(1L))).thenReturn(
                new AdCampaignDto(campaignId, null, "brand-1", "FreshMart", "Summer Sale",
                        100_000L, 0L, 10_000L, Instant.now().toString(), Instant.now().plusSeconds(3600).toString(),
                        "DRAFT", "LEAD_GENERATION", "Brief", null, 3,
                        new CampaignTargetingDto(List.of(), List.of(), List.of(), List.of(), List.of()), List.of()));
        when(adTechManagementService.submitLead(eq(campaignId), eq(resident), any()))
                .thenReturn(new CampaignLeadDto(leadId, campaignId, 42L, 10L, "NEW", Instant.now().toString()));
        when(adTechManagementService.getCampaignReport(campaignId))
                .thenReturn(new CampaignReportDto(campaignId, 100L, 50L, 5L, 2L, 1L, 1000L, 5.0, 90L, 2.0, 3L, 1L, 40L, List.of()));

        mockMvc.perform(get("/api/adtech/placements").with(authentication(userAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].placementId").value("community_feed"));

        // Residents cannot author campaigns or inspect campaign leads
        mockMvc.perform(post("/api/adtech/campaigns").with(authentication(userAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Unauthorized\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/adtech/campaigns").with(authentication(adminAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Summer Sale\",\"totalBudgetPaise\":100000,\"cpmPaise\":10000,\"freqCapPerDay\":3,\"creative\":{\"type\":\"BANNER\",\"assetUrl\":\"https://cdn.mana.test/a.png\",\"ctaUrl\":\"https://mana.test\",\"weight\":100}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"));

        mockMvc.perform(post("/api/adtech/campaigns/" + campaignId + "/lead").with(authentication(userAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consentToContact\":true,\"note\":\"Interested\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.leadId").value(leadId));

        mockMvc.perform(get("/api/adtech/campaigns/" + campaignId + "/report").with(authentication(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leads").value(3));
    }

    @Test
    void petServicesAndBookingsRespondCleanly() throws Exception {
        stubRateLimit();
        Authentication userAuth = auth(42L, 10L, "USER");
        AppUser resident = new AppUser();
        resident.setId(42L);
        Community c10 = new Community();
        c10.setId(10L);
        resident.setCommunity(c10);
        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(resident);

        when(petServiceMarketplaceService.listProviders(resident, "VET")).thenReturn(List.of(
                new PetServiceProviderDto(7L, "Paws Vet Clinic", "VET", "Checkups", "9999999999",
                        "vet@mana.test", "Gate 1", "₹500", new BigDecimal("500"),
                        new BigDecimal("4.80"), 12, null, true, true, "9AM-6PM")));
        when(petServiceMarketplaceService.bookService(eq(resident), eq(7L), any())).thenReturn(
                new PetBookingDto(99L, 7L, "Paws Vet Clinic", "VET", 5L, "Bruno",
                        "Resident", "9999999999", "A", "101", "2026-12-10", "10:00 AM",
                        null, "CONFIRMED", new BigDecimal("500"), LocalDateTime.now()));
        when(petServiceMarketplaceService.getMyBookings(resident)).thenReturn(List.of());

        mockMvc.perform(get("/api/pets/services").param("type", "VET").with(authentication(userAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].serviceType").value("VET"));

        mockMvc.perform(post("/api/pets/services/7/book").with(authentication(userAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"petId\":5,\"petName\":\"Bruno\",\"userName\":\"Resident\",\"tower\":\"A\",\"flatNumber\":\"101\",\"bookingDate\":\"2026-12-10\",\"timeSlot\":\"10:00 AM\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        mockMvc.perform(get("/api/pets/bookings/mine").with(authentication(userAuth)))
                .andExpect(status().isOk());
    }

    @Test
    void schoolBusRoutesPassengersGeofenceAndOpsSnapshotWork() throws Exception {
        stubRateLimit();
        Authentication adminAuth = auth(1L, 10L, "COMMUNITY_ADMIN");
        AppUser admin = new AppUser();
        admin.setId(1L);
        Community c10 = new Community();
        c10.setId(10L);
        admin.setCommunity(c10);
        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(admin);

        SchoolBus bus = SchoolBus.builder()
                .id(3L)
                .community(c10)
                .busNumber("KA-01-SB-03")
                .routeNumber("SB-03")
                .routeName("DPS Route")
                .schoolName("DPS East")
                .driverName("Raju")
                .driverPhone("9888888888")
                .status("ON_TIME")
                .capacity(40)
                .etaMinutes(10)
                .speedKmph(30)
                .build();

        when(busRepo.findByCommunityIdOrderBySchoolName(10L)).thenReturn(List.of(bus));
        when(busRepo.findById(3L)).thenReturn(Optional.of(bus));
        when(childRepo.findByBusIdAndActiveTrue(3L)).thenReturn(List.of());
        when(geofenceRepo.findByBusIdAndUserId(3L, 1L)).thenReturn(Optional.empty());
        when(geofenceRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(get("/api/mobility/school-bus/routes").with(authentication(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].routeNumber").value("SB-03"));

        mockMvc.perform(get("/api/mobility/school-bus/routes/3/passengers").with(authentication(adminAuth)))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/mobility/school-bus/routes/3/geofence").with(authentication(adminAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"proximityMeters\":750,\"notifyOnSchoolDeparture\":true,\"notifyOnGateArrival\":true,\"smsNotifications\":true,\"pushNotifications\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proximityMeters").value(750));

        // Cross-community bus read must fail closed with 403
        Community otherCommunity = new Community();
        otherCommunity.setId(99L);
        bus.setCommunity(otherCommunity);
        mockMvc.perform(get("/api/mobility/school-bus/routes/3").with(authentication(adminAuth)))
                .andExpect(status().isForbidden());

        // Ops snapshot wraps response in ApiResponse
        doNothing().when(permissionCheckService).requireAnyPermission(any(), any());
        when(opsDashboardService.buildSnapshot(10L)).thenReturn(new CommunityOpsSnapshot(
                10L, 4L, 2L, new BigDecimal("5000.00"), 6L, 8L, 15L, 12L, 20L, 100L, 80L, Instant.now()));
        mockMvc.perform(get("/api/community/10/ops/snapshot").with(authentication(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.openComplaints").value(4));
    }

    @Test
    void vendorProcurementEndpointsAndRoleGuardsWork() throws Exception {
        stubRateLimit();
        Authentication adminAuth = auth(1L, 10L, "ESTATE_MANAGER");
        Authentication residentAuth = auth(42L, 10L, "USER");
        AppUser manager = new AppUser();
        manager.setId(1L);
        Community c10 = new Community();
        c10.setId(10L);
        manager.setCommunity(c10);
        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(manager);

        when(vmsProcurementService.getRequests(10L)).thenReturn(List.of(
                new PurchaseRequestDto(11L, "PR-1", "DG Filter", "Service", "DG",
                        new BigDecimal("4500"), "HIGH", "SUBMITTED", "Manager", null, null, "2026-12-09")));
        when(vmsProcurementService.performThreeWayMatch(10L, 50L)).thenReturn(
                new ThreeWayMatchResultDto(50L, "INV-50", 20L, "PO-20", true,
                        new BigDecimal("4500"), new BigDecimal("4500"), new BigDecimal("4500"),
                        false, false, "Matched", List.of()));

        mockMvc.perform(get("/api/vendor/procurement/requests").with(authentication(residentAuth)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/vendor/procurement/requests").with(authentication(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].requestNumber").value("PR-1"));

        mockMvc.perform(post("/api/vendor/procurement/invoices/50/match-3way").with(authentication(adminAuth)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matched").value(true));
    }
}
