package com.manacommunity.api.slice.expense;

import com.manacommunity.api.ManaCommunityServiceApplication;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.approval.repository.ApprovalRequestRepository;
import com.manacommunity.api.cfbos.approval.service.ApprovalWorkflowService;
import com.manacommunity.api.cfbos.shared.enums.ApprovalState;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.dto.ExpenseApprovalSteps;
import com.manacommunity.api.dto.ExpenseRequest;
import com.manacommunity.api.dto.ExpenseResponse;
import com.manacommunity.api.dto.RoleDetailsResponse;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.dto.FinanceBusinessExpenseDto;
import com.manacommunity.api.finance.service.FinanceBusinessExpenseService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.ExpenseRepository;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.BillingService;
import com.manacommunity.api.service.ExpenseApprovalStepsService;
import com.manacommunity.api.service.ExpenseService;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.storage.FileStorageService;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Both kinds of society expense from setup to the last approval, on a real database. Approving one adds it to the
 * books or bills every flat, so it happens once, and only after the last step.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = ManaCommunityServiceApplication.class)
@Import({ExpenseService.class, ExpenseApprovalStepsService.class, ApprovalWorkflowService.class, FinanceBusinessExpenseService.class})
@RecordApplicationEvents
class ExpenseApprovalStepsTest {

    @Autowired private ExpenseService expenses;
    @Autowired private ExpenseApprovalStepsService setup;
    @Autowired private ApprovalWorkflowService approvals;
    @Autowired private ExpenseRepository expenseRepository;
    @Autowired private ApprovalRequestRepository requests;
    @Autowired private TestEntityManager em;
    @Autowired private FinanceBusinessExpenseService business;
    @Autowired private ApplicationEvents events;
    @MockBean private BillingService billing;
    @MockBean private FileStorageService files;
    @MockBean private RolePermissionService rolePermissions;
    @MockBean private AuditService audit;

    private long nextPhone = 9_000_000_000L;
    private Community society;
    private AppUser admin;
    private AppUser treasurer;
    private AppUser secretary;

    @BeforeEach
    void setUp() {
        society = society("EXPA");
        admin = person("admin", "COMMUNITY_ADMIN", society);
        treasurer = person("treasurer", "TREASURER", society);
        secretary = person("secretary", "SECRETARY", society);
        when(rolePermissions.getRoleDetails(any())).thenReturn(List.of(
                role("TREASURER", "View Admin"), role("SECRETARY", "View Admin"), role("EMPTY", "View Admin"), role("GUARD", "View Gate")));
    }

    private Community society(String code) {
        Community community = TestDataBuilder.community(null, code);
        community.setName(code);
        return em.persist(community);
    }

    private AppUser person(String name, String role, Community community) {
        AppUser user = TestDataBuilder.appUser(null, name + community.getName() + "@test.com", role);
        user.setCommunity(community);
        user.setPhone(String.valueOf(nextPhone++));
        return em.persist(user);
    }

    private static RoleDetailsResponse role(String name, String permission) {
        return RoleDetailsResponse.builder().name(name).permissions(List.of(permission)).build();
    }

    private void steps(String below, String... roles) {
        setup.change(new ExpenseApprovalSteps.Change(List.of(roles), below == null ? null : new BigDecimal(below)), admin);
    }

    private static ExpenseRequest request(String amount) {
        return new ExpenseRequest("Lift repair", new BigDecimal(amount), "MAINTENANCE", null);
    }

    private ExpenseResponse record(String amount, AppUser by) {
        return expenses.create(request(amount), null, by);
    }

    /** As the next request would find it. */
    private String savedStatus(Long id) {
        em.flush();
        em.clear();
        return expenseRepository.findById(id).orElseThrow().getStatus();
    }

    @Test
    void withoutStepsOneApprovalIsEnoughAndBillsOnce() {
        ExpenseResponse expense = record("5000", admin);
        assertThat(expense.approval()).isNull();
        assertThat(expense.mayDecide()).isTrue();

        assertThat(expenses.approve(expense.id(), admin).status()).isEqualTo("APPROVED");
        assertThatThrownBy(() -> expenses.approve(expense.id(), treasurer)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> expenses.reject(expense.id(), null, treasurer)).isInstanceOf(IllegalStateException.class);

        assertThat(savedStatus(expense.id())).isEqualTo("APPROVED");
        verify(billing, times(1)).batchGenerateInvoices(expense.id());
    }

