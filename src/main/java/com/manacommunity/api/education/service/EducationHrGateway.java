package com.manacommunity.api.education.service;

import java.time.LocalDate;

/**
 * The only write path from education into the platform HRM module. Kept as an interface so the bridge logic can be tested
 * without the JPA stack, and so a change to HRM internals touches one adapter.
 */
public interface EducationHrGateway {

    /** Creates an HR employee (which also starts HR onboarding) and returns its id. */
    long createEmployee(long hrOrganizationId, long communityId, long manaUserId, String firstName, String lastName,
                        String email, String phone, String employmentType, LocalDate joiningDate,
                        Long designationId, Long departmentId, Long branchId, long createdBy);

    /** Marks the employee as leaving (RESIGNED, TERMINATED or RETIRED), sets the exit date and starts HR offboarding tasks. */
    void startOffboarding(long hrOrganizationId, long hrEmployeeId, String status, LocalDate exitDate);
}
