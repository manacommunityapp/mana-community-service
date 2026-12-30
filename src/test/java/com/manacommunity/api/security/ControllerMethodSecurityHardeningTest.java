package com.manacommunity.api.security;

import com.manacommunity.api.adtech.service.AdServingService;
import com.manacommunity.api.adtech.service.AdTechCampaignManagementService;
import com.manacommunity.api.adtech.controller.AdTechController;
import com.manacommunity.api.architecture.controller.ArchitectureShowcaseController;
import com.manacommunity.api.architecture.service.BuildVsBuyAnalysisService;
import com.manacommunity.api.architecture.service.PersonaDesignSystemService;
import com.manacommunity.api.architecture.service.StranglerExtractionService;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.capacityplanning.controller.CapacityPlanningController;
import com.manacommunity.api.capacityplanning.service.CapacityPlanningService;
import com.manacommunity.api.config.DemoEndpointGuard;
import com.manacommunity.api.controller.OrganizationController;
import com.manacommunity.api.edgehardware.controller.EdgeHardwareController;
import com.manacommunity.api.edgehardware.service.BarrierRelaySafetyService;
import com.manacommunity.api.edgehardware.service.EdgeOtaWatchdogService;
import com.manacommunity.api.federationrisk.controller.FederationAndRiskController;
import com.manacommunity.api.federationrisk.service.FederationGateRoutingService;
import com.manacommunity.api.federationrisk.service.PrivacyPreservingRiskNetworkService;
import com.manacommunity.api.finops.controller.FinOpsController;
import com.manacommunity.api.finops.service.CostAwareDeliveryRouterService;
import com.manacommunity.api.finops.service.FinOpsStorageService;
import com.manacommunity.api.food.controller.DeliveryBatchController;
import com.manacommunity.api.food.controller.DeliverySlotController;
import com.manacommunity.api.food.controller.ProductStockController;
import com.manacommunity.api.food.repository.DeliverySlotTemplateRepository;
import com.manacommunity.api.food.service.DeliveryBatchService;
import com.manacommunity.api.food.service.DeliverySlotService;
import com.manacommunity.api.food.service.ProductStockService;
import com.manacommunity.api.handover.controller.BuilderHandoverController;
import com.manacommunity.api.handover.repository.CorpusFundTransactionRepository;
import com.manacommunity.api.handover.repository.CutoverSnapshotRepository;
import com.manacommunity.api.handover.repository.FlatInspectionRepository;
import com.manacommunity.api.handover.repository.SnagItemRepository;
import com.manacommunity.api.handover.service.CorpusCutoverService;
import com.manacommunity.api.handover.service.SnagResolutionService;
import com.manacommunity.api.notification.diagnostics.PushNotificationDiagnosticsService;
import com.manacommunity.api.notification.matrix.IntercomMatrixController;
import com.manacommunity.api.notification.matrix.IntercomMatrixService;
import com.manacommunity.api.opsresilience.controller.OpsResilienceController;
import com.manacommunity.api.opsresilience.service.BlamelessPostmortemService;
import com.manacommunity.api.opsresilience.service.GuardExpressCheckinService;
import com.manacommunity.api.opsresilience.service.TenantAccountingConfigService;
import com.manacommunity.api.parking.controller.ParkingEvController;
import com.manacommunity.api.parking.repository.EvChargerRepository;
import com.manacommunity.api.parking.repository.ParkingBayRepository;
import com.manacommunity.api.parking.service.EvChargerQueueService;
import com.manacommunity.api.parking.service.VisitorParkingService;
import com.manacommunity.api.parking.service.WrongParkingService;
import com.manacommunity.api.platform.tenant.TenantRateLimitService;
import com.manacommunity.api.release.controller.ReleaseSafetyAndChaosController;
import com.manacommunity.api.release.service.GateChaosGameDayService;
import com.manacommunity.api.release.service.TenantCanaryRolloutService;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.OrganizationRepository;
import com.manacommunity.api.serviceplatform.material.controller.MaterialController;
import com.manacommunity.api.serviceplatform.material.service.MaterialService;
import com.manacommunity.api.serviceplatform.pricing.controller.PricingController;
import com.manacommunity.api.serviceplatform.pricing.service.PricingService;
import com.manacommunity.api.serviceplatform.scheduling.controller.SchedulingController;
import com.manacommunity.api.serviceplatform.scheduling.service.SchedulingService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.support.WithMockUserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        OrganizationController.class,
        ArchitectureShowcaseController.class,
        ReleaseSafetyAndChaosController.class,
        OpsResilienceController.class,
        FinOpsController.class,
        EdgeHardwareController.class,
        FederationAndRiskController.class,
        CapacityPlanningController.class,
        IntercomMatrixController.class,
        AdTechController.class,
        ParkingEvController.class,
        BuilderHandoverController.class,
        DeliveryBatchController.class,
        DeliverySlotController.class,
        ProductStockController.class,
        MaterialController.class,
        PricingController.class,
        SchedulingController.class
})
@Import(ControllerMethodSecurityHardeningTest.MethodSecurityTestConfig.class)
class ControllerMethodSecurityHardeningTest extends BaseWebMvcTest {

