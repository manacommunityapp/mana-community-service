package com.manacommunity.api.payments.controller;

import com.manacommunity.api.notification.resident.ResidentNotifier;
import com.manacommunity.api.payments.entity.BillReminder;
import com.manacommunity.api.payments.entity.PaymentDispute;
import com.manacommunity.api.payments.entity.PaymentMandate;
import com.manacommunity.api.payments.entity.PaymentReceipt;
import com.manacommunity.api.payments.entity.PaymentRequestLink;
import com.manacommunity.api.payments.repository.BillReminderRepository;
import com.manacommunity.api.payments.repository.PaymentMandateRepository;
import com.manacommunity.api.payments.service.BillReminderService;
import com.manacommunity.api.payments.service.PaymentDisputeService;
import com.manacommunity.api.payments.service.PaymentMandateService;
import com.manacommunity.api.payments.service.PaymentReceiptService;
import com.manacommunity.api.payments.service.PaymentRequestLinkService;
import com.manacommunity.api.payments.service.PaymentTimelineService;
import com.manacommunity.api.platform.tenant.TenantRateLimitService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.support.WithMockUserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        PaymentReceiptController.class,
        PaymentDisputeController.class,
        BillReminderController.class,
        PaymentRequestLinkController.class,
        PaymentTimelineController.class,
        PaymentMandateController.class
})
@Import(PaymentAuxiliarySecurityTest.MethodSecurityConfig.class)
@org.springframework.test.context.TestPropertySource(properties = "app.launch.bank-mandates-enabled=true")
class PaymentAuxiliarySecurityTest extends BaseWebMvcTest {

    @TestConfiguration
    @EnableMethodSecurity(prePostEnabled = true)
    static class MethodSecurityConfig {
    }

    @MockitoBean private PaymentReceiptService receiptService;
    @MockitoBean private PaymentDisputeService disputeService;
    @MockitoBean private BillReminderService billReminderService;
    @MockitoBean private PaymentRequestLinkService requestLinkService;
    @MockitoBean private PaymentTimelineService timelineService;
    @MockitoBean private PaymentMandateService mandateService;

    @BeforeEach
    void allowTenantTraffic() {
        when(tenantRateLimitService.checkTenant(anyLong()))
                .thenReturn(new TenantRateLimitService.TenantRateLimitResult(true, 600, 599, 9_999_999_999L));
    }

