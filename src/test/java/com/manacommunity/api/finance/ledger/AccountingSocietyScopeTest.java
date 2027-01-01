package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.controller.AccountingController;
import com.manacommunity.api.cfbos.accounting.dto.AccountDto;
import com.manacommunity.api.cfbos.accounting.dto.AccountTreeNodeDto;
import com.manacommunity.api.cfbos.accounting.dto.FiscalYearDto;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryDto;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.accounting.service.CfbosChartOfAccountsInitializer;
import com.manacommunity.api.cfbos.accounting.service.ChartOfAccountsService;
import com.manacommunity.api.cfbos.accounting.service.FinancialReportService;
import com.manacommunity.api.cfbos.accounting.service.FiscalYearService;
import com.manacommunity.api.cfbos.accounting.service.JournalEntryService;
import com.manacommunity.api.cfbos.accounting.service.TrialBalanceService;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import com.manacommunity.api.cfbos.shared.sequence.service.DocumentSequenceService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunitySettingsRepository;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.security.UserPrincipal;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Two societies keep books side by side; an administrator of one never reaches the other's. */
@Import({AccountingController.class, AccountingEngine.class, CfbosChartOfAccountsInitializer.class,
        ChartOfAccountsService.class, JournalEntryService.class, FiscalYearService.class, TrialBalanceService.class,
        FinancialReportService.class, DocumentSequenceService.class})
class AccountingSocietyScopeTest extends BaseRepositoryTest {

    private static final LocalDate TODAY = LocalDate.now();

    @Autowired private TestEntityManager em;
    @Autowired private AccountingController controller;
    @Autowired private AccountingEngine engine;
    @Autowired private CfbosChartOfAccountsInitializer initializer;
    @Autowired private AccountRepository accounts;
    @Autowired private FiscalYearRepository years;
    @MockitoBean private PermissionCheckService permissions;
    /** Its table is not part of the test database. */
    @MockitoBean private CommunitySettingsRepository settings;

    private Long first;
    private Long second;
    private JournalEntry entryOfFirst;
    private JournalEntry entryOfSecond;

