package com.manacommunity.api.security;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import com.manacommunity.api.analytics.hub.provider.FinanceAnalyticsProvider;
import com.manacommunity.api.analytics.hub.provider.PaymentsAnalyticsProvider;
import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.controller.ProcurementHubController;
import com.manacommunity.api.dto.InventoryWarehouseResponse;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation;
import com.manacommunity.api.fresh.inventory.controller.FreshWarehouseStockController;
import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import com.manacommunity.api.fresh.inventory.model.FreshReplenishmentSuggestion;
import com.manacommunity.api.fresh.inventory.model.FreshStockTransfer;
import com.manacommunity.api.fresh.inventory.service.FreshProductStockService;
import com.manacommunity.api.fresh.security.FreshSecurityEvaluator;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.controller.InventoryController;
import com.manacommunity.api.dto.AssetFinanceDashboardResponse;
import com.manacommunity.api.dto.CheckoutRequest;
import com.manacommunity.api.model.AssetAuditLog;
import com.manacommunity.api.model.InventoryItem;
import com.manacommunity.api.model.InvoiceStatus;
import com.manacommunity.api.model.ItemStatus;
import com.manacommunity.api.model.MaintenanceRecord;
import com.manacommunity.api.model.PaymentStatus;
import com.manacommunity.api.model.ProcurementStatus;
import com.manacommunity.api.model.PurchaseRequest;
import com.manacommunity.api.model.VendorInvoice;
import com.manacommunity.api.repository.AssetAuditLogRepository;
import com.manacommunity.api.repository.BudgetAllocationRepository;
import com.manacommunity.api.repository.InventoryItemRepository;
import com.manacommunity.api.repository.InventoryTransactionRepository;
import com.manacommunity.api.repository.MaintenanceRecordRepository;
import com.manacommunity.api.repository.PurchaseRequestRepository;
import com.manacommunity.api.repository.VendorInvoiceRepository;
import com.manacommunity.api.service.AssetAuditService;
import com.manacommunity.api.service.AssetFinanceDashboardService;
import com.manacommunity.api.service.InventoryService;
import com.manacommunity.api.service.MaintenanceService;
import com.manacommunity.api.wellnessbasket.controller.WellnessAdminController;
import com.manacommunity.api.wellnessbasket.dto.WellnessClusterDto;
import com.manacommunity.api.wellnessbasket.dto.WellnessSwapDto;
import com.manacommunity.api.wellnessbasket.entity.WellnessCommunityCluster;
import com.manacommunity.api.wellnessbasket.entity.WellnessMenuSwap;
import com.manacommunity.api.wellnessbasket.entity.WellnessSubscriberPreference;
import com.manacommunity.api.wellnessbasket.repository.WellnessCommunityClusterRepository;
import com.manacommunity.api.wellnessbasket.repository.WellnessMenuSwapRepository;
import com.manacommunity.api.wellnessbasket.repository.WellnessSubscriberPreferenceRepository;
import com.manacommunity.api.wellnessbasket.service.WellnessClusterService;
import com.manacommunity.api.wellnessbasket.service.WellnessMenuRotationService;
import com.manacommunity.api.kyc.controller.KycController;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import com.manacommunity.api.kyc.dto.AadhaarInitiateRequest;
import com.manacommunity.api.kyc.service.KycIdNumberProtector;
import com.manacommunity.api.kyc.service.KycService;
import com.manacommunity.api.kyc.service.KycVerificationService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.InventoryWarehouse;
import com.manacommunity.api.model.SupplierProfile;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.InventoryCategoryRepository;
import com.manacommunity.api.repository.InventoryLocationRepository;
import com.manacommunity.api.repository.InventoryWarehouseRepository;
import com.manacommunity.api.repository.SupplierProfileRepository;
import com.manacommunity.api.repository.VehicleProfileRepository;
import com.manacommunity.api.resident.dto.ResidentOnboardingRequest;
import com.manacommunity.api.resident.dto.ResidentOnboardingResponse;
import com.manacommunity.api.resident.household.HouseholdService;
import com.manacommunity.api.resident.household.HouseholdStaffLinkRepository;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.resident.repository.FlatDependentMemberRepository;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.resident.service.impl.ResidentOnboardingServiceImpl;
import com.manacommunity.api.service.FieldEncryptionService;
import com.manacommunity.api.service.InventoryWarehouseService;
import com.manacommunity.api.trip.entity.Trip;
import com.manacommunity.api.trip.repository.TripBookingRepository;
import com.manacommunity.api.trip.repository.TripRepository;
import com.manacommunity.api.trip.service.TripServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SecurityScopeFixesTest {

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void financeAndPaymentsUseViewFinanceAndExcludeNonFinanceAdmins() {
        AnalyticsSql sql = mock(AnalyticsSql.class);
        AnalyticsProvider finance = new FinanceAnalyticsProvider(sql);
        AnalyticsProvider payments = new PaymentsAnalyticsProvider(sql);

        assertThat(finance.module().permissions()).containsExactly(PermissionConstants.VIEW_FINANCE);
        assertThat(payments.module().permissions()).containsExactly(PermissionConstants.VIEW_FINANCE);
        assertThat(PermissionConstants.ACCOUNTANT_PERMISSIONS).contains(PermissionConstants.VIEW_FINANCE);
        assertThat(PermissionConstants.FINANCE_MGMT_ADMIN_PERMISSIONS).contains(PermissionConstants.VIEW_FINANCE);
        assertThat(PermissionConstants.SPORTS_ADMIN_PERMISSIONS).doesNotContain(PermissionConstants.VIEW_FINANCE);
        assertThat(PermissionConstants.FOOD_OS_ADMIN_PERMISSIONS).doesNotContain(PermissionConstants.VIEW_FINANCE);
        assertThat(PermissionConstants.FACILITY_MANAGER_PERMISSIONS).doesNotContain(PermissionConstants.VIEW_FINANCE);
        assertThat(PermissionConstants.READONLY_ADMIN_PERMISSIONS).doesNotContain(PermissionConstants.VIEW_FINANCE);
    }

    @Test
    void onboardingCannotJoinOtherSocietyOrGrantFullAccessBeforeApproval() {
        CommunityFlatRepository flatRepo = mock(CommunityFlatRepository.class);
        FlatMembershipRepository membershipRepo = mock(FlatMembershipRepository.class);
        CommunityRepository communityRepo = mock(CommunityRepository.class);

        ResidentOnboardingServiceImpl service = new ResidentOnboardingServiceImpl(
                flatRepo, membershipRepo, mock(FlatDependentMemberRepository.class),
                mock(AppUserRepository.class), communityRepo, mock(FamilyMemberRepository.class),
                mock(FieldEncryptionService.class));

        Community c1 = Community.builder().id(1L).name("Alpha").type("APARTMENT").active(true).build();
        Community c2 = Community.builder().id(2L).name("Beta").type("APARTMENT").active(true).build();
        CommunityFlat flat1 = CommunityFlat.builder().id(10L).community(c1).towerBlock("A").flatNumber("101")
                .verificationStatus("VERIFIED").build();

        AppUser outsider = user(50L, c2, "USER");
        AppUser sameSocietyResident = user(51L, c1, "RESIDENT");

        ResidentOnboardingRequest reqC1 = ResidentOnboardingRequest.builder()
                .fullName("Test").communityId(1L).towerBlock("A").flatNumber("101").build();

        when(communityRepo.findById(1L)).thenReturn(Optional.of(c1));
        assertThatThrownBy(() -> service.onboardResident(reqC1, outsider))
                .isInstanceOf(ResponseStatusException.class);

        when(flatRepo.findByCommunityIdAndTowerBlockIgnoreCaseAndFlatNumberIgnoreCase(1L, "A", "101"))
                .thenReturn(Optional.of(flat1));
        when(membershipRepo.findByUserIdAndFlatId(51L, 10L)).thenReturn(Optional.empty());
        when(membershipRepo.findByFlatId(10L)).thenReturn(List.of());
        when(membershipRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ResidentOnboardingResponse resp = service.onboardResident(reqC1, sameSocietyResident);
        assertThat(resp.getAppAccessStatus()).isEqualTo("PENDING_APPROVAL");
        assertThat(resp.getIsPrimaryResident()).isFalse();

        when(flatRepo.findById(10L)).thenReturn(Optional.of(flat1));
        when(membershipRepo.findByUserIdAndFlatId(51L, 10L)).thenReturn(Optional.of(
                FlatMembership.builder().user(sameSocietyResident).flat(flat1).appAccessStatus("PENDING_APPROVAL").build()));
        assertThatThrownBy(() -> service.getFamilyRoster(10L, sameSocietyResident))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void householdBlocksCrossSocietyAdminAndPendingMembers() {
        FlatMembershipRepository membershipRepo = mock(FlatMembershipRepository.class);
        CommunityFlatRepository flatRepo = mock(CommunityFlatRepository.class);
        HouseholdService service = new HouseholdService(
                membershipRepo, mock(FlatDependentMemberRepository.class), flatRepo,
                mock(VehicleProfileRepository.class), mock(HouseholdStaffLinkRepository.class));

        Community c1 = Community.builder().id(1L).name("Alpha").type("APARTMENT").active(true).build();
        Community c2 = Community.builder().id(2L).name("Beta").type("APARTMENT").active(true).build();
        CommunityFlat flat1 = CommunityFlat.builder().id(10L).community(c1).towerBlock("A").flatNumber("101").build();
        AppUser otherAdmin = user(99L, c2, "ADMIN");
        AppUser pendingMember = user(51L, c1, "RESIDENT");

        when(flatRepo.findById(10L)).thenReturn(Optional.of(flat1));
        when(membershipRepo.findByFlatId(10L)).thenReturn(List.of(
                FlatMembership.builder().user(pendingMember).flat(flat1).appAccessStatus("PENDING_APPROVAL").build()));

        assertThatThrownBy(() -> service.getHousehold(10L, otherAdmin))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getHousehold(10L, pendingMember))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void kycInitiateRejectsCrossCommunitySpoofing() {
        KycVerificationService kycService = mock(KycVerificationService.class);
        LoggedInUserService users = mock(LoggedInUserService.class);
        KycController controller = new KycController(
                kycService, mock(KycService.class), new KycIdNumberProtector(""), users);

        UserPrincipal principal = principal(10L, 1L, "ROLE_RESIDENT");
        AppUser u = user(10L, Community.builder().id(1L).name("Alpha").type("APARTMENT").active(true).build(), "USER");
        when(users.resolve(principal)).thenReturn(u);

        AadhaarInitiateRequest req = new AadhaarInitiateRequest();
        req.setCommunityId(2L);
        req.setAadhaarHash("0".repeat(64));
        req.setAadhaarLast4("1234");

        assertThatThrownBy(() -> controller.initiateAadhaar(principal, req))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void supplierVerificationRequiresSameSociety() {
        SupplierProfileRepository supplierRepo = mock(SupplierProfileRepository.class);
        ProcurementHubController controller = new ProcurementHubController(
                supplierRepo, mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(),
                mock(LoggedInUserService.class));

        SupplierProfile other = SupplierProfile.builder().id(5L).communityId(2L).build();
        when(supplierRepo.findById(5L)).thenReturn(Optional.of(other));

        UserPrincipal adminC1 = principal(11L, 1L, "View Admin");
        assertThatThrownBy(() -> controller.verifySupplier(5L, adminC1))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void warehouseAccessAndTripManifestEnforceSocietyBoundary() {
        setAuth(principal(10L, 1L, "ROLE_RESIDENT"));

        InventoryWarehouseRepository warehouseRepo = mock(InventoryWarehouseRepository.class);
        InventoryWarehouseService warehouseService = new InventoryWarehouseService(
                warehouseRepo, mock(InventoryLocationRepository.class),
                mock(InventoryCategoryRepository.class), mock(CommunityRepository.class), mock(AuditService.class));

        Community c1 = Community.builder().id(1L).name("Alpha").type("APARTMENT").active(true).build();
        Community c2 = Community.builder().id(2L).name("Beta").type("APARTMENT").active(true).build();
        InventoryWarehouse w1 = InventoryWarehouse.builder().id(1L).name("W1").code("W1").community(c1)
                .receptionSteps(InventoryWarehouse.StepType.ONE_STEP)
                .deliverySteps(InventoryWarehouse.StepType.ONE_STEP).build();
        InventoryWarehouse w2 = InventoryWarehouse.builder().id(2L).name("W2").code("W2").community(c2)
                .receptionSteps(InventoryWarehouse.StepType.ONE_STEP)
                .deliverySteps(InventoryWarehouse.StepType.ONE_STEP).build();

        when(warehouseRepo.findByIsActiveTrueOrderByNameAsc()).thenReturn(List.of(w1, w2));
        when(warehouseRepo.findById(2L)).thenReturn(Optional.of(w2));

        List<InventoryWarehouseResponse> visible = warehouseService.getAllWarehouses();
        assertThat(visible).extracting(InventoryWarehouseResponse::id).containsExactly(1L);
        assertThatThrownBy(() -> warehouseService.getWarehouseById(2L))
                .isInstanceOf(ResourceNotFoundException.class);

        TripRepository tripRepo = mock(TripRepository.class);
        TripServiceImpl tripService = new TripServiceImpl(tripRepo, mock(TripBookingRepository.class));
        Trip otherTrip = Trip.builder().id("TRP-2").communityId(2L).organizerUserId(99L).build();
        when(tripRepo.findById("TRP-2")).thenReturn(Optional.of(otherTrip));

        assertThatThrownBy(() -> tripService.getManifest("TRP-2"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void freshWarehouseStockScopesBySocietyVendorAndPlatformAdmin() {
        FreshProductStockService stockService = mock(FreshProductStockService.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        VendorProductRepository vpRepo = mock(VendorProductRepository.class);
        FreshSecurityEvaluator freshSecurity = mock(FreshSecurityEvaluator.class);
        FreshWarehouseStockController controller = new FreshWarehouseStockController(
                stockService, userRepo, vpRepo, freshSecurity);

        Community c1 = Community.builder().id(1L).name("Alpha").type("APARTMENT").active(true).build();
        Community c2 = Community.builder().id(2L).name("Beta").type("APARTMENT").active(true).build();
        VendorProduct vp1 = VendorProduct.builder().id(101L).community(c1).vendorUser(user(20L, c1, "VENDOR")).build();
        VendorProduct vp2 = VendorProduct.builder().id(102L).community(c2).vendorUser(user(21L, c2, "VENDOR")).build();
        FreshFulfilmentLocation loc1 = FreshFulfilmentLocation.builder().id(5L).name("Hub-1").build();

        FreshProductStock ownStock = FreshProductStock.builder().id(1L).skuId("SKU-1").location(loc1).vendorProduct(vp1).build();
        FreshProductStock otherStock = FreshProductStock.builder().id(2L).skuId("SKU-2").location(loc1).vendorProduct(vp2).build();
        FreshProductStock firstParty = FreshProductStock.builder().id(3L).skuId("SKU-1P").location(loc1).vendorProduct(null).build();

        when(stockService.getStockByLocation(5L)).thenReturn(List.of(ownStock, otherStock, firstParty));
        when(vpRepo.findById(102L)).thenReturn(Optional.of(vp2));

        UserPrincipal adminC1 = principal(11L, 1L, "ROLE_ADMIN");
        assertThat(controller.getStockByLocation(5L, adminC1).getBody())
                .extracting(FreshProductStock::getId).containsExactly(1L);

        assertThatThrownBy(() -> controller.upsertStock(
                java.util.Map.of("skuId", "SKU-2", "locationId", 5L), adminC1))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.upsertStock(
                java.util.Map.of("skuId", "SKU-2", "vendorProductId", 102L, "locationId", 5L), adminC1))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.runReplenishment(adminC1))
                .isInstanceOf(AccessDeniedException.class);

        FreshReplenishmentSuggestion sug1 = FreshReplenishmentSuggestion.builder().id(11L).community(c1).skuId("SKU-1").build();
        FreshReplenishmentSuggestion sug2 = FreshReplenishmentSuggestion.builder().id(12L).community(c2).skuId("SKU-2").build();
        when(stockService.getOpenReplenishments()).thenReturn(List.of(sug1, sug2));
        assertThat(controller.getReplenishments(adminC1).getBody())
                .extracting(FreshReplenishmentSuggestion::getId).containsExactly(11L);

        FreshStockTransfer t1 = FreshStockTransfer.builder().id(21L).vendorProduct(vp1).build();
        FreshStockTransfer t2 = FreshStockTransfer.builder().id(22L).vendorProduct(vp2).build();
        when(stockService.getAllTransfers()).thenReturn(List.of(t1, t2));
        assertThat(controller.getTransfers(adminC1).getBody())
                .extracting(FreshStockTransfer::getId).containsExactly(21L);

        UserPrincipal vendor20 = principal(20L, 1L, "ROLE_VENDOR");
        assertThat(controller.getStockByLocation(5L, vendor20).getBody())
                .extracting(FreshProductStock::getId).containsExactly(1L);

        UserPrincipal superAdmin = principal(1L, 1L, "ROLE_SUPER_ADMIN");
        assertThat(controller.getStockByLocation(5L, superAdmin).getBody())
                .extracting(FreshProductStock::getId).containsExactly(1L, 2L, 3L);
        assertThat(controller.getReplenishments(superAdmin).getBody())
                .extracting(FreshReplenishmentSuggestion::getId).containsExactly(11L, 12L);
    }

    @Test
    void legacyInventoryAssetAuditMaintenanceAndDashboardEnforceSocietyScope() {
        assertThat(InventoryController.class.getAnnotation(PreAuthorize.class)).isNotNull();

        setAuth(principal(11L, 1L, "ROLE_ADMIN"));

        InventoryItemRepository itemRepo = mock(InventoryItemRepository.class);
        InventoryTransactionRepository txnRepo = mock(InventoryTransactionRepository.class);
        InventoryService inventoryService = new InventoryService();
        ReflectionTestUtils.setField(inventoryService, "inventoryItemRepository", itemRepo);
        ReflectionTestUtils.setField(inventoryService, "inventoryTransactionRepository", txnRepo);

        InventoryItem own = InventoryItem.builder().id(1L).communityId(1L).name("Drill").category("TOOLS")
                .status(ItemStatus.AVAILABLE).originalCost(BigDecimal.TEN).tco(BigDecimal.TEN).build();
        InventoryItem other = InventoryItem.builder().id(2L).communityId(2L).name("Ladder").category("TOOLS")
                .status(ItemStatus.AVAILABLE).originalCost(BigDecimal.TEN).tco(BigDecimal.TEN).build();

        when(itemRepo.findByCommunityId(1L)).thenReturn(List.of(own));
        when(itemRepo.findById(2L)).thenReturn(Optional.of(other));
        when(itemRepo.findByIdForUpdate(2L)).thenReturn(Optional.of(other));
        when(itemRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(inventoryService.getAllItems()).extracting(InventoryItem::getId).containsExactly(1L);
        assertThatThrownBy(() -> inventoryService.getItemById(2L))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> inventoryService.checkoutItem(2L, new CheckoutRequest()))
                .isInstanceOf(ResourceNotFoundException.class);

        InventoryItem created = inventoryService.createItem(InventoryItem.builder()
                .name("Pump").category("PLUMBING").originalCost(BigDecimal.ONE).tco(BigDecimal.ONE).build());
        assertThat(created.getCommunityId()).isEqualTo(1L);
        assertThatThrownBy(() -> inventoryService.createItem(InventoryItem.builder()
                .communityId(2L).name("Spoofed").category("TOOLS")
                .originalCost(BigDecimal.ONE).tco(BigDecimal.ONE).build()))
                .isInstanceOf(ResourceNotFoundException.class);

        AssetAuditLogRepository auditRepo = mock(AssetAuditLogRepository.class);
        AssetAuditService auditService = new AssetAuditService(auditRepo, itemRepo);
        AssetAuditLog log1 = AssetAuditLog.builder().id(10L).asset(own).build();
        when(auditRepo.findByAssetCommunityIdOrderByAuditedAtDesc(1L)).thenReturn(List.of(log1));
        assertThat(auditService.getAllAuditLogs()).extracting(AssetAuditLog::getId).containsExactly(10L);
        assertThatThrownBy(() -> auditService.getAuditLogsByAssetId(2L))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> auditService.recordAudit(2L, "admin", "AVAILABLE", 1, 1, null))
                .isInstanceOf(ResourceNotFoundException.class);

        MaintenanceRecordRepository maintRepo = mock(MaintenanceRecordRepository.class);
        MaintenanceService maintService = new MaintenanceService(maintRepo, itemRepo);
        MaintenanceRecord rec1 = MaintenanceRecord.builder().id(20L).asset(own).build();
        when(maintRepo.findByAssetCommunityIdOrderByMaintenanceDateDesc(1L)).thenReturn(List.of(rec1));
        assertThat(maintService.getAllRecords()).extracting(MaintenanceRecord::getId).containsExactly(20L);
        assertThatThrownBy(() -> maintService.createRecord(2L, MaintenanceRecord.builder().status("SCHEDULED").build()))
                .isInstanceOf(ResourceNotFoundException.class);

        BudgetAllocationRepository budgetRepo = mock(BudgetAllocationRepository.class);
        VendorInvoiceRepository invoiceRepo = mock(VendorInvoiceRepository.class);
        PurchaseRequestRepository prRepo = mock(PurchaseRequestRepository.class);
        AssetFinanceDashboardService dashService = new AssetFinanceDashboardService(
                itemRepo, invoiceRepo, budgetRepo, prRepo);
        when(itemRepo.countByCommunityId(1L)).thenReturn(3L);
        when(itemRepo.countByCommunityIdAndStatus(1L, ItemStatus.AVAILABLE)).thenReturn(2L);
        when(invoiceRepo.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(
                VendorInvoice.builder().communityId(1L).status(InvoiceStatus.APPROVED)
                        .paymentStatus(PaymentStatus.PENDING).totalAmount(new BigDecimal("250.00")).build()));
        when(prRepo.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(
                PurchaseRequest.builder().communityId(1L).status(ProcurementStatus.REQUESTED).build()));

        AssetFinanceDashboardResponse dash = dashService.getDashboard(1L, "2026-27");
        assertThat(dash.getInventory().getTotalAssets()).isEqualTo(3L);
        assertThat(dash.getInventory().getAvailable()).isEqualTo(2L);
        assertThat(dash.getFinance().getPendingPayments()).isEqualByComparingTo("250.00");
        assertThat(dash.getProcurement().getPurchaseRequests()).isEqualTo(1L);
    }

    @Test
    void wellnessBasketAdminAndClustersEnforceSocietyAndSuperAdminScope() throws NoSuchMethodException {
        PreAuthorize triggerAuth = WellnessAdminController.class
                .getMethod("triggerDailyOrders", java.time.LocalDate.class)
                .getAnnotation(PreAuthorize.class);
        assertThat(triggerAuth).isNotNull();
        assertThat(triggerAuth.value()).isEqualTo("hasRole('SUPER_ADMIN')");

        WellnessCommunityCluster c1 = new WellnessCommunityCluster();
        c1.setId(1L);
        c1.setCommunityId(1L);
        c1.setSocietyName("Alpha");
        c1.setStatus("PENDING");

        WellnessCommunityCluster c2 = new WellnessCommunityCluster();
        c2.setId(2L);
        c2.setCommunityId(2L);
        c2.setSocietyName("Beta");
        c2.setStatus("PENDING");

        WellnessCommunityClusterRepository clusterRepo = mock(WellnessCommunityClusterRepository.class);
        when(clusterRepo.findAll()).thenReturn(List.of(c1, c2));
        when(clusterRepo.findById(2L)).thenReturn(Optional.of(c2));
        when(clusterRepo.findBySocietyNameIgnoreCase("Beta")).thenReturn(Optional.of(c2));

        WellnessClusterService clusterService = new WellnessClusterService(clusterRepo);

        setAuth(principal(11L, 1L, "ROLE_ADMIN"));
        assertThat(clusterService.getAllClustersForCaller())
                .extracting(WellnessClusterDto::getId).containsExactly(1L);
        assertThat(clusterService.getClusterBySociety("Beta")).isEmpty();
        assertThatThrownBy(() -> clusterService.updateClusterStatus(2L, "ACTIVE"))
                .isInstanceOf(ResourceNotFoundException.class);

        WellnessSubscriberPreference p1 = new WellnessSubscriberPreference();
        p1.setId(10L);
        p1.setUserId(100L);
        p1.setCluster(c1);

        WellnessSubscriberPreference p2 = new WellnessSubscriberPreference();
        p2.setId(20L);
        p2.setUserId(200L);
        p2.setCluster(c2);

        WellnessMenuSwap s1 = new WellnessMenuSwap();
        s1.setId(31L);
        s1.setSubscriberPreference(p1);
        s1.setOriginalProductId(1L);
        s1.setRequestedProductId(2L);
        s1.setStatus("PENDING");

        WellnessMenuSwap s2 = new WellnessMenuSwap();
        s2.setId(32L);
        s2.setSubscriberPreference(p2);
        s2.setOriginalProductId(1L);
        s2.setRequestedProductId(2L);
        s2.setStatus("PENDING");

        WellnessMenuSwapRepository swapRepo = mock(WellnessMenuSwapRepository.class);
        when(swapRepo.findByStatus("PENDING")).thenReturn(List.of(s1, s2));
        when(swapRepo.findById(32L)).thenReturn(Optional.of(s2));

        WellnessMenuRotationService menuService = new WellnessMenuRotationService(
                mock(), mock(), swapRepo, mock(), mock(), mock(), mock());

        assertThat(menuService.getPendingSwaps())
                .extracting(WellnessSwapDto::getId).containsExactly(31L);
        assertThatThrownBy(() -> menuService.approveSwap(32L))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> menuService.rejectSwap(32L, "No"))
                .isInstanceOf(ResourceNotFoundException.class);

        setAuth(principal(1L, 1L, "ROLE_SUPER_ADMIN"));
        assertThat(clusterService.getAllClustersForCaller())
                .extracting(WellnessClusterDto::getId).containsExactly(1L, 2L);
        assertThat(menuService.getPendingSwaps())
                .extracting(WellnessSwapDto::getId).containsExactly(31L, 32L);
    }

    private static AppUser user(long id, Community community, String role) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setCommunity(community);
        u.setRole(role);
        return u;
    }

    private static UserPrincipal principal(long userId, long communityId, String authority) {
        return new UserPrincipal(
                userId, "u" + userId + "@test.local", "pw",
                List.of(new SimpleGrantedAuthority(authority)),
                null, communityId);
    }

    private static void setAuth(UserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }
}