    @Test
    @WithMockUserPrincipal(id = 42L, communityId = 1L, role = "MEMBER")
    void residentDeniedCommunityWideReadsAndAdminPaymentMutations() throws Exception {
        mockMvc.perform(get("/api/payments/receipts")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments/receipts").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":100}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/payments/disputes")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/payments/disputes/open")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/payments/disputes/9/resolve").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"resolution\":\"Forged\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/payments/bill-reminders")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/payments/request-links/7/paid").with(csrf())).andExpect(status().isForbidden());

        mockMvc.perform(get("/api/payments/timeline")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments/timeline").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"eventType\":\"FAKE\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/payments/mandates")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments/mandates").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mandateType\":\"UPI\",\"provider\":\"NPCI\",\"maxAmount\":5000,\"frequency\":\"MONTHLY\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUserPrincipal(id = 42L, communityId = 1L, role = "MEMBER")
    void residentCanUseOwnScopedEndpointsAndCannotForgeDisputeResolution() throws Exception {
        when(receiptService.listByUser(1L, 42L)).thenReturn(List.of());
        when(disputeService.listByUser(1L, 42L)).thenReturn(List.of());
        when(disputeService.raise(any())).thenAnswer(inv -> inv.getArgument(0));
        when(billReminderService.listByUser(1L, 42L)).thenReturn(List.of());
        when(requestLinkService.listCreatedBy(1L, 42L)).thenReturn(List.of());
        when(timelineService.listForUser(eq(1L), eq(42L), anyInt())).thenReturn(List.of());
        when(mandateService.listByUser(1L, 42L)).thenReturn(List.of());

        mockMvc.perform(get("/api/payments/receipts/my")).andExpect(status().isOk());
        mockMvc.perform(get("/api/payments/disputes/my")).andExpect(status().isOk());
        mockMvc.perform(get("/api/payments/bill-reminders/my")).andExpect(status().isOk());
        mockMvc.perform(get("/api/payments/request-links/my")).andExpect(status().isOk());
        mockMvc.perform(get("/api/payments/timeline/my")).andExpect(status().isOk());
        mockMvc.perform(get("/api/payments/mandates/my")).andExpect(status().isOk());

        mockMvc.perform(post("/api/payments/disputes").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":999,\"amount\":500,\"reason\":\"DOUBLE_DEBIT\",\"status\":\"RESOLVED\",\"resolution\":\"Auto\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(42))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.resolution").doesNotExist());

        when(billReminderService.markPaid(1L, 12L, 42L, false))
                .thenThrow(new AccessDeniedException("Cannot modify another user's bill reminder"));
        mockMvc.perform(put("/api/payments/bill-reminders/12/paid").with(csrf()))
                .andExpect(status().isForbidden());

        when(mandateService.cancel(1L, 15L, 42L, false, "stop"))
                .thenThrow(new AccessDeniedException("Cannot cancel another user's payment mandate"));
        mockMvc.perform(put("/api/payments/mandates/15/cancel").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"stop\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUserPrincipal(id = 10L, communityId = 1L, role = "COMMUNITY_ADMIN")
    void communityAdminCanAccessCommunityWideAndSettlementEndpoints() throws Exception {
        when(receiptService.listAll(1L)).thenReturn(List.of(new PaymentReceipt()));
        when(disputeService.listOpen(1L)).thenReturn(List.of());
        when(disputeService.resolve(1L, 9L, "Refunded")).thenReturn(new PaymentDispute());
        when(requestLinkService.markPaid(1L, 7L, 10L)).thenReturn(new PaymentRequestLink());
        when(mandateService.approve(any())).thenReturn(new PaymentMandate());

        mockMvc.perform(get("/api/payments/receipts")).andExpect(status().isOk());
        mockMvc.perform(get("/api/payments/disputes/open")).andExpect(status().isOk());
        mockMvc.perform(put("/api/payments/disputes/9/resolve").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"resolution\":\"Refunded\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/payments/request-links/7/paid").with(csrf())).andExpect(status().isOk());
        mockMvc.perform(post("/api/payments/mandates").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":42,\"mandateType\":\"ENACH\",\"provider\":\"CASHFREE\",\"maxAmount\":10000,\"frequency\":\"MONTHLY\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void serviceOwnershipEnforcesOwnerOrAdminForBillRemindersAndMandates() {
        BillReminderRepository reminderRepo = Mockito.mock(BillReminderRepository.class);
        BillReminderService realReminderService = new BillReminderService(reminderRepo, Mockito.mock(ResidentNotifier.class));
        BillReminder otherUsersReminder = new BillReminder();
        otherUsersReminder.setId(5L);
        otherUsersReminder.setCommunityId(1L);
        otherUsersReminder.setUserId(99L);
        when(reminderRepo.findById(5L)).thenReturn(Optional.of(otherUsersReminder));
        when(reminderRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> realReminderService.markPaid(1L, 5L, 42L, false))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(realReminderService.markPaid(1L, 5L, 99L, false).getPaid()).isTrue();
        assertThat(realReminderService.markPaid(1L, 5L, 10L, true).getPaid()).isTrue();

        PaymentMandateRepository mandateRepo = Mockito.mock(PaymentMandateRepository.class);
        PaymentMandateService realMandateService = new PaymentMandateService(mandateRepo);
        PaymentMandate otherUsersMandate = new PaymentMandate();
        otherUsersMandate.setId(8L);
        otherUsersMandate.setCommunityId(1L);
        otherUsersMandate.setUserId(99L);
        otherUsersMandate.setMaxAmount(BigDecimal.TEN);
        when(mandateRepo.findById(8L)).thenReturn(Optional.of(otherUsersMandate));
        when(mandateRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> realMandateService.cancel(1L, 8L, 42L, false, "hi"))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(realMandateService.cancel(1L, 8L, 99L, false, "done").getActive()).isFalse();
        assertThat(realMandateService.cancel(1L, 8L, 10L, true, "admin").getActive()).isFalse();
    }
}