    @Test
    void aRejectedExpenseCannotBeApprovedAfterwards() {
        ExpenseResponse expense = record("5000", admin);
        expenses.reject(expense.id(), null, admin);
        assertThatThrownBy(() -> expenses.approve(expense.id(), admin)).isInstanceOf(IllegalStateException.class);
        verify(billing, never()).batchGenerateInvoices(any());
    }

    @Test
    void residentsAreBilledOnlyAfterTheLastStep() {
        steps(null, "TREASURER", "SECRETARY");
        ExpenseResponse expense = record("5000", admin);
        assertThat(expense.approval().waitingForRole()).isEqualTo("TREASURER");
        assertThat(expense.approval().totalSteps()).isEqualTo(2);
        assertThat(expense.mayDecide()).isFalse();
        assertThat(expenses.get(expense.id(), treasurer).mayDecide()).isTrue();
        assertThat(expenses.get(expense.id(), secretary).mayDecide()).isFalse();

        assertThatThrownBy(() -> expenses.approve(expense.id(), secretary)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> expenses.approve(expense.id(), admin)).isInstanceOf(AccessDeniedException.class);

        ExpenseResponse half = expenses.approve(expense.id(), treasurer);
        assertThat(half.status()).isEqualTo("PENDING");
        assertThat(half.approval().waitingForRole()).isEqualTo("SECRETARY");
        verify(billing, never()).batchGenerateInvoices(any());

        assertThat(expenses.approve(expense.id(), secretary).status()).isEqualTo("APPROVED");
        assertThatThrownBy(() -> expenses.approve(expense.id(), secretary)).isInstanceOf(CfbosException.class);
        assertThat(savedStatus(expense.id())).isEqualTo("APPROVED");
        verify(billing, times(1)).batchGenerateInvoices(expense.id());
    }

    @Test
    void nobodyApprovesAnExpenseTheyRecorded() {
        steps(null, "TREASURER");
        ExpenseResponse expense = record("5000", treasurer);
        assertThat(expense.mayDecide()).isFalse();
        assertThatThrownBy(() -> expenses.approve(expense.id(), treasurer)).isInstanceOf(AccessDeniedException.class);
        assertThat(savedStatus(expense.id())).isEqualTo("PENDING");
    }

    @Test
    void aRejectionGivesItsReasonAndShowsIt() {
        steps(null, "TREASURER");
        ExpenseResponse expense = record("5000", admin);
        assertThatThrownBy(() -> expenses.reject(expense.id(), " ", treasurer)).isInstanceOf(CfbosException.class);

        expenses.reject(expense.id(), "No bill attached", treasurer);

        assertThat(savedStatus(expense.id())).isEqualTo("REJECTED");
        assertThat(expenses.list(admin, null, 0, 20).content()).singleElement()
                .satisfies(e -> assertThat(e.approval().rejectionReason()).isEqualTo("No bill attached"));
        verify(billing, never()).batchGenerateInvoices(any());
    }

    @Test
    void anExpenseUnderTheAmountIsApprovedAtOnce() {
        steps("1000", "TREASURER");
        assertThat(record("999.99", admin).status()).isEqualTo("APPROVED");
        assertThat(record("1000", admin).status()).isEqualTo("PENDING");
        verify(billing, times(1)).batchGenerateInvoices(any());
    }

    @Test
    void changingTheStepsLeavesWaitingExpensesOnTheirOwn() {
        ExpenseResponse before = record("5000", admin);
        steps(null, "TREASURER");
        ExpenseResponse waiting = record("5000", admin);
        steps(null, "SECRETARY");
        ExpenseResponse after = record("5000", admin);

        assertThat(expenses.get(before.id(), admin).approval()).isNull();
        assertThat(expenses.get(waiting.id(), admin).approval().waitingForRole()).isEqualTo("TREASURER");
        assertThat(after.approval().waitingForRole()).isEqualTo("SECRETARY");
        assertThat(expenses.approve(waiting.id(), treasurer).status()).isEqualTo("APPROVED");

        steps(null);
        assertThat(setup.get(admin).steps()).isEmpty();
        assertThat(record("5000", admin).approval()).isNull();
    }

