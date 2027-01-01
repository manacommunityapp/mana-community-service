package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.service.CfbosChartOfAccountsInitializer;
import com.manacommunity.api.cfbos.billing.dto.BillingRunRequest;
import com.manacommunity.api.cfbos.billing.engine.BillingEngine;
import com.manacommunity.api.cfbos.billing.entity.BillingCategory;
import com.manacommunity.api.cfbos.billing.entity.BillingRule;
import com.manacommunity.api.cfbos.billing.entity.BillingRun;
import com.manacommunity.api.cfbos.billing.entity.BillingSchedule;
import com.manacommunity.api.cfbos.billing.entity.ChargeHead;
import com.manacommunity.api.cfbos.billing.entity.ChargeType;
import com.manacommunity.api.cfbos.billing.enums.BillingScheduleFrequency;
import com.manacommunity.api.cfbos.charge.dto.ChargeCalculationResult;
import com.manacommunity.api.cfbos.charge.dto.PropertyContext;
import com.manacommunity.api.cfbos.charge.engine.ChargeCalculationEngine;
import com.manacommunity.api.cfbos.charge.enums.CalculationMethod;
import com.manacommunity.api.cfbos.invoice.engine.InvoiceEngine;
import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoice;
import com.manacommunity.api.cfbos.shared.sequence.service.DocumentSequenceService;
import com.manacommunity.api.cfbos.tax.controller.TaxController;
import com.manacommunity.api.cfbos.tax.dto.TaxConfigDto;
import com.manacommunity.api.cfbos.tax.engine.TaxEngine;
import com.manacommunity.api.cfbos.tax.entity.TaxConfig;
import com.manacommunity.api.cfbos.tax.repository.TaxConfigRepository;
import com.manacommunity.api.cfbos.tax.service.TaxConfigService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.office.CommunityBillingSettingsRepository;
import com.manacommunity.api.finance.service.CanonicalBillingHelper;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunitySettingsRepository;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Each society has its own GST settings, and its bills follow them. */
@Import({TaxController.class, TaxConfigService.class, TaxEngine.class, CanonicalBillingHelper.class, BillingEngine.class,
        InvoiceEngine.class, AccountingEngine.class, CfbosChartOfAccountsInitializer.class, DocumentSequenceService.class})
class GstSettingsSocietyScopeTest extends BaseRepositoryTest {

    private static final String GSTIN = "29ABCDE1234F1Z5";

    @Autowired private TestEntityManager em;
    @Autowired private TaxController controller;
    @Autowired private TaxConfigRepository configs;
    @Autowired private CommunityBillingSettingsRepository billingSettings;
    @Autowired private CanonicalBillingHelper helper;
    @Autowired private BillingEngine billing;
    @Autowired private InvoiceEngine invoicing;
    @Autowired private CfbosChartOfAccountsInitializer initializer;
    @Autowired private AccountRepository accounts;
    @MockitoBean private PermissionCheckService permissions;
    @MockitoBean private ChargeCalculationEngine charges;
    /** Its table is not part of the test database. */
    @MockitoBean private CommunitySettingsRepository settings;

    private Long first;
    private Long second;

