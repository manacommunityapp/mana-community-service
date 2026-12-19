package com.manacommunity.api.education;

import com.manacommunity.api.education.service.HrmEducationGatewayAdapter;
import com.manacommunity.api.hrm.dto.CreateEmployeeRequest;
import com.manacommunity.api.hrm.dto.EmployeeResponse;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.EmploymentType;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.hrm.service.HrOffboardingService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The adapter is the only code that touches HRM from education; check what it passes on and how it reports HR errors. */
class HrmEducationGatewayAdapterTest {
    private final HrEmployeeService employees = mock(HrEmployeeService.class);
    private final HrEmployeeRepository repository = mock(HrEmployeeRepository.class);
    private final HrOffboardingService offboarding = mock(HrOffboardingService.class);
    private final HrmEducationGatewayAdapter adapter = new HrmEducationGatewayAdapter(employees, repository, offboarding);

    @Test
    void createsTheEmployeeWithTheEducationDetailsAndReturnsItsId() {
        when(employees.createEmployee(eq(7L), eq(3L), any(CreateEmployeeRequest.class), eq(99L))).thenReturn(EmployeeResponse.builder().id(42L).build());

        long id = adapter.createEmployee(7L, 3L, 55L, "Asha", "Rao", "asha@school.test", "9000000000", "FULL_TIME", LocalDate.of(2026, 6, 1), 11L, 12L, 13L, 99L);

        assertThat(id).isEqualTo(42L);
        ArgumentCaptor<CreateEmployeeRequest> request = ArgumentCaptor.forClass(CreateEmployeeRequest.class);
        verify(employees).createEmployee(eq(7L), eq(3L), request.capture(), eq(99L));
        assertThat(request.getValue().getManaUserId()).isEqualTo(55L);
        assertThat(request.getValue().getFirstName()).isEqualTo("Asha");
        assertThat(request.getValue().getLastName()).isEqualTo("Rao");
        assertThat(request.getValue().getWorkEmail()).isEqualTo("asha@school.test");
        assertThat(request.getValue().getEmploymentType()).isEqualTo(EmploymentType.FULL_TIME);
        assertThat(request.getValue().getJoiningDate()).isEqualTo(LocalDate.of(2026, 6, 1));
        assertThat(request.getValue().getDesignationId()).isEqualTo(11L);
        assertThat(request.getValue().getDepartmentId()).isEqualTo(12L);
        assertThat(request.getValue().getBranchId()).isEqualTo(13L);
    }

    @Test
    void anHrValidationErrorBecomesABadRequest() {
        when(employees.createEmployee(any(), any(), any(), any())).thenThrow(new IllegalArgumentException("User is already an employee in this organization"));

        assertThatThrownBy(() -> adapter.createEmployee(7L, 3L, 55L, "Asha", null, null, null, "FULL_TIME", null, null, null, null, 99L))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("already an employee");
    }

    @Test
    void anUnknownEmploymentTypeIsRejectedBeforeHrIsCalled() {
        assertThatThrownBy(() -> adapter.createEmployee(7L, 3L, 55L, "Asha", null, null, null, "VOLUNTEER", null, null, null, null, 99L))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("employmentType");
        verify(employees, never()).createEmployee(any(), any(), any(), any());
    }

    @Test
    void offboardingSetsStatusAndExitDateThenStartsTheHrTasks() {
        HrEmployee employee = HrEmployee.builder().id(42L).build();
        when(repository.findByIdAndOrganizationId(42L, 7L)).thenReturn(Optional.of(employee));

        adapter.startOffboarding(7L, 42L, "RESIGNED", LocalDate.of(2026, 12, 31));

        assertThat(employee.getEmploymentStatus()).isEqualTo(EmploymentStatus.RESIGNED);
        assertThat(employee.getExitDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        verify(repository).save(employee);
        verify(offboarding).initiateOffboarding(employee);
    }

    @Test
    void offboardingAnEmployeeOutsideTheLinkedOrganisationIsRejected() {
        when(repository.findByIdAndOrganizationId(42L, 7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adapter.startOffboarding(7L, 42L, "RESIGNED", LocalDate.now()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("not found");
        verify(offboarding, never()).initiateOffboarding(any());
    }
}
