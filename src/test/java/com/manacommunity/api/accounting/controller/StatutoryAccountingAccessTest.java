package com.manacommunity.api.accounting.controller;

import com.manacommunity.api.accounting.dto.AccountingDtos.PublishTaxRuleRequest;
import com.manacommunity.api.accounting.service.StatutoryTaxRuleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@DisplayName("Tax rules apply to every community, so only a super admin publishes them")
class StatutoryAccountingAccessTest {

    private static final PublishTaxRuleRequest RULE = new PublishTaxRuleRequest(
            "GST_MAINTENANCE", "2027-28", "2027-04-01", "Circular 1", Map.of("gstRateBps", 1800));

    private final StatutoryTaxRuleService service = mock(StatutoryTaxRuleService.class);

    /** The controller behind Spring's own @PreAuthorize check. */
    private StatutoryAccountingController signedInAs(String role) {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("user", null, "ROLE_" + role));
        ProxyFactory proxy = new ProxyFactory(new StatutoryAccountingController(service, null, null, null));
        proxy.setProxyTargetClass(true);
        proxy.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        return (StatutoryAccountingController) proxy.getProxy();
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void superAdminPublishes() {
        signedInAs("SUPER_ADMIN").publishTaxRule(RULE);
        verify(service).publishRuleVersion(RULE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "FINANCE_MGMT_ADMIN", "RESIDENT"})
    void nobodyElsePublishes(String role) {
        StatutoryAccountingController controller = signedInAs(role);
        assertThatThrownBy(() -> controller.publishTaxRule(RULE)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "FINANCE_MGMT_ADMIN"})
    void communityFinanceStaffStillReadTheRules(String role) {
        signedInAs(role).listTaxRules(null, null);
        verify(service).listRuleVersions(null, null);
    }
}
