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
import com.manacommunity.api.kyc.controller.KycController;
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
