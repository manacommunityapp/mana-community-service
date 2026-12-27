package com.manacommunity.api.unit.service;

import com.manacommunity.api.audit.TamperResistantAuditService;
import com.manacommunity.api.exception.ManaCommunityException;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.model.RolePermission;
import com.manacommunity.api.payments.config.CashfreeClientConfig;
import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.config.RazorpayClientConfig;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.repository.CashfreeOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.service.PaymentAmountResolver;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import com.manacommunity.api.privacy.DataRetentionPolicy;
import com.manacommunity.api.privacy.DataRetentionPolicyRepository;
import com.manacommunity.api.privacy.DataRetentionService;
import com.manacommunity.api.privacy.PrivacyAuditService;
import com.manacommunity.api.repository.AuditLogRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.repository.RoleRepository;
import com.manacommunity.api.security.AuditLogService;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.security.CaptchaVerificationService;
import com.manacommunity.api.security.FieldEncryptionService;
import com.manacommunity.api.security.JwtTokenProvider;
import com.manacommunity.api.security.RsaKeyService;
import com.manacommunity.api.security.TokenBlacklistService;
import com.manacommunity.api.service.CommunityBlockConfigService;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.service.OtpService;
import com.manacommunity.api.service.impl.RolePermissionServiceImpl;
import com.manacommunity.api.user.dto.AuthResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.SessionService;
import com.manacommunity.api.user.service.impl.AuthServiceImpl;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Security & Privacy Compliance Hardening Tests")
class SecurityComplianceHardeningTest {

    @Mock AppUserRepository userRepository;
    @Mock CommunityRepository communityRepository;
    @Mock RoleRepository roleRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock JwtTokenProvider jwtTokenProvider;
    @Mock AuditLogService auditLog;
    @Mock AuditService auditService;
    @Mock SessionService sessionService;
    @Mock FieldEncryptionService fieldEncryptionService;
    @Mock CommunityModuleService communityModuleService;
    @Mock TokenBlacklistService tokenBlacklistService;
    @Mock OtpService otpService;
    @Mock CommunityBlockConfigService blockConfigService;
    @Mock NotificationManagementService notificationService;
    @Mock RsaKeyService rsaKeyService;
    @Mock CaptchaVerificationService captchaVerificationService;
    @Mock com.manacommunity.api.privacy.ConsentRecordRepository consentRecordRepository;

    @InjectMocks AuthServiceImpl authService;

    @Test
    @DisplayName("refreshToken enforces single-use rotation by blacklisting consumed refresh jti and rejecting replay")
    void refreshTokenSingleUseRotationBlocksReplay() {
        AppUser user = new AppUser();
        user.setId(42L);
        user.setEmail("resident@example.com");
        user.setFullName("Resident");
        user.setRole("USER");
        user.setIsActive(true);

        String refreshJwt = "refresh.jwt.token";
        String refreshJti = "jti-refresh-1";
        long expiryMs = System.currentTimeMillis() + 60_000L;

        when(jwtTokenProvider.validateToken(refreshJwt)).thenReturn(true);
        when(jwtTokenProvider.isRefreshToken(refreshJwt)).thenReturn(true);
        when(jwtTokenProvider.getJti(refreshJwt)).thenReturn(refreshJti);
        when(jwtTokenProvider.getExpiryMs(refreshJwt)).thenReturn(expiryMs);
        when(jwtTokenProvider.getUserId(refreshJwt)).thenReturn(42L);
        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        when(jwtTokenProvider.generateTokenForContext(any(), any(), any(), any(), any(), any()))
                .thenReturn("new.access.jwt");
        when(jwtTokenProvider.generateRefreshTokenForContext(any(), any(), any(), any(), any()))
                .thenReturn("new.refresh.jwt");

        // First use succeeds and blacklists the consumed refresh JTI
        when(tokenBlacklistService.isBlacklisted(refreshJti)).thenReturn(false).thenReturn(true);

        AuthResponse first = authService.refreshToken(refreshJwt);
        assertThat(first.getToken()).isEqualTo("new.access.jwt");
        assertThat(first.getRefreshToken()).isEqualTo("new.refresh.jwt");
        verify(tokenBlacklistService).blacklist(refreshJti, expiryMs);

        // Replay of the already-rotated refresh token must fail with 401 REFRESH_TOKEN_REUSED
        assertThatThrownBy(() -> authService.refreshToken(refreshJwt))
                .isInstanceOf(ManaCommunityException.class)
                .hasMessageContaining("already been used or revoked");
    }

