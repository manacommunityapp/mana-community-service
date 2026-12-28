package com.manacommunity.api.unit.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.config.JacksonConfig;
import com.manacommunity.api.hrm.controller.HrEmployeeController;
import com.manacommunity.api.hrm.controller.HrPayrollController;
import com.manacommunity.api.hrm.dto.EmployeeResponse;
import com.manacommunity.api.hrm.entity.HrDepartment;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.entity.HrPayslip;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.EmploymentType;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.hrm.service.HrPayrollService;
import com.manacommunity.api.media.service.MediaUrlService;
import com.manacommunity.api.mw.entity.MwPassportCertification;
import com.manacommunity.api.mw.entity.MwPassportSkill;
import com.manacommunity.api.mw.entity.MwPassportWorkHistory;
import com.manacommunity.api.mw.entity.MwSkillPassport;
import com.manacommunity.api.mw.repository.MwSkillPassportRepository;
import com.manacommunity.api.mw.service.MwSkillPassportService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class WorkforcePortalFixesTest {

    @Test
    void hrEmployeeGetMyProfileRunsInsideReadOnlyTransactionAndMapsDepartmentName() throws Exception {
        Transactional tx = HrEmployeeService.class
                .getMethod("getMyProfile", Long.class, Long.class)
                .getAnnotation(Transactional.class);
        assertThat(tx).isNotNull();
        assertThat(tx.readOnly()).isTrue();

        HrEmployeeRepository empRepo = mock(HrEmployeeRepository.class);
        HrEmployeeService service = new HrEmployeeService(
                empRepo, null, null, null, null, null, null, null, null, null);

        HrOrganization org = HrOrganization.builder().id(1L).organizationName("Lakshmi Emperia RWA").build();
        HrDepartment dept = HrDepartment.builder().id(1L).departmentName("Management").build();
        HrEmployee emp = HrEmployee.builder()
                .id(10L)
                .organization(org)
                .department(dept)
                .employeeCode("EMP-LE-001")
                .firstName("Sunil")
                .lastName("Kanthala")
                .employmentType(EmploymentType.FULL_TIME)
                .employmentStatus(EmploymentStatus.ACTIVE)
                .manaUserId(4L)
                .build();
        when(empRepo.findByOrganizationIdAndManaUserId(1L, 4L)).thenReturn(Optional.of(emp));

        LoggedInUserService users = mock(LoggedInUserService.class);
        UserPrincipal principal = mock(UserPrincipal.class);
        AppUser caller = new AppUser();
        caller.setId(4L);
        when(users.resolve(principal)).thenReturn(caller);

        HrEmployeeController controller = new HrEmployeeController(service, users);
        EmployeeResponse resp = controller.getMyProfile(1L, principal).getBody();
        assertThat(resp).isNotNull();
        assertThat(resp.getEmployeeCode()).isEqualTo("EMP-LE-001");
        assertThat(resp.getDepartmentName()).isEqualTo("Management");
        assertThat(resp.getOrganizationId()).isEqualTo(1L);
    }

    @Test
    void hrPayrollGetMyPayslipsSupportsOptionalOrgId() {
        HrPayrollService payrollService = mock(HrPayrollService.class);
        HrEmployeeService employeeService = mock(HrEmployeeService.class);
        LoggedInUserService users = mock(LoggedInUserService.class);
        UserPrincipal principal = mock(UserPrincipal.class);
        AppUser caller = new AppUser();
        caller.setId(4L);
        when(users.resolve(principal)).thenReturn(caller);

        HrEmployee emp = HrEmployee.builder().id(10L).manaUserId(4L).build();
        HrPayslip slip = HrPayslip.builder().id(77L).organizationId(1L).build();
        when(employeeService.getEmployeesByManaUserId(4L)).thenReturn(List.of(emp));
        when(payrollService.getMyPayslips(10L)).thenReturn(List.of(slip));

        HrPayrollController controller = new HrPayrollController(payrollService, employeeService, users, null, null);
        ResponseEntity<List<HrPayslip>> res = controller.getMyPayslips(null, principal);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody()).containsExactly(slip);
    }

    @Test
    void mwSkillPassportSerializesCleanlyWithoutCircularPassportRecursionAndUsesTransaction() throws Exception {
        Transactional tx = MwSkillPassportService.class
                .getMethod("getMyPassport", Long.class)
                .getAnnotation(Transactional.class);
        assertThat(tx).isNotNull();

        MwSkillPassportRepository repo = mock(MwSkillPassportRepository.class);
        MwSkillPassport passport = MwSkillPassport.builder()
                .id(1L)
                .manaUserId(4L)
                .bio("Facilities Lead")
                .isPublic(true)
                .build();
        passport.getSkills().add(MwPassportSkill.builder().id(2L).passport(passport).skillName("Electrical").build());
        passport.getCertifications().add(MwPassportCertification.builder().id(3L).passport(passport).name("Fire Safety").build());
        passport.getWorkHistory().add(MwPassportWorkHistory.builder().id(4L).passport(passport).employerName("Mana").build());
        when(repo.findByManaUserId(4L)).thenReturn(Optional.of(passport));

        MwSkillPassportService svc = new MwSkillPassportService(repo, null, null, null);
        MwSkillPassport loaded = svc.getMyPassport(4L);

        @SuppressWarnings("unchecked")
        ObjectProvider<MediaUrlService> mediaProvider = mock(ObjectProvider.class);
        ObjectMapper mapper = new JacksonConfig().objectMapper(mediaProvider);
        String json = mapper.writeValueAsString(loaded);
        assertThat(json)
                .contains("Facilities Lead")
                .contains("Electrical")
                .contains("Fire Safety")
                .contains("Mana");
    }
}
