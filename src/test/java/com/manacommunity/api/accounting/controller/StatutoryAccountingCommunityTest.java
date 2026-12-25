package com.manacommunity.api.accounting.controller;

import com.manacommunity.api.accounting.dto.AccountingDtos.MaintenanceGstRequest;
import com.manacommunity.api.accounting.dto.AccountingDtos.RecalculateTaxRequest;
import com.manacommunity.api.accounting.dto.AccountingDtos.VendorTdsRequest;
import com.manacommunity.api.accounting.service.StatutoryTaxRuleService;
import com.manacommunity.api.platform.tenant.TenantContextHolder;
import com.manacommunity.api.rbac.service.CrossSocietyTenantGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@DisplayName("Tax calculations are for the community the request is signed in to")
class StatutoryAccountingCommunityTest {

    private static final long ACTIVE = 7L;
    private static final long OTHER = 8L;

    private final StatutoryTaxRuleService service = mock(StatutoryTaxRuleService.class);
    private final StatutoryAccountingController controller =
            new StatutoryAccountingController(service, null, null, new CrossSocietyTenantGuard());

    @BeforeEach
    void signIn() {
        TenantContextHolder.setContext(ACTIVE, null, null, 1L);
    }

    @AfterEach
    void signOut() {
        TenantContextHolder.clear();
    }

    @Test
    void theActiveCommunityIsServed() {
        controller.calculateMaintenanceGst(gst(ACTIVE));
        controller.calculateVendorTds(tds(ACTIVE));
        controller.recalculateMidFy(recalculation(ACTIVE));

        verify(service).calculateMaintenanceGst(gst(ACTIVE));
        verify(service).calculateVendorTds(tds(ACTIVE));
        verify(service).recalculateRange(recalculation(ACTIVE));
    }

    @Test
    void anotherCommunityIsRefusedBeforeAnythingIsCalculated() {
        assertThatThrownBy(() -> controller.calculateMaintenanceGst(gst(OTHER))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.calculateVendorTds(tds(OTHER))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.recalculateMidFy(recalculation(OTHER))).isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(service);
    }

    private static MaintenanceGstRequest gst(long societyId) {
        return new MaintenanceGstRequest(societyId, "2026-27", "2026-12-01", "A-101", null, true, 0L, List.of(), true);
    }

    private static VendorTdsRequest tds(long societyId) {
        return new VendorTdsRequest(societyId, "2026-27", "2026-12-01", "V-1", "ABCPE1234F", null, "194C", 100_000L, true);
    }

    private static RecalculateTaxRequest recalculation(long societyId) {
        return new RecalculateTaxRequest(societyId, "2026-27", "GST_MAINTENANCE",
                "00000000-0000-0000-0000-000000000001", "2026-04-01", "2026-12-01");
    }
}
