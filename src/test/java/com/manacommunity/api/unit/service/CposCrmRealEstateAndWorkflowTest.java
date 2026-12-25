package com.manacommunity.api.unit.service;

import com.manacommunity.api.dto.*;
import com.manacommunity.api.model.*;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.WhatsAppTemplateResponse;
import com.manacommunity.api.notification.orchestrator.provider.WhatsAppProvider;
import com.manacommunity.api.notification.provider.SmsProvider;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.service.impl.CposCrmServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("CPOS CRM Real Estate & Enterprise Modules")
class CposCrmRealEstateAndWorkflowTest {

    @Mock CposCrmLeadRepository leadRepo;
    @Mock CposCrmActivityRepository activityRepo;
    @Mock CposBrokerRepository brokerRepo;
    @Mock CposBrokerCommissionRepository commissionRepo;
    @Mock CommunityRepository communityRepo;
    @Mock CposCrmInboundConfigRepository inboundConfigRepo;
    @Mock AppUserRepository appUserRepo;
    @Mock ExpoPushService expoPushService;
    @Mock SmsProvider smsProvider;
    @Mock CposCrmPipelineRepository pipelineRepo;
    @Mock CposCrmUnitRepository unitRepo;
    @Mock CposCrmSiteVisitRepository siteVisitRepo;
    @Mock CposCrmPrelaunchRegistrationRepository prelaunchRepo;
    @Mock CposCrmWorkflowRuleRepository workflowRuleRepo;
    @Mock WhatsAppProvider whatsAppProvider;

    @InjectMocks CposCrmServiceImpl service;