    @Test
    void onlyTheRecorderChangesAWaitingExpenseAndItStartsAgain() {
        steps(null, "TREASURER", "SECRETARY");
        ExpenseResponse expense = record("5000", admin);
        Long firstRequest = expenseRepository.findById(expense.id()).orElseThrow().getApprovalRequestId();
        expenses.approve(expense.id(), treasurer);

        assertThatThrownBy(() -> expenses.update(expense.id(), request("9000"), null, secretary)).isInstanceOf(CfbosException.class);
        ExpenseResponse changed = expenses.update(expense.id(), request("9000"), null, admin);

        assertThat(changed.approval().waitingForRole()).isEqualTo("TREASURER");
        assertThat(requests.findById(firstRequest).orElseThrow().getStatus()).isEqualTo(ApprovalState.CANCELLED);
        assertThat(approvals.getPendingRequests(treasurer)).singleElement()
                .satisfies(r -> assertThat(r.getAmount()).isEqualByComparingTo("9000"));
    }

    @Test
    void deletingAWaitingExpenseEndsItsRequest() {
        steps(null, "TREASURER");
        ExpenseResponse expense = record("5000", admin);
        expenses.delete(expense.id(), society.getId());
        assertThat(approvals.getPendingRequests(treasurer)).isEmpty();
    }

    @Test
    void theStepsAlsoCoverTheAccountingModulesExpenses() {
        steps(null, "TREASURER");
        assertThat(approvals.activeWorkflow("EXPENSE", society.getId())).get()
                .satisfies(workflow -> assertThat(workflow.getSteps()).extracting("approverRole").containsExactly("TREASURER"));
    }

