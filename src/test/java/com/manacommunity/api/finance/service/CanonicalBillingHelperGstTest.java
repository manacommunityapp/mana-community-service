package com.manacommunity.api.finance.service;

import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.billing.entity.BillingRun;
import com.manacommunity.api.cfbos.billing.entity.BillingRunLine;
import com.manacommunity.api.cfbos.billing.entity.ChargeType;
import com.manacommunity.api.cfbos.billing.repository.BillingRunRepository;
import com.manacommunity.api.cfbos.invoice.engine.InvoiceEngine;
import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoice;
import com.manacommunity.api.cfbos.invoice.repository.CfbosInvoiceRepository;
import com.manacommunity.api.cfbos.shared.sequence.service.DocumentSequenceService;
import com.manacommunity.api.cfbos.tax.dto.GstCalculationResult;
import com.manacommunity.api.cfbos.tax.engine.TaxEngine;
import com.manacommunity.api.cfbos.tax.entity.TaxConfig;
import com.manacommunity.api.cfbos.tax.repository.TdsSectionRepository;
import com.manacommunity.api.cfbos.tax.repository.TaxConfigRepository;
import com.manacommunity.api.controller.BillingController;
import com.manacommunity.api.finance.office.CommunityBillingSettings;
import com.manacommunity.api.finance.office.CommunityBillingSettingsRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.service.BillingService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CanonicalBillingHelperGstTest {

    private final FlatMembershipRepository flatMembershipRepository = mock(FlatMembershipRepository.class);
    private final CommunityBillingSettingsRepository billingSettingsRepository = mock(CommunityBillingSettingsRepository.class);
    private final TaxConfigRepository taxConfigRepository = mock(TaxConfigRepository.class);

    private CanonicalBillingHelper newHelper() {
        return new CanonicalBillingHelper(flatMembershipRepository, billingSettingsRepository, taxConfigRepository);
    }

    private static Community community(Long id, Boolean active) {
        Community c = new Community();
        c.setId(id);
        c.setName("Test Society");
        c.setActive(active);
        return c;
    }

    @Test
    @DisplayName("fails closed when community is null or has no explicit GST/turnover configuration")
    void failsClosedWithoutConfiguration() {
        CanonicalBillingHelper helper = newHelper();
        when(billingSettingsRepository.findById(10L)).thenReturn(Optional.empty());
        when(taxConfigRepository.forSociety(any())).thenReturn(Optional.empty());

        assertThat(helper.isCommunityGstRegistered((Community) null)).isFalse();
        assertThat(helper.isCommunityGstRegistered(community(10L, true))).isFalse();
        assertThat(helper.isCommunityGstRegistered(community(10L, false))).isFalse();
        assertThat(new CanonicalBillingHelper(flatMembershipRepository).isCommunityGstRegistered(community(10L, true)))
                .isFalse();
    }

    @Test
    @DisplayName("ignores Community.active soft-delete flag and uses explicit tax registration instead")
    void ignoresCommunityActiveFlag() {
        CanonicalBillingHelper helper = newHelper();

        when(billingSettingsRepository.findById(10L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder()
                        .communityId(10L)
                        .gstRegistered(true)
                        .gstin("29ABCDE1234F1Z5")
                        .build()));
        when(billingSettingsRepository.findById(20L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder()
                        .communityId(20L)
                        .gstRegistered(false)
                        .gstin("29ABCDE1234F1Z5")
                        .annualTurnover(new BigDecimal("1200000.00"))
                        .build()));

        assertThat(helper.isCommunityGstRegistered(community(10L, false))).isTrue();
        assertThat(helper.isCommunityGstRegistered(community(10L, null))).isTrue();
        assertThat(helper.isCommunityGstRegistered(community(20L, true))).isFalse();
    }

    @Test
    @DisplayName("handles explicit status, valid GSTIN inference, invalid GSTIN, and TaxConfig fallback")
    void handlesRegisteredUnregisteredAndFallback() {
        CanonicalBillingHelper helper = newHelper();

        // Registered explicitly without GSTIN entered yet
        when(billingSettingsRepository.findById(1L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder().communityId(1L).gstRegistered(true).build()));
        assertThat(helper.isCommunityGstRegistered(community(1L, true))).isTrue();

        // Legacy row with valid GSTIN and null gstRegistered flag
        when(billingSettingsRepository.findById(2L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder().communityId(2L).gstin("29abcde1234f1z5").build()));
        assertThat(helper.isCommunityGstRegistered(community(2L, true))).isTrue();

        // Malformed or blank GSTIN does not register community
        when(billingSettingsRepository.findById(3L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder().communityId(3L).gstin("BAD-GST").build()));
        assertThat(helper.isCommunityGstRegistered(community(3L, true))).isFalse();

        // Per-community unregistered setting overrides registered global TaxConfig fallback
        when(taxConfigRepository.forSociety(any())).thenReturn(Optional.of(
                TaxConfig.builder().id(1L).isGstRegistered(true).communityGstin("29AAAAA0000A1Z5").build()));
        when(billingSettingsRepository.findById(4L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder().communityId(4L).gstRegistered(false).build()));
        assertThat(helper.isCommunityGstRegistered(community(4L, true))).isFalse();

        // Community without per-society settings falls back to TaxConfig when present
        when(billingSettingsRepository.findById(5L)).thenReturn(Optional.empty());
        assertThat(helper.isCommunityGstRegistered(community(5L, true))).isTrue();
    }

    @Test
    @DisplayName("enforces statutory ₹20L turnover threshold and custom turnover thresholds")
    void handlesTurnoverThresholdRules() {
        CanonicalBillingHelper helper = newHelper();

        // Exactly at ₹20,00,000 threshold -> NOT triggered (requires > ₹20L)
        when(billingSettingsRepository.findById(11L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder()
                        .communityId(11L)
                        .annualTurnover(new BigDecimal("2000000.00"))
                        .build()));
        assertThat(helper.isCommunityGstRegistered(community(11L, true))).isFalse();

        // Above ₹20,00,000 -> registered even if gstRegistered flag was false
        when(billingSettingsRepository.findById(12L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder()
                        .communityId(12L)
                        .gstRegistered(false)
                        .annualTurnover(new BigDecimal("2000000.01"))
                        .build()));
        assertThat(helper.isCommunityGstRegistered(community(12L, true))).isTrue();

        // Custom ₹10L special-category state threshold
        when(billingSettingsRepository.findById(13L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder()
                        .communityId(13L)
                        .annualTurnover(new BigDecimal("1000000.00"))
                        .gstTurnoverThreshold(new BigDecimal("1000000.00"))
                        .build()));
        assertThat(helper.isCommunityGstRegistered(community(13L, true))).isFalse();

        when(billingSettingsRepository.findById(14L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder()
                        .communityId(14L)
                        .annualTurnover(new BigDecimal("1200000.00"))
                        .gstTurnoverThreshold(new BigDecimal("1000000.00"))
                        .build()));
        assertThat(helper.isCommunityGstRegistered(community(14L, true))).isTrue();
    }

    @Test
    @DisplayName("live bulk billing charges zero GST for active but unregistered society even above ₹7,500")
    void liveBulkBillingDoesNotChargeGstForActiveUnregisteredSociety() {
        Community comm = community(10L, true);
        AppUser admin = new AppUser();
        admin.setId(1L);
        admin.setFullName("Admin");
        admin.setEmail("admin@test.com");
        admin.setCommunity(comm);
        admin.setIsActive(true);

        AppUser largeFlatUser = new AppUser();
        largeFlatUser.setId(12L);
        largeFlatUser.setFullName("Large Flat");
        largeFlatUser.setEmail("large@test.com");
        largeFlatUser.setCommunity(comm);
        largeFlatUser.setFlatNo("A-901");
        largeFlatUser.setIsActive(true);

        when(flatMembershipRepository.findByUserIdWithFlatAndCommunity(12L)).thenReturn(List.of(
                FlatMembership.builder()
                        .user(largeFlatUser)
                        .flat(CommunityFlat.builder().id(102L).community(comm).udsSqft(new BigDecimal("1800.00"))
                                .verificationStatus("VERIFIED").build())
                        .isPrimaryResident(true)
                        .appAccessStatus("FULL_ACCESS")
                        .build()));
        when(billingSettingsRepository.findById(10L)).thenReturn(Optional.of(
                CommunityBillingSettings.builder()
                        .communityId(10L)
                        .gstRegistered(false)
                        .annualTurnover(new BigDecimal("1500000.00"))
                        .build()));

        CanonicalBillingHelper helper = newHelper();
        InvoiceRepository invoiceRepo = mock(InvoiceRepository.class);
        List<Invoice> saved = new ArrayList<>();
        when(invoiceRepo.countByCommunityId(10L)).thenReturn(0L);
        when(invoiceRepo.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice i = inv.getArgument(0);
            saved.add(i);
            return i;
        });

        LoggedInUserService loggedIn = mock(LoggedInUserService.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        CommunityRepository commRepo = mock(CommunityRepository.class);
        UserPrincipal principal = new UserPrincipal(1L, "admin@test.com", "",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), null, 10L);
        when(loggedIn.resolve(principal)).thenReturn(admin);
        when(commRepo.findById(10L)).thenReturn(Optional.of(comm));
        when(userRepo.findByCommunityIdAndIsActiveTrue(10L)).thenReturn(List.of(largeFlatUser));

        BillingController controller = new BillingController(
                invoiceRepo, mock(BillingService.class), loggedIn, userRepo, commRepo);
        ReflectionTestUtils.setField(controller, "canonicalBillingHelper", helper);

        // Even though 1800 * 5 = 9000 (> 7500 cliff) and community is active=true, unregistered society gets 0 GST
        controller.generateBulk(principal, new BillingController.BulkBillingRequest(
                new BigDecimal("5.00"), BigDecimal.ZERO, new BigDecimal("400.00"),
                BigDecimal.ZERO, true, 15, "2026-06"));

        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getTaxableAmount()).isEqualByComparingTo("9400.00");
        assertThat(saved.get(0).getCgst()).isEqualByComparingTo("0.00");
        assertThat(saved.get(0).getSgst()).isEqualByComparingTo("0.00");
        assertThat(saved.get(0).getTotalAmount()).isEqualByComparingTo("9400.00");
    }

    @Test
    @DisplayName("CFBOS InvoiceEngine respects explicit GST registration and does not force GST invoices")
    void invoiceEngineRespectsTaxConfigRegistration() {
        CfbosInvoiceRepository cfbosInvoiceRepo = mock(CfbosInvoiceRepository.class);
        BillingRunRepository runRepo = mock(BillingRunRepository.class);
        DocumentSequenceService seqService = mock(DocumentSequenceService.class);
        TaxEngine taxEngine = new TaxEngine(mock(TdsSectionRepository.class));
        AccountingEngine accountingEngine = mock(AccountingEngine.class);

        InvoiceEngine engine = new InvoiceEngine(cfbosInvoiceRepo, runRepo, seqService, taxEngine, accountingEngine);
        ReflectionTestUtils.setField(engine, "taxConfigRepository", taxConfigRepository);

        ChargeType ct = ChargeType.builder().id(1L).code("MAINT").name("Maintenance")
                .defaultHsnSacCode("9995").isTaxable(true).build();
        BillingRun run = BillingRun.builder()
                .id(1L)
                .runNumber("BR-2026-0099")
                .billingPeriodStart(LocalDate.of(2026, 6, 1))
                .billingPeriodEnd(LocalDate.of(2026, 6, 30))
                .build();
        run.setLines(List.of(BillingRunLine.builder()
                .id(10L)
                .billingRun(run)
                .propertyId(100L)
                .residentId(500L)
                .chargeType(ct)
                .description("Monthly Maintenance")
                .amount(new BigDecimal("9000.00"))
                .build()));

        when(runRepo.findById(1L)).thenReturn(Optional.of(run));
        when(seqService.nextNumber(any(), anyString())).thenReturn("INV-2026-000099");
        when(cfbosInvoiceRepo.save(any(CfbosInvoice.class))).thenAnswer(i -> i.getArgument(0));
        when(taxConfigRepository.forSociety(any())).thenReturn(Optional.of(
                TaxConfig.builder().id(1L).isGstRegistered(false).build()));

        List<CfbosInvoice> unregisteredInvoices = engine.generateInvoicesFromBillingRun(1L);
        assertThat(unregisteredInvoices).hasSize(1);
        assertThat(unregisteredInvoices.get(0).getIsGstInvoice()).isFalse();
        assertThat(unregisteredInvoices.get(0).getTotalTax()).isEqualByComparingTo("0.00");
        assertThat(unregisteredInvoices.get(0).getTotalAmount()).isEqualByComparingTo("9000.00");

        when(taxConfigRepository.forSociety(any())).thenReturn(Optional.of(
                TaxConfig.builder().id(1L).isGstRegistered(true).communityGstin("29ABCDE1234F1Z5").build()));
        run.setStatus(com.manacommunity.api.cfbos.billing.enums.BillingRunStatus.DRAFT);

        List<CfbosInvoice> registeredInvoices = engine.generateInvoicesFromBillingRun(1L);
        assertThat(registeredInvoices).hasSize(1);
        assertThat(registeredInvoices.get(0).getIsGstInvoice()).isTrue();
        assertThat(registeredInvoices.get(0).getTotalTax()).isEqualByComparingTo("1620.00");
        assertThat(registeredInvoices.get(0).getTotalAmount()).isEqualByComparingTo("10620.00");
    }
}
