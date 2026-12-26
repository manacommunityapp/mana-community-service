package com.manacommunity.api.hrm.service;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.enums.HrOrganizationType;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class HrPayrollApprovalTest {

    private final HrPayrollRunRepository runRepo = mock(HrPayrollRunRepository.class);
    private final HrPayslipRepository slipRepo = mock(HrPayslipRepository.class);
    private final HrOrganizationRepository orgRepo = mock(HrOrganizationRepository.class);
    private final HrEmployeeRoleRepository roleRepo = mock(HrEmployeeRoleRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final JournalEntryRepository journalRepo = mock(JournalEntryRepository.class);
    private HrPayrollService payroll;
    private HrPayrollRun run;

    private final HrOrganization society = HrOrganization.builder().id(10L).communityId(5L)
            .organizationType(HrOrganizationType.APARTMENT_ASSOCIATION).organizationName("Green Meadows RWA").build();
    private final HrEmployee hrAdmin = HrEmployee.builder().id(1L).manaUserId(101L).organization(society).build();
    private final HrEmployee hrManager = HrEmployee.builder().id(2L).manaUserId(102L).organization(society).build();

    private static HrEmployeeRole role(HrEmployee e, HrmRole r) {
        return HrEmployeeRole.builder().organizationId(10L).employee(e).role(r).isActive(true).build();
    }

    @BeforeEach
    void setUp() {
        payroll = new HrPayrollService(runRepo, slipRepo, mock(HrSalaryStructureRepository.class),
                mock(HrSalaryComponentRepository.class), mock(HrEmployeeRepository.class), mock(HrAttendanceRepository.class));
        ReflectionTestUtils.setField(payroll, "organizationRepository", orgRepo);
        ReflectionTestUtils.setField(payroll, "roleRepository", roleRepo);
        ReflectionTestUtils.setField(payroll, "eventPublisher", events);
        ReflectionTestUtils.setField(payroll, "journalEntryRepository", journalRepo);

        run = HrPayrollRun.builder().id(55L).organizationId(10L).payrollMonth(12).payrollYear(2026)
                .status("PROCESSED").processedBy(1L).build();
        when(runRepo.findById(55L)).thenReturn(Optional.of(run));
        when(runRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(orgRepo.findById(10L)).thenReturn(Optional.of(society));
        when(slipRepo.findByPayrollRunId(55L)).thenReturn(List.of(
                HrPayslip.builder().grossSalary(bd("20000")).pfEmployee(bd("1800")).pfEmployer(bd("1800"))
                        .esiEmployee(bd("150")).esiEmployer(bd("650")).professionalTax(bd("200")).tds(BigDecimal.ZERO)
                        .netSalary(bd("19050")).reimbursementsPaid(bd("1200")).build(),
                HrPayslip.builder().grossSalary(bd("17000")).pfEmployee(bd("1440")).pfEmployer(bd("1440"))
                        .esiEmployee(bd("15")).esiEmployer(bd("65")).professionalTax(bd("200")).tds(bd("1000"))
                        .netSalary(bd("14345")).reimbursementsPaid(BigDecimal.ZERO).build()));
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    private FinancialPostingCommand lastPosting() {
        ArgumentCaptor<Object> cap = ArgumentCaptor.forClass(Object.class);
        verify(events, atLeastOnce()).publishEvent(cap.capture());
        return cap.getAllValues().stream().filter(FinancialPostingEvent.class::isInstance)
                .map(e -> ((FinancialPostingEvent) e).command()).reduce((a, b) -> b).orElseThrow();
    }

    @Test
    @DisplayName("The person who processed a run can't approve it when another HR approver exists")
    void makerCheckerEnforced() {
        when(roleRepo.findByOrganizationIdAndIsActiveTrue(10L))
                .thenReturn(List.of(role(hrAdmin, HrmRole.HR_ADMIN), role(hrManager, HrmRole.HR_MANAGER)));
        assertThatThrownBy(() -> payroll.approvePayroll(10L, 55L, 1L))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("another HR admin or HR manager");
        assertThat(run.getStatus()).isEqualTo("PROCESSED");
        verifyNoInteractions(events);

        payroll.approvePayroll(10L, 55L, 2L);
        assertThat(run.getStatus()).isEqualTo("APPROVED");
        assertThat(run.getSelfApproved()).isFalse();
    }

    @Test
    @DisplayName("A one-person HR team may approve its own run, and the run records it")
    void soleApproverAllowedButRecorded() {
        when(roleRepo.findByOrganizationIdAndIsActiveTrue(10L))
                .thenReturn(List.of(role(hrAdmin, HrmRole.HR_ADMIN), role(hrManager, HrmRole.MANAGER)));
        payroll.approvePayroll(10L, 55L, 1L);
        assertThat(run.getStatus()).isEqualTo("APPROVED");
        assertThat(run.getSelfApproved()).isTrue();
    }

    @Test
    @DisplayName("Another HR approver who has left does not count as a second person")
    void approverWhoLeftDoesNotCount() {
        hrManager.setEmploymentStatus(EmploymentStatus.RESIGNED);
        when(roleRepo.findByOrganizationIdAndIsActiveTrue(10L))
                .thenReturn(List.of(role(hrAdmin, HrmRole.HR_ADMIN), role(hrManager, HrmRole.HR_MANAGER)));
        payroll.approvePayroll(10L, 55L, 1L);
        assertThat(run.getStatus()).isEqualTo("APPROVED");
        assertThat(run.getSelfApproved()).isTrue();
    }

    @Test
    @DisplayName("Approval accrues the society's own payroll; publishing posts the payment")
    void postsAccrualAndPayment() {
        when(roleRepo.findByOrganizationIdAndIsActiveTrue(10L)).thenReturn(List.of(role(hrAdmin, HrmRole.HR_ADMIN)));
        payroll.approvePayroll(10L, 55L, 2L);
        FinancialPostingCommand accrual = lastPosting();
        assertThat(accrual.getCommunityId()).isEqualTo(5L);
        assertThat(accrual.getSourceModule()).isEqualTo(SourceModule.PAYROLL);
        assertThat(accrual.getPostingType()).isEqualTo(PostingType.PAYROLL_ACCRUED);
        assertThat(accrual.getSourceDocumentType()).isEqualTo("HR_PAYROLL_ACCRUAL");
        assertThat(accrual.getSourceDocumentId()).isEqualTo(55L);
        assertThat(accrual.getEntryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(accrual.getPayroll().gross()).isEqualByComparingTo("37000");
        assertThat(accrual.getPayroll().employerPf()).isEqualByComparingTo("3240");
        assertThat(accrual.getPayroll().tds()).isEqualByComparingTo("1000");
        assertThat(accrual.getPayroll().netPay()).isEqualByComparingTo("33395");
        assertThat(accrual.getBaseAmount()).isEqualByComparingTo("40955");

        payroll.publishPayslips(10L, 55L);
        FinancialPostingCommand payment = lastPosting();
        assertThat(payment.getPostingType()).isEqualTo(PostingType.PAYROLL_PAID);
        assertThat(payment.getSourceDocumentType()).isEqualTo("HR_PAYROLL_PAYMENT");
        assertThat(payment.getBaseAmount()).isEqualByComparingTo("33395");
    }

    @Test
    @DisplayName("A shop or salon's payroll never goes into the society's books")
    void nonSocietyOrganisationNotPosted() {
        HrOrganization salon = HrOrganization.builder().id(10L).communityId(5L)
                .organizationType(HrOrganizationType.SALON).organizationName("Glow Salon").build();
        when(orgRepo.findById(10L)).thenReturn(Optional.of(salon));
        when(roleRepo.findByOrganizationIdAndIsActiveTrue(10L)).thenReturn(List.of());
        payroll.approvePayroll(10L, 55L, 2L);
        payroll.publishPayslips(10L, 55L);
        verify(events, never()).publishEvent(any(FinancialPostingEvent.class));

        when(runRepo.findByOrganizationIdOrderByPayrollYearDescPayrollMonthDesc(10L)).thenReturn(List.of(run));
        assertThat(payroll.getRuns(10L)).singleElement().extracting(HrPayrollRun::getLedgerStatus).isEqualTo("NOT_APPLICABLE");
    }

    @Test
    @DisplayName("Runs show whether the society's ledger has recorded them")
    void ledgerStatus() {
        HrPayrollRun draft = HrPayrollRun.builder().id(56L).organizationId(10L).payrollMonth(1).payrollYear(2027).status("DRAFT").build();
        HrPayrollRun pending = HrPayrollRun.builder().id(57L).organizationId(10L).payrollMonth(11).payrollYear(2026).status("APPROVED").build();
        run.setStatus("PAID");
        when(runRepo.findByOrganizationIdOrderByPayrollYearDescPayrollMonthDesc(10L)).thenReturn(List.of(draft, run, pending));
        when(journalRepo.findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(SourceModule.PAYROLL, "HR_PAYROLL_ACCRUAL", 55L))
                .thenReturn(Optional.of(JournalEntry.builder().id(9L).build()));
        when(journalRepo.findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(eq(SourceModule.PAYROLL), eq("HR_PAYROLL_ACCRUAL"), eq(57L)))
                .thenReturn(Optional.empty());

        assertThat(payroll.getRuns(10L)).extracting(HrPayrollRun::getLedgerStatus)
                .containsExactly("WAITING", "POSTED", "PENDING");
    }

    @Test
    @DisplayName("Processing records who processed the run")
    void processRecordsProcessor() {
        run.setStatus("DRAFT");
        run.setProcessedBy(9L);
        when(slipRepo.findByEmployeeIdAndPayrollRunId(any(), any())).thenReturn(Optional.empty());
        payroll.processPayroll(10L, 55L, 2L);
        assertThat(run.getProcessedBy()).isEqualTo(2L);
        assertThat(run.getStatus()).isEqualTo("PROCESSED");
    }

    @Test
    @DisplayName("Approved expense claims post to the society's books only for the society's own staff")
    void expenseClaimPostsToTheSocietyNotTheOrganisationId() {
        HrExpenseClaimRepository claimRepo = mock(HrExpenseClaimRepository.class);
        HrExpenseService expenses = new HrExpenseService(claimRepo, mock(HrExpenseItemRepository.class),
                mock(HrTravelRequestRepository.class), mock(HrEmployeeRepository.class));
        ReflectionTestUtils.setField(expenses, "eventPublisher", events);
        when(claimRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        HrExpenseClaim societyClaim = HrExpenseClaim.builder().id(901L).organizationId(10L).employee(hrManager)
                .claimTitle("Diesel for generator").totalAmount(bd("1500")).status("SUBMITTED").build();
        when(claimRepo.findById(901L)).thenReturn(Optional.of(societyClaim));
        expenses.approveClaim(10L, 901L, null, 1L);
        FinancialPostingCommand posted = lastPosting();
        assertThat(posted.getCommunityId()).as("the society, not HR organisation 10").isEqualTo(5L);

        HrOrganization salon = HrOrganization.builder().id(11L).communityId(5L).organizationType(HrOrganizationType.SALON).build();
        HrEmployee stylist = HrEmployee.builder().id(7L).manaUserId(107L).organization(salon).build();
        HrExpenseClaim salonClaim = HrExpenseClaim.builder().id(902L).organizationId(11L).employee(stylist)
                .claimTitle("Hair products").totalAmount(bd("800")).status("SUBMITTED").build();
        when(claimRepo.findById(902L)).thenReturn(Optional.of(salonClaim));
        clearInvocations(events);
        expenses.approveClaim(11L, 902L, null, 1L);
        verify(events, never()).publishEvent(any(FinancialPostingEvent.class));
    }
}