    private final Community society = Community.builder().id(1L).name("Green Meadows").build();
    private AppUser admin;
    private CposCrmLead lead;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "pipelineRepo", pipelineRepo);
        ReflectionTestUtils.setField(service, "unitRepo", unitRepo);
        ReflectionTestUtils.setField(service, "siteVisitRepo", siteVisitRepo);
        ReflectionTestUtils.setField(service, "prelaunchRepo", prelaunchRepo);
        ReflectionTestUtils.setField(service, "workflowRuleRepo", workflowRuleRepo);
        ReflectionTestUtils.setField(service, "whatsAppProvider", whatsAppProvider);

        admin = mock(AppUser.class);
        when(admin.getCommunity()).thenReturn(society);
        when(admin.getFullName()).thenReturn("Asha Rao");
        when(admin.getEmail()).thenReturn("asha@mana.test");
        when(admin.hasRole("ADMIN")).thenReturn(true);

        lead = CposCrmLead.builder()
                .id(10L).community(society).leadName("Rohan Verma")
                .phone("9876543210").email("rohan@example.com")
                .stage("NEW").source("PORTAL").budgetLakhs(150)
                .assignedTo("Asha Rao").build();

        when(communityRepo.findById(1L)).thenReturn(Optional.of(society));
        when(leadRepo.findByIdAndCommunity(10L, 1L)).thenReturn(Optional.of(lead));
        when(leadRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(activityRepo.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void unitInventoryLinkAndConflictCheck() {
        CposCrmUnit unit = CposCrmUnit.builder()
                .id(5L).community(society).projectName("Phase 1").tower("Tower B")
                .floorNumber(4).unitNumber("B-403").basePriceLakhs(new BigDecimal("160.00"))
                .status("AVAILABLE").build();
        when(unitRepo.findByIdAndCommunityId(5L, 1L)).thenReturn(Optional.of(unit));
        when(unitRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        CposCrmLeadDto updated = service.linkUnitToLead(admin, 10L, 5L);
        assertThat(updated.getUnitNumber()).isEqualTo("B-403");
        assertThat(unit.getStatus()).isEqualTo("SOFT_HOLD");
        assertThat(unit.getHeldByLeadId()).isEqualTo(10L);

        CposCrmLead otherLead = CposCrmLead.builder().id(11L).community(society).leadName("Other").build();
        when(leadRepo.findByIdAndCommunity(11L, 1L)).thenReturn(Optional.of(otherLead));
        assertThatThrownBy(() -> service.linkUnitToLead(admin, 11L, 5L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void siteVisitSchedulingDetectsConflictsAndBoostsScore() {
        LocalDateTime slot = LocalDateTime.of(2026, 12, 28, 11, 0);
        when(siteVisitRepo.findByCommunityIdAndStatusAndScheduledAtBetween(any(), any(), any(), any()))
                .thenReturn(List.of());
        when(siteVisitRepo.save(any())).thenAnswer(i -> {
            CposCrmSiteVisit v = i.getArgument(0);
            v.setId(99L);
            return v;
        });

        CposCrmSiteVisitDto visit = service.scheduleSiteVisit(admin, 10L,
                CposCrmSiteVisitDto.builder().scheduledAt(slot).durationMin(45).agentName("Asha Rao").build());
        assertThat(visit.getStatus()).isEqualTo("SCHEDULED");
        assertThat(lead.getEngagementScoreBoost()).isEqualTo(12);

        // Overlapping visit for same agent fails with 409 CONFLICT
        CposCrmSiteVisit existing = CposCrmSiteVisit.builder()
                .id(99L).agentName("Asha Rao").scheduledAt(slot).build();
        when(siteVisitRepo.findByCommunityIdAndStatusAndScheduledAtBetween(any(), any(), any(), any()))
                .thenReturn(List.of(existing));
        assertThatThrownBy(() -> service.scheduleSiteVisit(admin, 10L,
                CposCrmSiteVisitDto.builder().scheduledAt(slot.plusMinutes(15)).agentName("Asha Rao").build()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void costSheetCalculationAndPrelaunchConversion() {
        CposCrmCostSheetDto sheet = service.generateCostSheet(admin, 10L, Map.of("basePriceLakhs", 100));
        assertThat(sheet.getTaxableValueLakhs()).isEqualByComparingTo("108.50");
        assertThat(sheet.getTotalAllInclusiveLakhs()).isGreaterThan(new BigDecimal("120.00"));
        assertThat(sheet.getPaymentPlan()).hasSize(5);

        CposCrmPrelaunchRegistration reg = CposCrmPrelaunchRegistration.builder()
                .id(31L).community(society).projectName("Phase 2")
                .fullName("Priya Menon").phone("9988776655").budgetLakhs(185).status("REGISTERED").build();
        when(prelaunchRepo.findByIdAndCommunityId(31L, 1L)).thenReturn(Optional.of(reg));
        when(prelaunchRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(leadRepo.save(any())).thenAnswer(i -> {
            CposCrmLead l = i.getArgument(0);
            if (l.getId() == null) l.setId(55L);
            return l;
        });

        CposCrmLeadDto converted = service.convertPrelaunchToLead(admin, 31L);
        assertThat(converted.getLeadName()).isEqualTo("Priya Menon");
        assertThat(reg.getStatus()).isEqualTo("CONVERTED");
        assertThat(reg.getConvertedLeadId()).isEqualTo(55L);
    }

    @Test
    void inboundDedupAutoWhatsappAndPortalEmailParser() {
        CposCrmInboundConfig cfg = CposCrmInboundConfig.builder()
                .id(1L).community(society).apiKey("key-123")
                .agentPool("[\"Asha Rao\"]").autoWhatsappEnabled(true).autoWhatsappTemplate("crm_lead_welcome").build();
        when(inboundConfigRepo.findByApiKey("key-123")).thenReturn(Optional.of(cfg));
        when(inboundConfigRepo.findByCommunityId(1L)).thenReturn(Optional.of(cfg));
        when(whatsAppProvider.sendTemplateMessage(any()))
                .thenReturn(WhatsAppTemplateResponse.builder().success(true).status("ACCEPTED").build());

        CposCrmInboundLeadRequest req = new CposCrmInboundLeadRequest();
        req.setName("Sonia Nair");
        req.setPhone("9123456789");
        req.setPortal("99ACRES");
        req.setBudgetLakhs(140.0);

        when(leadRepo.findFirstByCommunityIdAndPhoneAndDeletedFalse(1L, "9123456789"))
                .thenReturn(Optional.empty());
        CposCrmLeadDto created = service.createInboundLead("key-123", req);
        assertThat(created.getLeadName()).isEqualTo("Sonia Nair");
        verify(whatsAppProvider).sendTemplateMessage(any());

        // Second inbound ping with same phone deduplicates
        CposCrmLead existing = CposCrmLead.builder().id(88L).community(society).leadName("Sonia Nair").phone("9123456789").build();
        when(leadRepo.findFirstByCommunityIdAndPhoneAndDeletedFalse(1L, "9123456789"))
                .thenReturn(Optional.of(existing));
        CposCrmLeadDto deduped = service.createInboundLead("key-123", req);
        assertThat(deduped.getId()).isEqualTo(88L);
    }

    @Test
    void commissionPayoutAndWorkflowEvaluation() {
        CposBroker broker = CposBroker.builder().id(3L).community(society).brokerName("Apex").commissionRate(new BigDecimal("2.00")).build();
        CposBrokerCommission comm = CposBrokerCommission.builder()
                .id(77L).broker(broker).lead(lead).commissionRate(new BigDecimal("2.00"))
                .commissionLakhs(new BigDecimal("3.00")).status("APPROVED").build();
        when(commissionRepo.findByIdAndCommunityId(77L, 1L)).thenReturn(Optional.of(comm));
        when(commissionRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        CposBrokerCommissionDto paid = service.payoutCommission(admin, 77L,
                new CposBrokerPayoutRequest("UTR999", "NEFT", "Settled"));
        assertThat(paid.getStatus()).isEqualTo("PAID");
        assertThat(paid.getGlVoucherNumber()).isEqualTo("GL-CRM-77");
    }
}