    @Test
    @DisplayName("logout blacklists both access token and refresh token JTIs")
    void logoutBlacklistsAccessAndRefreshTokens() {
        long accessExp = System.currentTimeMillis() + 30_000L;
        long refreshExp = System.currentTimeMillis() + 300_000L;
        when(jwtTokenProvider.getJti("access-1")).thenReturn("jti-acc-1");
        when(jwtTokenProvider.getExpiryMs("access-1")).thenReturn(accessExp);
        when(jwtTokenProvider.getJti("refresh-1")).thenReturn("jti-ref-1");
        when(jwtTokenProvider.getExpiryMs("refresh-1")).thenReturn(refreshExp);

        authService.logout(42L, "resident@example.com", "access-1", "refresh-1");

        verify(tokenBlacklistService).blacklist("jti-acc-1", accessExp);
        verify(tokenBlacklistService).blacklist("jti-ref-1", refreshExp);
        verify(sessionService).endSession(42L);
    }

    @Test
    @DisplayName("Cashfree webhook verification enforces constant-time HMAC and 5-minute replay window")
    void cashfreeWebhookSignatureEnforcesFreshnessAndValidSignature() throws Exception {
        CashfreeProperties props = new CashfreeProperties();
        props.setWebhookSecret("cf-webhook-secret-key-for-hmac-test");

        CashfreePaymentService service = new CashfreePaymentService(
                mock(CashfreeOrderRepository.class),
                props,
                mock(RestTemplate.class),
                mock(AuditService.class),
                null,
                null,
                mock(ApplicationEventPublisher.class),
                mock(DomainEventPublisher.class),
                mock(ObjectProvider.class),
                null,
                mock(PaymentAmountResolver.class)
        );

        String payload = "{\"data\":{\"order\":{\"order_id\":\"ORD-1\"}}}";
        String freshTs = String.valueOf(System.currentTimeMillis());
        String validSig = signCashfree(payload, freshTs, props.getWebhookSecret());

        Boolean valid = ReflectionTestUtils.invokeMethod(service, "verifyWebhookSignature", payload, validSig, freshTs);
        Boolean forged = ReflectionTestUtils.invokeMethod(service, "verifyWebhookSignature", payload, validSig + "x", freshTs);

        String staleTs = String.valueOf(System.currentTimeMillis() - 600_000L);
        String staleSig = signCashfree(payload, staleTs, props.getWebhookSecret());
        Boolean stale = ReflectionTestUtils.invokeMethod(service, "verifyWebhookSignature", payload, staleSig, staleTs);

        assertThat(valid).isTrue();
        assertThat(forged).isFalse();
        assertThat(stale).isFalse();
    }