    @BeforeEach
    void twoSocietiesWithOnePostingEach() {
        first = society();
        second = society();
        entryOfFirst = engine.createAndPostJournalEntry(entry(first, "5000", "2000", "10.00"));
        entryOfSecond = engine.createAndPostJournalEntry(entry(second, "5000", "2000", "75.00"));
        em.flush();
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void entriesOfAnotherSocietyAreNeitherListedNorRead() {
        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");

        List<JournalEntryDto> listed = controller.listJournalEntries(admin, null, TODAY.minusDays(1), TODAY.plusDays(1),
                PageRequest.of(0, 20)).getBody().getContent();
        assertThat(listed).extracting(JournalEntryDto::getId).containsExactly(entryOfSecond.getId());
        assertThat(controller.getJournalEntry(admin, entryOfSecond.getId()).getBody().getTotalDebit()).isEqualByComparingTo("75.00");

        assertNotFound(() -> controller.getJournalEntry(admin, entryOfFirst.getId()));
        assertThatThrownBy(() -> controller.listJournalEntries(admin, first, TODAY, TODAY, PageRequest.of(0, 20)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void anotherSocietysEntryCannotBeReversed() {
        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");

        assertNotFound(() -> controller.reverseJournalEntry(admin, entryOfFirst.getId(), "Mistake"));

        assertThat(balance(first, "5000")).isEqualByComparingTo("10.00");
        controller.reverseJournalEntry(admin, entryOfSecond.getId(), "Mistake");
        assertThat(balance(second, "5000")).isEqualByComparingTo("0.00");
        assertThat(balance(first, "5000")).isEqualByComparingTo("10.00");
    }

    @Test
    void theChartOfAccountsIsTheSocietysOwn() {
        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");
        Account theirs = accounts.findByCommunityIdAndCode(first, "5000").orElseThrow();
        Account mine = accounts.findByCommunityIdAndCode(second, "5000").orElseThrow();

        assertThat(controller.getAccountTree(admin, null).getBody()).extracting(AccountTreeNodeDto::getId)
                .contains(mine.getId()).doesNotContain(theirs.getId());
        assertThat(controller.getAccount(admin, mine.getId()).getBody().getCurrentBalance()).isEqualByComparingTo("75.00");
        assertNotFound(() -> controller.getAccount(admin, theirs.getId()));
    }

    @Test
    void aNewAccountBelongsToTheSocietyThatAddsIt() {
        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");
        Account mine = accounts.findByCommunityIdAndCode(second, "5000").orElseThrow();
        Account theirs = accounts.findByCommunityIdAndCode(first, "5000").orElseThrow();

        AccountDto added = controller.createAccount(admin, null, account("5050", mine.getId())).getBody();

        assertThat(accounts.findById(added.getId()).orElseThrow().getCommunityId()).isEqualTo(second);
        assertThat(controller.getAccountTree(admin, null).getBody())
                .filteredOn(node -> node.getCode().equals("5000")).singleElement()
                .satisfies(node -> assertThat(node.getChildren()).extracting(AccountTreeNodeDto::getCode).containsExactly("5050"));
        assertNotFound(() -> controller.createAccount(admin, null, account("5060", theirs.getId())));
        assertThatThrownBy(() -> controller.createAccount(admin, null, account("5050", mine.getId())))
                .isInstanceOf(CfbosException.class).hasMessageContaining("already");
    }

    @Test
    void yearsAndReportsOfAnotherSocietyAreNotFound() {
        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");
        Long theirs = yearOf(first).getId();
        Long mine = yearOf(second).getId();

        assertThat(controller.getFiscalYears(admin, null).getBody()).extracting(FiscalYearDto::getId).containsExactly(mine);
        assertThat(controller.getTrialBalance(admin, mine).getBody().getTotalDebit()).isEqualByComparingTo("75.00");
        assertThat(controller.getProfitAndLoss(admin, mine).getBody().getTotalExpense()).isEqualByComparingTo("75.00");

        assertNotFound(() -> controller.getTrialBalance(admin, theirs));
        assertNotFound(() -> controller.getProfitAndLoss(admin, theirs));
        assertNotFound(() -> controller.getBalanceSheet(admin, theirs));
        assertNotFound(() -> controller.getCashBook(admin, theirs, null, null));
        assertNotFound(() -> controller.getBankBook(admin, theirs, null, null));
    }

    @Test
    void closingAYearIsForItsOwnSocietyAndTheNextYearStaysWithIt() {
        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");
        Long theirs = yearOf(first).getId();

        assertNotFound(() -> controller.closeFiscalYear(admin, theirs));
        assertThat(yearOf(first).getStatus()).isEqualTo("OPEN");

        Map<String, Object> closed = controller.closeFiscalYear(admin, yearOf(second).getId()).getBody();
        FiscalYear next = years.findById((Long) closed.get("nextFiscalYearId")).orElseThrow();
        assertThat(next.getCommunityId()).isEqualTo(second);
        assertThat(yearOf(second).getId()).isEqualTo(next.getId());
        assertThat(yearOf(first).getId()).isEqualTo(theirs);
    }

    @Test
    void aNewCurrentYearTakesOverFromTheOldOneOfThatSocietyOnly() {
        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");
        Long theirs = yearOf(first).getId();

        FiscalYearDto added = controller.createFiscalYear(admin, null, FiscalYearDto.builder().name("Next")
                .startDate(TODAY.plusYears(1)).endDate(TODAY.plusYears(2).minusDays(1)).isCurrent(true).build()).getBody();

        assertThat(yearOf(second).getId()).isEqualTo(added.getId());
        assertThat(yearOf(first).getId()).isEqualTo(theirs);
    }

    @Test
    void aPostingNeverLandsInAnotherSocietysAccount() {
        accounts.save(Account.builder().communityId(first).code("5999").name("Only theirs").accountType(AccountType.EXPENSE)
                .accountGroup(accounts.findByCommunityIdAndCode(first, "5000").orElseThrow().getAccountGroup()).build());
        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");

        assertThatThrownBy(() -> controller.createJournalEntry(admin, entry(null, "5999", "2000", "40.00")))
                .isInstanceOf(CfbosResourceNotFoundException.class).hasMessageContaining("5999");

        assertThat(balance(first, "5999")).isEqualByComparingTo("0.00");
    }

    @Test
    void anEntryTypedByHandCannotStandInForAnotherDocument() {
        UserPrincipal admin = signIn(second, "ROLE_COMMUNITY_ADMIN");
        JournalEntryRequest typed = entry(null, "5000", "2000", "1.00");
        typed.setSourceModule(SourceModule.EXPENSE);
        typed.setSourceDocumentType("EXPENSE");
        typed.setSourceDocumentId(900L);
        controller.createJournalEntry(admin, typed);

        JournalEntryRequest expense = entry(first, "5000", "2000", "20.00");
        expense.setSourceModule(SourceModule.EXPENSE);
        expense.setSourceDocumentType("EXPENSE");
        expense.setSourceDocumentId(900L);

        assertThat(engine.createAndPostJournalEntry(expense).getTotalDebit()).isEqualByComparingTo("20.00");
        assertThat(balance(first, "5000")).isEqualByComparingTo("30.00");
    }

    @Test
    void aPlatformAdministratorChoosesTheSociety() {
        UserPrincipal platform = signIn(second, "ROLE_SUPER_ADMIN");

        assertThat(controller.listJournalEntries(platform, first, TODAY, TODAY, PageRequest.of(0, 20)).getBody().getContent())
                .extracting(JournalEntryDto::getId).containsExactly(entryOfFirst.getId());
        assertThat(controller.getTrialBalance(platform, yearOf(first).getId()).getBody().getTotalDebit()).isEqualByComparingTo("10.00");
    }

    private static void assertNotFound(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(CfbosResourceNotFoundException.class);
    }

    private Long society() {
        Community community = TestDataBuilder.community();
        community.setId(null);
        community.setType("APARTMENT");
        community.setInviteCode(UUID.randomUUID().toString().substring(0, 8));
        Long id = em.persistAndFlush(community).getId();
        initializer.ensureInitialized(id);
        return id;
    }

    private FiscalYear yearOf(Long society) {
        return years.findByIsCurrentTrueAndCommunityId(society).orElseThrow();
    }

    private BigDecimal balance(Long society, String code) {
        return accounts.findByCommunityIdAndCode(society, code).orElseThrow().getCurrentBalance();
    }

    private static AccountDto account(String code, Long parent) {
        return AccountDto.builder().code(code).name("Account " + code).accountType(AccountType.EXPENSE).parentAccountId(parent).build();
    }

    private static JournalEntryRequest entry(Long society, String debit, String credit, String amount) {
        return JournalEntryRequest.builder().communityId(society).entryDate(TODAY).narration("Test").sourceModule(SourceModule.MANUAL)
                .lines(List.of(
                        JournalEntryRequest.LineRequest.builder().accountCode(debit).debitAmount(new BigDecimal(amount)).build(),
                        JournalEntryRequest.LineRequest.builder().accountCode(credit).creditAmount(new BigDecimal(amount)).build()))
                .build();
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
