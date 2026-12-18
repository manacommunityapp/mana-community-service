package com.manacommunity.api.education.service;

import com.manacommunity.api.hrm.dto.CreateEmployeeRequest;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.EmploymentType;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.hrm.service.HrOffboardingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static com.manacommunity.api.education.service.EducationAccessSupport.bad;

/**
 * Calls the HRM services as a trusted caller. Authorisation has already been decided by the education bridge (institution
 * administrator, organisation in the same community), so this adapter performs no HR role checks of its own.
 */
@Component
@RequiredArgsConstructor
public class HrmEducationGatewayAdapter implements EducationHrGateway {
    private final HrEmployeeService employees;
    private final HrEmployeeRepository employeeRepository;
    private final HrOffboardingService offboarding;

    @Override
    @Transactional
    public long createEmployee(long hrOrganizationId, long communityId, long manaUserId, String firstName, String lastName,
                               String email, String phone, String employmentType, LocalDate joiningDate,
                               Long designationId, Long departmentId, Long branchId, long createdBy) {
        CreateEmployeeRequest request = new CreateEmployeeRequest();
        request.setManaUserId(manaUserId);
        request.setFirstName(firstName);
        request.setLastName(lastName);
        request.setWorkEmail(email);
        request.setPhone(phone);
        request.setEmploymentType(parseType(employmentType));
        request.setJoiningDate(joiningDate);
        request.setDesignationId(designationId);
        request.setDepartmentId(departmentId);
        request.setBranchId(branchId);
        try {
            return employees.createEmployee(hrOrganizationId, communityId, request, createdBy).getId();
        } catch (IllegalArgumentException e) {
            throw bad(e.getMessage());
        }
    }

    @Override
    @Transactional
    public void startOffboarding(long hrOrganizationId, long hrEmployeeId, String status, LocalDate exitDate) {
        HrEmployee employee = employeeRepository.findByIdAndOrganizationId(hrEmployeeId, hrOrganizationId)
                .orElseThrow(() -> bad("HR employee not found in the linked organisation"));
        EmploymentStatus target;
        try {
            target = EmploymentStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw bad("Invalid employment status");
        }
        employee.setEmploymentStatus(target);
        employee.setExitDate(exitDate);
        employeeRepository.save(employee);
        offboarding.initiateOffboarding(employee);
    }

    private static EmploymentType parseType(String raw) {
        try {
            return EmploymentType.valueOf(raw);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw bad("Invalid employmentType");
        }
    }
}