    @TestConfiguration
    @EnableMethodSecurity(prePostEnabled = true)
    static class MethodSecurityTestConfig {
    }

    @BeforeEach
    void nobodyIsRateLimited() {
        when(tenantRateLimitService.checkTenant(anyLong()))
                .thenReturn(new TenantRateLimitService.TenantRateLimitResult(true, 600, 599, 9_999_999_999L));
    }

    @MockitoBean private OrganizationRepository organizationRepository;
    @MockitoBean private StranglerExtractionService stranglerService;
    @MockitoBean private BuildVsBuyAnalysisService buildVsBuyService;
    @MockitoBean private PersonaDesignSystemService personaService;
    @MockitoBean private CommunityRepository communityRepository;
    @MockitoBean private TenantCanaryRolloutService rolloutService;
    @MockitoBean private GateChaosGameDayService chaosService;
    @MockitoBean private GuardExpressCheckinService guardExpressService;
    @MockitoBean private TenantAccountingConfigService accountingConfigService;
    @MockitoBean private BlamelessPostmortemService postmortemService;
    @MockitoBean private CostAwareDeliveryRouterService deliveryRouterService;
    @MockitoBean private FinOpsStorageService finOpsStorageService;
    @MockitoBean private BarrierRelaySafetyService relaySafetyService;
    @MockitoBean private EdgeOtaWatchdogService otaWatchdogService;
    @MockitoBean private FederationGateRoutingService federationRoutingService;
    @MockitoBean private PrivacyPreservingRiskNetworkService riskNetworkService;
    @MockitoBean private CapacityPlanningService capacityService;
    @MockitoBean private IntercomMatrixService matrixService;
    @MockitoBean private PushNotificationDiagnosticsService diagnosticsService;
    @MockitoBean private AdServingService adServingService;
    @MockitoBean private AdTechCampaignManagementService adTechManagementService;
    @MockitoBean private LoggedInUserService loggedInUserService;
    @MockitoBean private VisitorParkingService visitorParkingService;
    @MockitoBean private EvChargerQueueService evChargerQueueService;
    @MockitoBean private WrongParkingService wrongParkingService;
    @MockitoBean private ParkingBayRepository parkingBayRepository;
    @MockitoBean private EvChargerRepository evChargerRepository;
    @MockitoBean private SnagResolutionService snagService;
    @MockitoBean private CorpusCutoverService cutoverService;
    @MockitoBean private SnagItemRepository snagRepo;
    @MockitoBean private FlatInspectionRepository inspectionRepo;
    @MockitoBean private CorpusFundTransactionRepository txnRepo;
    @MockitoBean private CutoverSnapshotRepository snapshotRepo;
    @MockitoBean private DemoEndpointGuard demoEndpointGuard;
    @MockitoBean private DeliveryBatchService batchService;
    @MockitoBean private DeliverySlotService slotService;
    @MockitoBean private DeliverySlotTemplateRepository templateRepo;
    @MockitoBean private ProductStockService stockService;
    @MockitoBean private com.manacommunity.api.fresh.security.VendorAccess vendorAccess;
    @MockitoBean private MaterialService materialService;
    @MockitoBean private PricingService pricingService;
    @MockitoBean private SchedulingService schedulingService;