    @Test
    @DisplayName("TamperResistantAuditService rejects default or short HMAC secret outside dev/test profiles")
    void auditServiceRejectsWeakSecretInProdProfile() {
        AuditLogRepository repo = mock(AuditLogRepository.class);
        TamperResistantAuditService prodWeak = new TamperResistantAuditService(
                repo, "mana-audit-tamper-resistant-immutable-secret-key-2026");
        ReflectionTestUtils.setField(prodWeak, "environment", new MockEnvironment().withProperty("dummy", "1"));
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        ReflectionTestUtils.setField(prodWeak, "environment", prodEnv);

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(prodWeak, "validateHmacSecretOnStartup"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_AUDIT_HMAC_SECRET");

        // Strong >= 32-byte secret succeeds in prod
        TamperResistantAuditService prodStrong = new TamperResistantAuditService(
                repo, "prod-32-byte-plus-strong-audit-hmac-secret-key-2026");
        ReflectionTestUtils.setField(prodStrong, "environment", prodEnv);
        assertThatCode(() -> ReflectionTestUtils.invokeMethod(prodStrong, "validateHmacSecretOnStartup"))
                .doesNotThrowAnyException();

        // Dev profile permits the fallback default secret
        MockEnvironment devEnv = new MockEnvironment();
        devEnv.setActiveProfiles("dev");
        ReflectionTestUtils.setField(prodWeak, "environment", devEnv);
        assertThatCode(() -> ReflectionTestUtils.invokeMethod(prodWeak, "validateHmacSecretOnStartup"))
                .doesNotThrowAnyException();

        // AuditIntegrityVerifier must also reject weak/default secret outside dev/test profiles
        com.manacommunity.api.audit.AuditIntegrityVerifier verifierWeak =
                new com.manacommunity.api.audit.AuditIntegrityVerifier(
                        repo, "mana-audit-tamper-resistant-immutable-secret-key-2026");
        ReflectionTestUtils.setField(verifierWeak, "environment", prodEnv);
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(verifierWeak, "validateHmacSecretOnStartup"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_AUDIT_HMAC_SECRET");
    }

    @Test
    @DisplayName("RolePermissionServiceImpl resolves permissions scoped to activeCommunityId rather than default home community")
    void rolePermissionsAreScopedToActiveCommunity() {
        RoleRepository rRepo = mock(RoleRepository.class);
        RolePermissionRepository rpRepo = mock(RolePermissionRepository.class);
        AppUserRepository uRepo = mock(AppUserRepository.class);
        RolePermissionServiceImpl service = new RolePermissionServiceImpl(rRepo, rpRepo, uRepo, auditService,
                mock(com.manacommunity.api.rbac.history.RoleHistoryService.class));

        Community homeComm = new Community();
        homeComm.setId(1L);
        AppUser user = new AppUser();
        user.setId(77L);
        user.setCommunity(homeComm);
        user.setRole("TREASURER");

        Role roleComm1 = new Role();
        roleComm1.setId(10L);
        roleComm1.setName("TREASURER");
        roleComm1.setCommunityId(1L);

        Role roleComm2 = new Role();
        roleComm2.setId(20L);
        roleComm2.setName("TREASURER");
        roleComm2.setCommunityId(2L);

        RolePermission permComm1 = RolePermission.builder()
                .role("TREASURER").roleEntity(roleComm1).permissionKey("billing.approve").build();
        RolePermission permComm2 = RolePermission.builder()
                .role("TREASURER").roleEntity(roleComm2).permissionKey("marketplace.view").build();

        when(rpRepo.findAllRoleTemplatesWithRoleEntity()).thenReturn(List.of(permComm1, permComm2));

        // Treasurer of community 2 as well; being treasurer of community 1 alone would give nothing here.
        user.getUserRoles().add(roleComm2);

        List<String> comm2Perms = service.getEffectivePermissionsForUser(user, 2L);
        assertThat(comm2Perms).containsExactly("marketplace.view").doesNotContain("billing.approve");
    }

    @Test
    @DisplayName("DataRetentionService paginates marketplace orders instead of calling Pageable.unpaged()")
    void marketplaceOrderRetentionUsesBoundedPagination() {
        DataRetentionPolicyRepository policyRepo = mock(DataRetentionPolicyRepository.class);
        VisitorPassRepository visitorRepo = mock(VisitorPassRepository.class);
        MarketOrderRepository orderRepo = mock(MarketOrderRepository.class);
        PrivacyAuditService privacyAuditService = mock(PrivacyAuditService.class);

        DataRetentionService retentionService = new DataRetentionService(
                policyRepo, visitorRepo, orderRepo, privacyAuditService, auditService);

        DataRetentionPolicy policy = DataRetentionPolicy.builder()
                .id(1L)
                .communityId(5L)
                .dataCategory("MARKETPLACE_ORDERS")
                .retentionPeriodDays(90)
                .actionOnExpiry("ANONYMIZE")
                .isActive(true)
                .build();

        MarketOrder expiredOrder = MarketOrder.builder()
                .id(101L)
                .orderNumber("MKT-101")
                .status(MarketOrder.OrderStatus.COMPLETED)
                .subtotalAmount(BigDecimal.TEN)
                .totalAmount(BigDecimal.TEN)
                .deliveryAddress("Flat A-101, Mana Towers")
                .build();
        expiredOrder.setCreatedAt(LocalDateTime.now().minusDays(120));

        when(policyRepo.findByIsActiveTrue()).thenReturn(List.of(policy));
        when(orderRepo.findByCommunityId(eq(5L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(expiredOrder), PageRequest.of(0, 2000), 1));

        retentionService.executeRetentionEnforcement();

        assertThat(expiredOrder.getDeliveryAddress()).isNull();
        verify(orderRepo).save(expiredOrder);
        verify(orderRepo, never()).findAll(Pageable.unpaged());
    }

    @Test
    @DisplayName("Payment gateway production guards reject placeholders and test/sandbox endpoints in prod")
    void paymentGatewayProdGuardsRejectPlaceholdersAndSandbox() {
        RazorpayProperties rzp = new RazorpayProperties();
        rzp.setEnabled(true);
        rzp.setKeyId("rzp_test_placeholder");
        rzp.setKeySecret("placeholder_secret");
        rzp.setWebhookSecret("placeholder_webhook_secret");

        assertThatCode(() -> RazorpayClientConfig.validateConfiguration(new String[]{"dev"}, rzp))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> RazorpayClientConfig.validateConfiguration(new String[]{"prod"}, rzp))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RAZORPAY");

        rzp.setKeyId("rzp_test_1234567890");
        rzp.setKeySecret("live_secret_value");
        rzp.setWebhookSecret("live_webhook_value");
        assertThatThrownBy(() -> RazorpayClientConfig.validateConfiguration(new String[]{"prod"}, rzp))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("rzp_live_");

        rzp.setKeyId("rzp_live_1234567890");
        assertThatCode(() -> RazorpayClientConfig.validateConfiguration(new String[]{"prod"}, rzp))
                .doesNotThrowAnyException();

        CashfreeProperties cf = new CashfreeProperties();
        cf.setEnabled(true);
        cf.setAppId("TEST_APP_ID_PLACEHOLDER");
        cf.setSecretKey("TEST_SECRET_PLACEHOLDER");
        cf.setWebhookSecret("TEST_WEBHOOK_SECRET_PLACEHOLDER");
        cf.setBaseUrl("https://sandbox.cashfree.com/pg");

        assertThatCode(() -> CashfreeClientConfig.validateConfiguration(new String[]{"test"}, cf))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> CashfreeClientConfig.validateConfiguration(new String[]{"prod"}, cf))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CASHFREE");

        cf.setAppId("cf_live_app_1");
        cf.setSecretKey("cf_live_secret_1");
        cf.setWebhookSecret("cf_live_webhook_1");
        assertThatThrownBy(() -> CashfreeClientConfig.validateConfiguration(new String[]{"prod"}, cf))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CASHFREE_BASE_URL");

        cf.setBaseUrl("https://api.cashfree.com/pg");
        assertThatCode(() -> CashfreeClientConfig.validateConfiguration(new String[]{"prod"}, cf))
                .doesNotThrowAnyException();
    }

    private static String signCashfree(String payload, String timestamp, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hmac = mac.doFinal((timestamp + payload).getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(hmac);
    }
}
