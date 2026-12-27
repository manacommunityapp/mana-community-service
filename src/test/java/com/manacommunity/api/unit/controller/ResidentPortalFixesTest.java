package com.manacommunity.api.unit.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.adtech.controller.VoucherController;
import com.manacommunity.api.adtech.dto.VoucherDtos.SampleVoucherDto;
import com.manacommunity.api.adtech.service.VoucherService;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import com.manacommunity.api.analytics.hub.provider.MyWorkAnalyticsProvider;
import com.manacommunity.api.config.JacksonConfig;
import com.manacommunity.api.dailyhelp.controller.DailyHelpAttendanceController;
import com.manacommunity.api.dailyhelp.dto.DailyHelpDtos.FlatAttendanceReconciliationDto;
import com.manacommunity.api.dailyhelp.repository.FlatAttendanceSessionRepository;
import com.manacommunity.api.dailyhelp.service.impl.DailyHelpAttendanceServiceImpl;
import com.manacommunity.api.events.entity.EventBookingRegistration;
import com.manacommunity.api.health.intelligence.service.HealthIntelligenceService;
import com.manacommunity.api.insurance.controller.InsuranceController;
import com.manacommunity.api.insurance.entity.InsuranceEnums.PartnerStatus;
import com.manacommunity.api.insurance.entity.InsurancePartner;
import com.manacommunity.api.insurance.entity.InsuranceProduct;
import com.manacommunity.api.insurance.repository.InsurancePartnerRepository;
import com.manacommunity.api.insurance.repository.InsuranceProductRepository;
import com.manacommunity.api.insurance.repository.InsuranceProductVersionRepository;
import com.manacommunity.api.insurance.service.InsuranceCatalogueService;
import com.manacommunity.api.marketplace.controller.MarketLostAndFoundController;
import com.manacommunity.api.media.service.MediaUrlService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.ProcurementCategory;
import com.manacommunity.api.model.SupplierProduct;
import com.manacommunity.api.model.SupplierProfile;
import com.manacommunity.api.payments.config.controller.PaymentConfigController;
import com.manacommunity.api.payments.config.dto.CheckoutOptionsResponse;
import com.manacommunity.api.payments.config.entity.PlatformPaymentConfig;
import com.manacommunity.api.payments.config.repository.PlatformPaymentConfigRepository;
import com.manacommunity.api.payments.config.service.PaymentConfigService;
import com.manacommunity.api.platform.tenant.TenantContextHolder;
import com.manacommunity.api.repository.CommunitySettingsRepository;
import com.manacommunity.api.repository.SupplierProductRepository;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.hibernate.proxy.HibernateProxy;
import org.hibernate.proxy.LazyInitializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMapping;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ResidentPortalFixesTest {

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void myWorkAnalyticsUsesActualHrColumnNames() {
        AnalyticsSql sql = mock(AnalyticsSql.class);
        when(sql.change(any(), anyString())).thenReturn(new AnalyticsSql.Change(BigDecimal.ZERO, BigDecimal.ZERO));
        when(sql.trend(any(), anyString())).thenReturn(List.of());

        MyWorkAnalyticsProvider provider = new MyWorkAnalyticsProvider(sql);
        AnalyticsReport.Builder builder = new AnalyticsReport.Builder();
        provider.build("overview", new AnalyticsQuery(2L, 99L, LocalDate.now().minusDays(29), LocalDate.now()), builder);

        ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
        verify(sql, atLeastOnce()).change(any(), queries.capture());
        List<String> allSql = queries.getAllValues();
        assertThat(allSql).allSatisfy(q -> assertThat(q)
                .contains("e.mana_user_id")
                .doesNotContain("e.user_id")
                .doesNotContain("a.status")
                .doesNotContain("l.status"));
        assertThat(allSql).anySatisfy(q -> assertThat(q).contains("a.attendance_status"));
        assertThat(allSql).anySatisfy(q -> assertThat(q).contains("l.approval_status"));
    }

    @Test
    void healthOverviewAllowsWriteTransactionForAutoCreatingPatient() throws Exception {
        Transactional tx = HealthIntelligenceService.class
                .getMethod("getOverview", Long.class, Long.class, boolean.class, UUID.class)
                .getAnnotation(Transactional.class);
        assertThat(tx).isNotNull();
        assertThat(tx.readOnly()).isFalse();
    }

    @Test
    void supplierProductSearchAvoidsNullableConcatAndSerializesWithLazySupplierProxy() throws Exception {
        SupplierProductRepository repo = mock(SupplierProductRepository.class, CALLS_REAL_METHODS);
        SupplierProduct grocery = SupplierProduct.builder()
                .id(11L)
                .name("Basmati Rice")
                .category(ProcurementCategory.FOOD_BEVERAGE)
                .unit("KG")
                .wholesalePrice(new BigDecimal("80.00"))
                .build();
        doReturn(List.of(grocery)).when(repo).findAllActiveWithSupplier();
        doReturn(List.of(grocery)).when(repo).searchByCategoryAndPattern(ProcurementCategory.FOOD_BEVERAGE, "%rice%");

        assertThat(repo.search(null, null)).containsExactly(grocery);
        assertThat(repo.search(ProcurementCategory.FOOD_BEVERAGE, " Rice ")).containsExactly(grocery);

        SupplierProfile supplier = SupplierProfile.builder().id(9L).businessName("Fresh Supply").build();
        grocery.setSupplier(supplier);

        @SuppressWarnings("unchecked")
        ObjectProvider<MediaUrlService> mediaProvider = mock(ObjectProvider.class);
        ObjectMapper mapper = new JacksonConfig().objectMapper(mediaProvider);
        String json = mapper.writeValueAsString(grocery);
        assertThat(json).contains("Basmati Rice").contains("Fresh Supply");

        var ignoreProps = SupplierProduct.class.getDeclaredField("supplier")
                .getAnnotation(com.fasterxml.jackson.annotation.JsonIgnoreProperties.class);
        assertThat(ignoreProps).isNotNull();
        assertThat(ignoreProps.value()).contains("hibernateLazyInitializer", "handler");
    }

    @Test
    void eventRegistrationJsonHidesLazyUserAndCommunityProxies() throws Exception {
        AppUser lazyUser = mock(AppUser.class, withSettings().extraInterfaces(HibernateProxy.class));
        Community lazyCommunity = mock(Community.class, withSettings().extraInterfaces(HibernateProxy.class));
        EventBookingRegistration reg = EventBookingRegistration.builder()
                .id(5L)
                .activityTitle("Diwali Mela")
                .participantName("Sandeep")
                .user(lazyUser)
                .community(lazyCommunity)
                .build();

        @SuppressWarnings("unchecked")
        ObjectProvider<MediaUrlService> mediaProvider = mock(ObjectProvider.class);
        ObjectMapper mapper = new JacksonConfig().objectMapper(mediaProvider);
        String json = mapper.writeValueAsString(reg);
        assertThat(json).contains("Diwali Mela").doesNotContain("hibernateLazyInitializer");
    }

    @Test
    void voucherControllerDefaultsSocietyIdFromLoggedInUserOrReturnsEmpty() {
        VoucherService voucherService = mock(VoucherService.class);
        LoggedInUserService users = mock(LoggedInUserService.class);
        VoucherController controller = new VoucherController(voucherService, users);
        UserPrincipal principal = mock(UserPrincipal.class);

        AppUser resident = new AppUser();
        resident.setId(44L);
        resident.setCommunity(Community.builder().id(2L).name("Lakshmi").build());
        when(users.resolve(principal)).thenReturn(resident);
        when(voucherService.listAvailableVouchers("2", resident)).thenReturn(List.of());

        ResponseEntity<List<SampleVoucherDto>> resp = controller.listAvailableVouchers(null, principal);
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        verify(voucherService).listAvailableVouchers("2", resident);

        AppUser standalone = new AppUser();
        standalone.setId(45L);
        when(users.resolve(principal)).thenReturn(standalone);
        ResponseEntity<List<SampleVoucherDto>> standaloneResp = controller.listAvailableVouchers(null, principal);
        assertThat(standaloneResp.getStatusCode().value()).isEqualTo(200);
        assertThat(standaloneResp.getBody()).isEmpty();
    }

    @Test
    void paymentConfigFallsBackToPlatformDefaultsWhenCommunitySettingsAbsent() {
        PlatformPaymentConfigRepository platformRepo = mock(PlatformPaymentConfigRepository.class);
        CommunitySettingsRepository settingsRepo = mock(CommunitySettingsRepository.class);
        PlatformPaymentConfig platform = new PlatformPaymentConfig();
        platform.setCashfreeEnabled(true);
        platform.setDefaultGateway("CASHFREE");
        when(platformRepo.findFirstByOrderByIdAsc()).thenReturn(Optional.of(platform));
        when(settingsRepo.findByCommunityId(2L)).thenReturn(Optional.empty());

        PaymentConfigService service = new PaymentConfigService(platformRepo, settingsRepo);
        PaymentConfigController controller = new PaymentConfigController(service);

        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getCommunityId()).thenReturn(null);
        CheckoutOptionsResponse noCommunity = controller.getCheckoutOptions(principal).getBody();
        assertThat(noCommunity).isNotNull();
        assertThat(noCommunity.getGatewayOptions()).contains("CASHFREE");

        when(principal.getCommunityId()).thenReturn(2L);
        CheckoutOptionsResponse missingSettings = controller.getCheckoutOptions(principal).getBody();
        assertThat(missingSettings).isNotNull();
        assertThat(missingSettings.getDefaultGateway()).isEqualTo("CASHFREE");
    }

    @Test
    void dailyHelpHistoryDefaultsFlatAndDateRangeWhenOmitted() {
        FlatAttendanceSessionRepository attendanceRepo = mock(FlatAttendanceSessionRepository.class);
        FlatMembershipRepository membershipRepo = mock(FlatMembershipRepository.class);
        DailyHelpAttendanceServiceImpl service = new DailyHelpAttendanceServiceImpl(
                null, null, null, attendanceRepo, null);
        ReflectionTestUtils.setField(service, "flatMembershipRepo", membershipRepo);
        DailyHelpAttendanceController controller = new DailyHelpAttendanceController(service);

        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getId()).thenReturn(77L);
        when(principal.getCommunityId()).thenReturn(2L);
        Community comm = Community.builder().id(2L).name("C2").build();
        CommunityFlat flat = CommunityFlat.builder().id(806L).community(comm).flatNumber("806").build();
        when(membershipRepo.findByUserIdWithFlatAndCommunity(77L)).thenReturn(
                List.of(FlatMembership.builder().flat(flat).isPrimaryResident(true).build()));
        when(attendanceRepo.findFlatAttendanceHistory(eq(2L), eq(806L), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of());

        ResponseEntity<List<FlatAttendanceReconciliationDto>> res =
                controller.getFlatHistory(principal, null, null, null, null);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody()).isEmpty();
        verify(attendanceRepo).findFlatAttendanceHistory(eq(2L), eq(806L), any(LocalDate.class), any(LocalDate.class));
    }

    @Test
    void lostAndFoundControllerExposesHyphenatedAndLegacyAliasAndInsuranceCatalogueAllowsNullCategory() {
        RequestMapping mapping = MarketLostAndFoundController.class.getAnnotation(RequestMapping.class);
        assertThat(mapping.value()).contains("/api/marketplace/lost-and-found", "/api/marketplace/lost-found");

        InsuranceProductRepository prods = mock(InsuranceProductRepository.class);
        InsuranceProductVersionRepository vers = mock(InsuranceProductVersionRepository.class);
        InsurancePartnerRepository partners = mock(InsurancePartnerRepository.class);
        InsuranceCatalogueService catalogueService = new InsuranceCatalogueService(prods, vers, partners);
        InsuranceProduct p = InsuranceProduct.builder().id(1L).partnerId(2L).name("Health Care").status("ACTIVE").build();
        when(prods.findByStatus("ACTIVE")).thenReturn(List.of(p));
        when(partners.findById(2L)).thenReturn(Optional.of(InsurancePartner.builder().id(2L).status(PartnerStatus.ACTIVE)
                .authorisationVerified(true).legalName("Insurer").partnerType("INSURER").build()));
        when(vers.findByProductIdAndVerificationStatusOrderByVersionNoDesc(eq(1L), any())).thenReturn(List.of());

        InsuranceController controller = new InsuranceController(null, catalogueService, null, null, null, null, null);
        assertThat(controller.catalogue(null)).isEmpty();
        verify(prods).findByStatus("ACTIVE");
    }
}