    @Test
    void eachSocietyHasItsOwnSteps() {
        Community other = society("EXPB");
        AppUser otherAdmin = person("admin", "COMMUNITY_ADMIN", other);
        AppUser otherTreasurer = person("treasurer", "TREASURER", other);
        steps(null, "TREASURER");
        ExpenseResponse ours = record("5000", admin);

        assertThat(setup.get(otherAdmin).steps()).isEmpty();
        assertThat(record("5000", otherAdmin).approval()).isNull();
        assertThatThrownBy(() -> expenses.approve(ours.id(), otherTreasurer)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void theSetupOffersOnlyRolesThatCanOpenThePageAndNeedsPeopleInThem() {
        ExpenseApprovalSteps options = setup.get(admin);
        assertThat(options.mayChange()).isTrue();
        assertThat(setup.get(treasurer).mayChange()).isFalse();
        assertThat(options.roles()).extracting(ExpenseApprovalSteps.ApproverRole::role)
                .containsExactly("COMMUNITY_ADMIN", "EMPTY", "SECRETARY", "TREASURER");
        assertThat(options.roles()).filteredOn(r -> r.role().equals("TREASURER")).singleElement()
                .satisfies(r -> assertThat(r.people()).isEqualTo(1));

        assertThatThrownBy(() -> steps(null, "GUARD")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> steps(null, "SUPER_ADMIN")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> steps(null, "EMPTY")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> steps(null, "TREASURER", "TREASURER")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> steps("0", "TREASURER")).isInstanceOf(InvalidInputException.class);
        assertThat(setup.get(admin).steps()).isEmpty();
    }

    // ── Business expenses: the ones on the Finance > Expenses page ──

    private static FinanceBusinessExpenseDto bill(String status, String total) {
        return FinanceBusinessExpenseDto.builder().status(status).vendorName("Lift company").grandTotal(new BigDecimal(total)).build();
    }

    private FinanceBusinessExpenseDto recordBill(String status, String total, AppUser by) {
        return business.create(bill(status, total), society.getId(), by);
    }

    private FinanceBusinessExpenseDto decide(Long id, ApprovalState decision, String reason, AppUser by) {
        return business.decide(id, decision, reason, by.getCommunity().getId(), by);
    }

    /** What reached the books for an expense. */
    private List<PostingType> booked(Long id) {
        return events.stream(FinancialPostingEvent.class).map(FinancialPostingEvent::command)
                .filter(posting -> id.equals(posting.getSourceDocumentId())).map(FinancialPostingCommand::getPostingType).toList();
    }

    @Test
    void withoutStepsABusinessExpenseIsBookedAtOnce() {
        FinanceBusinessExpenseDto expense = recordBill("Paid", "5000", admin);
        assertThat(expense.getStatus()).isEqualTo("Paid");
        assertThat(expense.getApproval()).isNull();
        assertThat(booked(expense.getId())).containsExactly(PostingType.EXPENSE_INCURRED, PostingType.EXPENSE_PAID);
        assertThatThrownBy(() -> decide(expense.getId(), ApprovalState.APPROVED, null, treasurer)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void aBusinessExpenseIsBookedOnlyAfterTheLastStep() {
        steps(null, "TREASURER", "SECRETARY");
        Long id = recordBill("Paid", "5000", admin).getId();
        em.flush();
        em.clear();
        FinanceBusinessExpenseDto waiting = business.getAll(null, society.getId(), treasurer).get(0);
        assertThat(waiting.getStatus()).isEqualTo("Pending approval");
        assertThat(waiting.getApproval().waitingForRole()).isEqualTo("TREASURER");
        assertThat(waiting.getApproval().mayDecide()).isTrue();

        assertThatThrownBy(() -> decide(id, ApprovalState.APPROVED, null, admin)).isInstanceOf(AccessDeniedException.class);
        assertThat(decide(id, ApprovalState.APPROVED, null, treasurer).getApproval().waitingForRole()).isEqualTo("SECRETARY");
        assertThat(booked(id)).isEmpty();

        FinanceBusinessExpenseDto approved = decide(id, ApprovalState.APPROVED, null, secretary);
        assertThat(approved.getStatus()).isEqualTo("Paid");
        assertThat(approved.getApproval()).isNull();
        assertThatThrownBy(() -> decide(id, ApprovalState.APPROVED, null, secretary)).isInstanceOf(InvalidInputException.class);
        assertThat(booked(id)).containsExactly(PostingType.EXPENSE_INCURRED, PostingType.EXPENSE_PAID);
    }

    @Test
    void aSmallBusinessExpenseIsBookedAtOnceButCannotGrowAfterwards() {
        steps("1000", "TREASURER");
        FinanceBusinessExpenseDto small = recordBill("Unpaid", "999", admin);
        assertThat(small.getStatus()).isEqualTo("Unpaid");
        assertThat(booked(small.getId())).containsExactly(PostingType.EXPENSE_INCURRED);

        assertThatThrownBy(() -> business.update(small.getId(), bill("Unpaid", "90000"), society.getId(), admin))
                .isInstanceOf(InvalidInputException.class);
        assertThat(business.update(small.getId(), bill("Paid", "999.00"), society.getId(), admin).getStatus()).isEqualTo("Paid");
    }

    @Test
    void aRefusedBusinessExpenseStaysOutOfTheBooksUntilItsRecorderCorrectsIt() {
        steps(null, "TREASURER");
        Long id = recordBill("Unpaid", "5000", admin).getId();
        FinanceBusinessExpenseDto refused = decide(id, ApprovalState.REJECTED, "Wrong amount", treasurer);
        assertThat(refused.getStatus()).isEqualTo("Rejected");
        assertThat(refused.getApproval().rejectionReason()).isEqualTo("Wrong amount");
        assertThat(booked(id)).isEmpty();

        assertThatThrownBy(() -> business.update(id, bill("Unpaid", "4000"), society.getId(), secretary)).isInstanceOf(CfbosException.class);
        // The page sends back the status it was given.
        FinanceBusinessExpenseDto again = business.update(id, bill("Rejected", "4000"), society.getId(), admin);
        assertThat(again.getStatus()).isEqualTo("Pending approval");
        assertThat(decide(id, ApprovalState.APPROVED, null, treasurer).getStatus()).isEqualTo("Unpaid");
        assertThat(booked(id)).containsExactly(PostingType.EXPENSE_INCURRED);
    }

    @Test
    void anotherSocietyCannotDecideABusinessExpense() {
        AppUser otherTreasurer = person("treasurer", "TREASURER", society("EXPC"));
        steps(null, "TREASURER");
        Long id = recordBill("Unpaid", "5000", admin).getId();
        assertThatThrownBy(() -> decide(id, ApprovalState.APPROVED, null, otherTreasurer)).isInstanceOf(ResourceNotFoundException.class);
        business.delete(id, society.getId());
        assertThat(approvals.getPendingRequests(treasurer)).isEmpty();
    }
}