    @Test
    @WithMockUserPrincipal(id = 42L, role = "USER")
    void residentCannotAccessPrivilegedAdminOpsHardwareOrVendorEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/organizations"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("ACCESS_DENIED"));
        mockMvc.perform(post("/api/v1/organizations").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"EvilOrg\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("ACCESS_DENIED"));
        mockMvc.perform(post("/api/v1/release/chaos/start").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"experimentCode\":\"C1\",\"communityId\":1}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/ops/accounting-rules").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/finops/storage/policies")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/edge/barrier/command").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/federation/outer-gate/admit").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/capacity/morning-rush").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/notifications/matrix/health")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/adtech/campaigns")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/adtech/campaigns/camp-1/pause").with(csrf())).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/parking-ev/ev/auto-cutoff").with(csrf())).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/builder-handover/corpus/snapshot/1/freeze").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"frozenBy\":\"resident\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/food/slots/templates").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/food/stock/out-of-stock").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/service-platform/pricing/coupons").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/service-platform/materials").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/service-platform/scheduling/schedule").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUserPrincipal(id = 42L, role = "USER", communityId = 1L)
    void residentRetainsAccessToResidentFacingEndpoints() throws Exception {
        when(adServingService.selectAd(any())).thenReturn(Optional.empty());
        when(parkingBayRepository.findByCommunityId(anyLong())).thenReturn(List.of());
        when(pricingService.getQuotesForRequest(anyLong())).thenReturn(List.of());

        mockMvc.perform(post("/api/adtech/ad-request").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/parking-ev/bays")).andExpect(status().isOk());
        mockMvc.perform(get("/api/service-platform/pricing/quotes/request/5")).andExpect(status().isOk());
    }

    @Test
    @WithMockUserPrincipal(id = 1L, role = "SUPER_ADMIN")
    void platformAdminCanListOrganizations() throws Exception {
        when(organizationRepository.findAll()).thenReturn(List.of());
        mockMvc.perform(get("/api/v1/organizations")).andExpect(status().isOk());
    }

    @Test
    @WithMockUserPrincipal(id = 1L, role = "ADMIN")
    void adminCanAccessProtectedEndpoints() throws Exception {
        when(finOpsStorageService.listPolicies()).thenReturn(List.of());
        when(adServingService.listCampaigns(any(), any())).thenReturn(List.of());

        // Organisations belong to the platform, not to one community.
        mockMvc.perform(get("/api/v1/organizations")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/organizations/1/communities")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/organizations").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Org\",\"code\":\"O1\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/finops/storage/policies")).andExpect(status().isOk());
        mockMvc.perform(get("/api/adtech/campaigns")).andExpect(status().isOk());
        // Platform release flags & chaos fault injection are strictly SUPER_ADMIN-only.
        mockMvc.perform(get("/api/v1/release/flags")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/release/chaos/start").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"experimentCode\":\"C1\",\"communityId\":1}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/architecture/personas/plan")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/architecture/strangler/simulate").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"gateRequestsPerSec\":10}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUserPrincipal(id = 99L, role = "SUPER_ADMIN")
    void superAdminCanAccessArchitectureShowcaseWithSimulationHeader() throws Exception {
        mockMvc.perform(get("/api/architecture/personas/plan"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("X-Mana-Telemetry-Source", "showcase-simulation"));
        mockMvc.perform(post("/api/architecture/strangler/simulate").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"gateRequestsPerSec\":10,\"billingCronQueriesPerSec\":5,\"sharedDbConnections\":10,\"extracted\":true}"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("X-Mana-Telemetry-Source", "showcase-simulation"));
    }

    @Test
    @WithMockUserPrincipal(id = 77L, role = "VENDOR")
    void vendorCanMutateVendorOperationsButNotAdminControls() throws Exception {
        when(schedulingService.setSchedule(any())).thenReturn(null);

        mockMvc.perform(post("/api/service-platform/scheduling/schedule").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/release/chaos/start").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUserPrincipal(id = 88L, role = "GUARD", communityId = 1L)
    void guardCanInvokeEdgeHardwareAndParkingViolationsButNotFinOps() throws Exception {
        when(wrongParkingService.getActiveViolations(anyLong())).thenReturn(List.of());
        when(federationRoutingService.listPrewarmedForInnerGate(anyLong(), any())).thenReturn(List.of());

        mockMvc.perform(get("/api/parking-ev/violations")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/federation/inner-gate/1/prewarmed")).andExpect(status().isOk());
        mockMvc.perform(get("/api/finops/storage/policies")).andExpect(status().isForbidden());
    }
}