    @BeforeEach
    void twoSocieties() {
        first = society();
        second = society();
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void oneSocietyNeitherSeesNorChangesTheOthersSettings() {
        save(first, GSTIN, true, "6.00");
        save(second, null, false, "9.00");

        assertThat(read(first).getCommunityGstin()).isEqualTo(GSTIN);
        assertThat(read(first).getIsGstRegistered()).isTrue();
        assertThat(read(first).getDefaultCgstRate()).isEqualByComparingTo("6.00");
        assertThat(read(second).getCommunityGstin()).isNull();
        assertThat(read(second).getIsGstRegistered()).isFalse();
        assertThat(read(second).getDefaultCgstRate()).isEqualByComparingTo("9.00");

        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");
        assertThatThrownBy(() -> controller.getGstConfig(admin, first)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.updateGstConfig(admin, first, new TaxConfigDto())).isInstanceOf(AccessDeniedException.class);
        assertThat(controller.getGstConfig(signIn(second, "ROLE_SUPER_ADMIN"), first).getBody().getCommunityGstin()).isEqualTo(GSTIN);
    }

    @Test
    void theSharedSettingsHoldUntilASocietySavesItsOwnAndAreNeverChanged() {
        Long shared = em.persistAndFlush(TaxConfig.builder().communityGstin("27ZZZZZ9999Z1Z9").communityStateCode("27")
                .isGstRegistered(true).defaultCgstRate(new BigDecimal("2.50")).build()).getId();

        TaxConfigDto before = read(first);
        assertThat(before.getIsGstRegistered()).isTrue();
        assertThat(before.getDefaultCgstRate()).isEqualByComparingTo("2.50");
        assertThat(before.getCommunityGstin()).as("somebody else's number").isNull();
        assertThat(before.getCommunityStateCode()).isNull();

        TaxConfigDto onlyTheRegistration = new TaxConfigDto();
        onlyTheRegistration.setIsGstRegistered(false);
        TaxConfigDto saved = controller.updateGstConfig(signIn(first, "ROLE_COMMUNITY_ADMIN"), null, onlyTheRegistration).getBody();

        assertThat(saved.getIsGstRegistered()).isFalse();
        assertThat(saved.getDefaultCgstRate()).as("left out, so unchanged").isEqualByComparingTo("2.50");
        assertThat(helper.isCommunityGstRegistered(first)).isFalse();
        assertThat(helper.isCommunityGstRegistered(second)).isTrue();
        em.flush();
        em.clear();
        assertThat(configs.findById(shared).orElseThrow().getIsGstRegistered()).isTrue();
        assertThat(configs.findById(shared).orElseThrow().getCommunityGstin()).isEqualTo("27ZZZZZ9999Z1Z9");
    }

    @Test
    void theBillingSettingsAndTheGstSettingsNeverDisagree() {
        save(first, " 29abcde1234f1z5 ", true, "9.00");
        assertThat(billingSettings.findById(first).orElseThrow().getGstin()).isEqualTo(GSTIN);
        assertThat(helper.isCommunityGstRegistered(first)).isTrue();

        // The office changes it on the billing settings page instead.
        var row = billingSettings.findById(first).orElseThrow();
        row.setGstRegistered(false);
        row.setGstin(null);
        billingSettings.saveAndFlush(row);

        assertThat(read(first).getIsGstRegistered()).isFalse();
        assertThat(read(first).getCommunityGstin()).isNull();
    }

    @Test
    void whatIsLeftOutOfASaveStaysAndAnEmptyValueClearsIt() {
        save(first, GSTIN, true, "9.00");
        UserPrincipal admin = signIn(first, "ROLE_COMMUNITY_ADMIN");
        TaxConfigDto onlyTheState = new TaxConfigDto();
        onlyTheState.setCommunityStateCode("29");

        TaxConfigDto saved = controller.updateGstConfig(admin, null, onlyTheState).getBody();
        assertThat(saved.getCommunityGstin()).isEqualTo(GSTIN);
        assertThat(saved.getIsGstRegistered()).isTrue();

        TaxConfigDto noNumber = new TaxConfigDto();
        noNumber.setCommunityGstin("");
        saved = controller.updateGstConfig(admin, null, noNumber).getBody();
        assertThat(saved.getCommunityGstin()).isNull();
        assertThat(saved.getCommunityStateCode()).isEqualTo("29");
    }

    @Test
    void aWrongNumberIsRefused() {
        assertThatThrownBy(() -> save(first, "29ABC", true, "9.00")).isInstanceOf(InvalidInputException.class);
        assertThat(configs.findByCommunityId(first)).isEmpty();
    }

    @Test
    void invoicesFollowTheirOwnSocietysSettings() {
        initializer.ensureInitialized(first);
        initializer.ensureInitialized(second);
        save(first, GSTIN, true, "6.00");
        save(second, null, false, "9.00");
        BigDecimal amount = new BigDecimal("9000.00");
        when(charges.calculate(any(), any(), any(), any())).thenReturn(ChargeCalculationResult.builder().amount(amount).build());
        ChargeHead head = em.persist(ChargeHead.builder().code("MAINT").name("Maintenance").build());
        ChargeType type = em.persist(ChargeType.builder().chargeHead(head).code("FLAT").name("Flat rate")
                .defaultHsnSacCode("9995").isTaxable(true).build());
        BillingCategory category = em.persist(BillingCategory.builder().code("MAINT").name("Maintenance").categoryType("REGULAR").build());
        BillingSchedule schedule = em.persist(BillingSchedule.builder().name("Monthly").frequency(BillingScheduleFrequency.MONTHLY).build());
        em.persistAndFlush(BillingRule.builder().billingCategory(category).billingSchedule(schedule).name("Flat rate").chargeType(type).calculationMethod(CalculationMethod.FIXED)
                .fixedAmount(amount).isTaxable(true).effectiveFrom(LocalDate.now().minusYears(1)).isActive(true).build());

        BillingRun runOfFirst = run(first);
        BillingRun runOfSecond = run(second);
        assertThat(runOfSecond.getId()).as("same month, another society").isNotEqualTo(runOfFirst.getId());
        assertThat(runOfFirst.getTotalTax()).as("at its own rate").isEqualByComparingTo("1080.00");

        CfbosInvoice registered = invoicing.generateInvoicesFromBillingRun(runOfFirst.getId()).get(0);
        CfbosInvoice unregistered = invoicing.generateInvoicesFromBillingRun(runOfSecond.getId()).get(0);

        assertThat(registered.getCommunityId()).isEqualTo(first);
        assertThat(registered.getIsGstInvoice()).isTrue();
        assertThat(registered.getTotalTax()).isEqualByComparingTo("1620.00");
        assertThat(unregistered.getCommunityId()).isEqualTo(second);
        assertThat(unregistered.getIsGstInvoice()).isFalse();
        assertThat(unregistered.getTotalAmount()).isEqualByComparingTo("9000.00");
        assertThat(accounts.findByCommunityIdAndCode(first, "1200").orElseThrow().getCurrentBalance()).isEqualByComparingTo("10620.00");
        assertThat(accounts.findByCommunityIdAndCode(second, "1200").orElseThrow().getCurrentBalance()).isEqualByComparingTo("9000.00");
    }

    private BillingRun run(Long society) {
        return billing.executeBillingRun(BillingRunRequest.builder().communityId(society)
                        .billingPeriodStart(LocalDate.now().withDayOfMonth(1)).billingPeriodEnd(LocalDate.now()).build(),
                List.of(PropertyContext.builder().propertyId(10L).residentId(100L).build()));
    }

    private TaxConfigDto read(Long society) {
        em.flush();
        em.clear();
        return controller.getGstConfig(signIn(society, "ROLE_COMMUNITY_ADMIN"), null).getBody();
    }

    private void save(Long society, String gstin, boolean registered, String cgst) {
        TaxConfigDto dto = new TaxConfigDto();
        dto.setCommunityGstin(gstin);
        dto.setIsGstRegistered(registered);
        dto.setDefaultCgstRate(new BigDecimal(cgst));
        dto.setDefaultSgstRate(new BigDecimal(cgst));
        controller.updateGstConfig(signIn(society, "ROLE_COMMUNITY_ADMIN"), null, dto);
    }

    private Long society() {
        Community community = TestDataBuilder.community();
        community.setId(null);
        community.setType("APARTMENT");
        community.setInviteCode(UUID.randomUUID().toString().substring(0, 8));
        return em.persistAndFlush(community).getId();
    }

    private static UserPrincipal signIn(Long society, String role) {
        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getId()).thenReturn(5L);
        when(principal.getUserId()).thenReturn(5L);
        when(principal.getCommunityId()).thenReturn(society);
        doReturn(List.of(new SimpleGrantedAuthority(role))).when(principal).getAuthorities();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, List.of()));
        return principal;
    }
}
