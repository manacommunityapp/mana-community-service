package com.manacommunity.api.hrm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.config.JacksonConfig;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.enums.*;
import com.manacommunity.api.hrm.repository.*;
import com.manacommunity.api.hrm.service.HrPerformanceService;
import com.manacommunity.api.media.service.MediaUrlService;
import com.manacommunity.api.support.BaseRepositoryTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * HR records as they are sent to the apps. Like the running server, replies here are written after the
 * database session has closed, so a linked record that was not loaded in time cannot be read any more.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class HrRepliesTest extends BaseRepositoryTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);

    @Autowired TestEntityManager em;
    @Autowired PlatformTransactionManager transactions;
    @Autowired HrEmployeeRepository employees;
    @Autowired HrEmployeeRoleRepository roles;
    @Autowired HrDepartmentRepository departments;
    @Autowired HrEmployeeShiftRepository shifts;
    @Autowired HrComplianceAlertRepository alerts;
    @Autowired HrAppraisalCycleRepository cycles;
    @Autowired HrAppraisalFormRepository forms;
    @Autowired HrGoalRepository goals;
    @Autowired HrFeedbackRequestRepository feedbackRequests;
    @Autowired HrFeedbackResponseRepository feedbackResponses;

    // The test database cannot create this table (it has a column called "year"), so objectives are stood in for.
    private final HrOkrRepository okrs = mock(HrOkrRepository.class);
    private final HrOkrKeyResultRepository keyResults = mock(HrOkrKeyResultRepository.class);

    private final ObjectMapper json = new JacksonConfig().objectMapper(noMedia());
    private Long orgId;
    private Long employeeId;

    @SuppressWarnings("unchecked")
    private static ObjectProvider<MediaUrlService> noMedia() {
        return mock(ObjectProvider.class);
    }

    @BeforeEach
    void anOrganisationWithOneEmployee() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            HrOrganization org = em.persist(HrOrganization.builder().communityId(1L).organizationName("Green Grocers")
                    .organizationType(HrOrganizationType.GROCERY).build());
            HrEmployee asha = em.persist(HrEmployee.builder().organization(org).manaUserId(9L).employeeCode("EMP-1")
                    .firstName("Asha").lastName("Rao").phone("9876500000").emergencyContactPhone("9876511111")
                    .employmentType(EmploymentType.FULL_TIME).employmentStatus(EmploymentStatus.ACTIVE).joiningDate(TODAY).build());
            orgId = org.getId();
            employeeId = asha.getId();
            em.persist(HrDepartment.builder().organization(org).departmentName("Operations").build());
            em.persist(HrEmployeeRole.builder().organizationId(orgId).employee(asha).role(HrmRole.MANAGER).isActive(true).build());
            HrShift morning = em.persist(HrShift.builder().organization(org).shiftName("Morning")
                    .startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(17, 0)).build());
            em.persist(HrEmployeeShift.builder().organizationId(orgId).employee(asha).shift(morning).shiftDate(TODAY).build());
            em.persist(HrComplianceAlert.builder().organizationId(orgId).employee(asha).alertType("PROBATION_ENDING")
                    .title("Probation ends").dueDate(TODAY).severity("HIGH").status("OPEN").build());
            em.persist(HrGoal.builder().organizationId(orgId).employee(asha).title("Open a second shop").build());
        });
    }

    private JsonNode sent(Object reply) throws Exception {
        String text = json.writeValueAsString(reply);
        assertThat(text).doesNotContain("9876500000").doesNotContain("9876511111");
        return json.readTree(text);
    }

    @Test
    void listsNameTheEmployeeWithoutPrivateDetails() throws Exception {
        for (JsonNode record : List.of(
                sent(roles.findByOrganizationIdAndIsActiveTrue(orgId)).get(0),
                sent(alerts.findByOrganizationIdOrderByDueDateAsc(orgId)).get(0),
                sent(shifts.findByOrganizationIdAndShiftDate(orgId, TODAY, PageRequest.of(0, 20)).getContent()).get(0))) {
            assertThat(record.get("employee").toString()).isEqualTo("{\"id\":" + employeeId
                    + ",\"employeeCode\":\"EMP-1\",\"firstName\":\"Asha\",\"lastName\":\"Rao\",\"fullName\":\"Asha Rao\"}");
        }
        assertThat(sent(shifts.findByOrganizationIdAndShiftDate(orgId, TODAY, PageRequest.of(0, 20)).getContent())
                .at("/0/shift/shiftName").asText()).isEqualTo("Morning");
    }

    @Test
    void aLinkedRecordThatWasNotLoadedIsSentAsItsId() throws Exception {
        assertThat(sent(departments.findByOrganizationId(orgId)).at("/0/organization").toString()).isEqualTo("{\"id\":" + orgId + "}");
        assertThat(sent(goals.findByEmployeeId(employeeId)).at("/0/employee").toString()).isEqualTo("{\"id\":" + employeeId + "}");
    }

    @Test
    void anObjectiveIsSentWithItsKeyResults() throws Exception {
        HrPerformanceService service = new HrPerformanceService(cycles, forms, goals, okrs, keyResults, feedbackRequests, feedbackResponses, employees);
        HrOkr objective = HrOkr.builder().id(5L).organizationId(orgId).objective("Happier customers").build();
        when(okrs.save(objective)).thenReturn(objective);

        HrOkr created = service.createOkr(orgId, employeeId, objective,
                List.of(HrOkrKeyResult.builder().title("Reply within a day").build()));
        assertThat(sent(created).at("/keyResults/0/title").asText()).isEqualTo("Reply within a day");

        when(okrs.findByEmployeeId(employeeId)).thenReturn(List.of(objective));
        when(keyResults.findByOkrId(5L)).thenReturn(List.of(HrOkrKeyResult.builder().okr(objective).title("Answer the phone").build()));
        JsonNode listed = sent(service.getEmployeeOkrs(employeeId)).at("/0/keyResults/0");
        assertThat(listed.get("title").asText()).isEqualTo("Answer the phone");
        assertThat(listed.has("okr")).isFalse();
    }

    @Test
    void feedbackDoesNotSayWhoWroteIt() throws Exception {
        HrPerformanceService service = new HrPerformanceService(cycles, forms, goals, okrs, keyResults, feedbackRequests, feedbackResponses, employees);
        HrFeedbackRequest request = service.createFeedbackRequest(orgId, employeeId, null, null, true, 9L);
        service.submitFeedback(orgId, request.getId(), employeeId, HrFeedbackResponse.builder().strengths("Calm").build());

        JsonNode response = sent(service.getFeedbackResponses(orgId, request.getId())).get(0);
        assertThat(response.get("strengths").asText()).isEqualTo("Calm");
        assertThat(response.has("reviewer")).isFalse();
    }
}
