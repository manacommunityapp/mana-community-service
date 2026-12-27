package com.manacommunity.api.hrm;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.hrm.controller.*;
import com.manacommunity.api.hrm.dto.CreateOrganizationRequest;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.*;
import com.manacommunity.api.hrm.service.*;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.function.Executable;
import org.springframework.security.access.AccessDeniedException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Who may use each HR endpoint: an ordinary employee, a manager, an HR manager, an HR admin, or an outsider. */
class HrManagerChecksTest {

    private static final long ORG = 3L;
    private static final long OTHER_ORG = 4L;
    private static final long COLLEAGUE = 12L;
    private static final long STRANGER = 99L;

    /** Employee ids are 11, 13, 14 and 15; the account behind each is 100 more. The outsider has no employee record. */
    private enum Person {
        EMPLOYEE(11L, null), MANAGER(13L, HrmRole.MANAGER), HR_MANAGER(14L, HrmRole.HR_MANAGER), HR_ADMIN(15L, HrmRole.HR_ADMIN), OUTSIDER(null, null);

        final Long employeeId;
        final HrmRole role;

        Person(Long employeeId, HrmRole role) {
            this.employeeId = employeeId;
            this.role = role;
        }

        long userId() {
            return employeeId == null ? 199L : employeeId + 100;
        }
    }

    private final HrEmployeeRepository employees = mock(HrEmployeeRepository.class);
    private final HrEmployeeRoleRepository roles = mock(HrEmployeeRoleRepository.class);
    private final LoggedInUserService loggedIn = mock(LoggedInUserService.class);
    private final Map<Person, UserPrincipal> principals = new HashMap<>();
    private HrEmployeeService employeeService;

    @BeforeEach
    void people() {
        employeeService = new HrEmployeeService(employees, mock(HrOrganizationRepository.class), mock(HrBranchRepository.class),
                mock(HrDepartmentRepository.class), mock(HrDesignationRepository.class), mock(HrEmployeeDocumentRepository.class),
                mock(HrEmploymentHistoryRepository.class), mock(HrOnboardingService.class), mock(HrOffboardingService.class), roles);
        for (Person person : Person.values()) {
            UserPrincipal principal = mock(UserPrincipal.class);
            principals.put(person, principal);
            AppUser user = user(person.userId(), 1L);
            when(loggedIn.resolve(principal)).thenReturn(user);
            if (person.employeeId == null) continue;
            HrEmployee employee = employee(person.employeeId);
            when(employees.findByOrganizationIdAndManaUserId(ORG, person.userId())).thenReturn(Optional.of(employee));
            when(employees.findByIdAndOrganizationId(person.employeeId, ORG)).thenReturn(Optional.of(employee));
            if (person.role != null) {
                when(roles.existsByOrganizationIdAndEmployeeIdAndRoleAndIsActiveTrue(ORG, person.employeeId, person.role)).thenReturn(true);
            }
        }
        HrEmployee colleague = employee(COLLEAGUE);
        when(employees.findByIdAndOrganizationId(COLLEAGUE, ORG)).thenReturn(Optional.of(colleague));
    }

    private static HrEmployee employee(long id) {
        return HrEmployee.builder().id(id).manaUserId(id + 100).firstName("E" + id).build();
    }

    private static AppUser user(long id, long communityId) {
        Community community = new Community();
        community.setId(communityId);
        AppUser user = new AppUser();
        user.setId(id);
        user.setFullName("Asha Rao Kumar");
        user.setCommunity(community);
        return user;
    }

    private record Call(String name, Function<UserPrincipal, Object> action) {}

    private List<DynamicTest> check(List<Call> calls, List<Person> allowed) {
        List<DynamicTest> tests = new ArrayList<>();
        for (Call call : calls) {
            for (Person person : Person.values()) {
                Executable run = () -> call.action().apply(principals.get(person));
                tests.add(DynamicTest.dynamicTest(call.name() + " as " + person, allowed.contains(person)
                        ? () -> assertDoesNotThrow(run)
                        : () -> assertThrows(AccessDeniedException.class, run)));
            }
        }
        return tests;
    }

    private static final List<Person> MANAGERS = List.of(Person.MANAGER, Person.HR_MANAGER, Person.HR_ADMIN);
    private static final List<Person> HR = List.of(Person.HR_MANAGER, Person.HR_ADMIN);

    @TestFactory
    List<DynamicTest> onlyManagers() {
        var recruitment = new HrRecruitmentController(mock(HrRecruitmentService.class), employeeService, loggedIn);
        var compliance = new HrComplianceController(mock(HrComplianceService.class), employeeService, loggedIn);
        var operations = new HrOperationsController(mock(HrOperationsService.class), employeeService, loggedIn);
        var learning = new HrLearningController(mock(HrLearningService.class), employeeService, loggedIn);
        var performance = new HrPerformanceController(mock(HrPerformanceService.class), employeeService, loggedIn);
        var reports = new HrReportController(mock(HrReportService.class), employeeService, loggedIn);
        var shifts = new HrShiftController(mock(HrShiftService.class), mock(HrOrganizationService.class), employeeService, loggedIn);
        var onboarding = new HrOnboardingController(mock(HrOnboardingService.class), employeeService, loggedIn);
        var offboarding = new HrOffboardingController(mock(HrOffboardingService.class), employeeService, loggedIn);
        return check(List.of(
                new Call("create a job posting", p -> recruitment.createPosting(ORG, new HrJobPosting(), p)),
                new Call("change a job posting", p -> recruitment.updatePostingStatus(ORG, 1L, "CLOSED", p)),
                new Call("add an applicant", p -> recruitment.addApplicant(ORG, 1L, new HrApplicant(), p)),
                new Call("read applicants", p -> recruitment.getApplicants(ORG, 1L, null, 0, 20, p)),
                new Call("change an applicant", p -> recruitment.updateApplicantStatus(ORG, 1L, "REJECTED", null, p)),
                new Call("schedule an interview", p -> recruitment.scheduleInterview(ORG, 1L, new HrInterview(), p)),
                new Call("read interviews", p -> recruitment.getInterviews(ORG, 1L, p)),
                new Call("read compliance alerts", p -> compliance.getAlerts(ORG, false, p)),
                new Call("generate compliance alerts", p -> compliance.generateAlerts(ORG, p)),
                new Call("acknowledge an alert", p -> compliance.acknowledge(ORG, 1L, p)),
                new Call("resolve an alert", p -> compliance.resolve(ORG, 1L, p)),
                new Call("dismiss an alert", p -> compliance.dismiss(ORG, 1L, p)),
                new Call("add an asset", p -> operations.createAsset(ORG, new HrAsset(), p)),
                new Call("hand out an asset", p -> operations.assignAsset(ORG, 1L, Map.of("employeeId", COLLEAGUE), p)),
                new Call("take back an asset", p -> operations.returnAsset(ORG, 1L, null, p)),
                new Call("read a colleague's assets", p -> operations.getEmployeeAssets(COLLEAGUE, ORG, p)),
                new Call("give a colleague a task", p -> operations.createTask(ORG, Map.of("assignedToId", COLLEAGUE, "title", "T"), p)),
                new Call("change someone else's task", p -> operations.updateTaskStatus(1L, Map.of("status", "DONE"), ORG, p)),
                new Call("post an announcement", p -> operations.createAnnouncement(ORG, new HrAnnouncement(), p)),
                new Call("assign a ticket", p -> operations.assignTicket(ORG, 1L, Map.of("assignedToEmployeeId", COLLEAGUE), p)),
                new Call("read open tickets", p -> operations.getOpenTickets(ORG, 0, 20, p)),
                new Call("add a training program", p -> learning.createProgram(ORG, new HrTrainingProgram(), p)),
                new Call("enroll a colleague", p -> learning.enroll(ORG, 1L, COLLEAGUE, p)),
                new Call("add a colleague's certificate", p -> learning.addCertification(ORG, COLLEAGUE, new HrCertification(), p)),
                new Call("change a colleague's career path", p -> learning.saveCareerPath(ORG, COLLEAGUE, new HrCareerPath(), p)),
                new Call("set a colleague's goal", p -> performance.createGoal(ORG, COLLEAGUE, new HrGoal(), p)),
                new Call("read a colleague's goals", p -> performance.getGoals(COLLEAGUE, ORG, null, p)),
                new Call("review a colleague", p -> performance.submitManagerReview(1L, ORG, 4, null, p)),
                new Call("read all appraisals", p -> performance.getCycleForms(ORG, 1L, p)),
                new Call("set an objective for the organisation", p -> performance.createOkr(ORG, Map.of("objective", "O"), p)),
                new Call("read feedback about someone", p -> performance.getFeedbackResponses(1L, ORG, p)),
                new Call("save a report", p -> reports.saveReportConfig(ORG, Map.of("name", "R"), p)),
                new Call("delete a report", p -> reports.deleteReportConfig(ORG, 1L, p)),
                new Call("export staff data", p -> reports.exportReport(ORG, "HEADCOUNT", p)),
                new Call("create a shift", p -> shifts.createShift(ORG, null, p)),
                new Call("assign a shift", p -> shifts.assignShift(ORG, null, p)),
                new Call("read a colleague's joining tasks", p -> onboarding.getEmployeeTasks(ORG, COLLEAGUE, p)),
                new Call("read all joining tasks", p -> onboarding.getPendingTasks(ORG, p)),
                new Call("read a colleague's exit tasks", p -> offboarding.getEmployeeTasks(ORG, COLLEAGUE, p)),
                new Call("complete an exit task", p -> offboarding.completeTask(ORG, 1L, p)),
                new Call("read all exit tasks", p -> offboarding.getPendingTasks(ORG, p))), MANAGERS);
    }

    @TestFactory
    List<DynamicTest> onlyHr() {
        var organizations = new HrOrganizationController(mock(HrOrganizationService.class), employeeService, loggedIn);
        var recruitment = new HrRecruitmentController(mock(HrRecruitmentService.class), employeeService, loggedIn);
        var performance = new HrPerformanceController(mock(HrPerformanceService.class), employeeService, loggedIn);
        var audit = new HrAuditController(mock(HrAuditService.class), employeeService, loggedIn);
        return check(List.of(
                new Call("change the organisation", p -> organizations.updateOrganization(ORG, null, p)),
                new Call("add a branch", p -> organizations.addBranch(ORG, null, p)),
                new Call("add a department", p -> organizations.addDepartment(ORG, null, p)),
                new Call("add a designation", p -> organizations.addDesignation(ORG, null, p)),
                new Call("add a holiday", p -> organizations.createHoliday(ORG, null, p)),
                new Call("make an offer", p -> recruitment.createOffer(ORG, 1L, new HrOffer(), p)),
                new Call("record an offer's answer", p -> recruitment.respondToOffer(ORG, 1L, "ACCEPTED", p)),
                new Call("start an appraisal cycle", p -> performance.createCycle(ORG, new HrAppraisalCycle(), p)),
                new Call("open an appraisal cycle", p -> performance.activateCycle(ORG, 1L, p)),
                new Call("read the audit log", p -> audit.getAuditLogs(ORG, 0, 20, null, null, p))), HR);
    }

    @Test
    void anEmployeeStillLooksAfterTheirOwnRecords() {
        long me = Person.EMPLOYEE.employeeId;
        UserPrincipal p = principals.get(Person.EMPLOYEE);
        HrPerformanceService performanceService = mock(HrPerformanceService.class);
        when(performanceService.goalOwner(ORG, 1L)).thenReturn(me);
        when(performanceService.keyResultOwner(ORG, 1L)).thenReturn(me);
        HrOperationsService operationsService = mock(HrOperationsService.class);
        when(operationsService.isTaskOf(ORG, 1L, me)).thenReturn(true);
        when(operationsService.ticketHandler(ORG, 1L)).thenReturn(me);
        HrLearningService learningService = mock(HrLearningService.class);
        when(learningService.enrolledEmployee(ORG, 1L)).thenReturn(me);
        HrOnboardingService onboardingService = mock(HrOnboardingService.class);
        when(onboardingService.taskOwner(ORG, 1L)).thenReturn(me);
        var performance = new HrPerformanceController(performanceService, employeeService, loggedIn);
        var operations = new HrOperationsController(operationsService, employeeService, loggedIn);
        var learning = new HrLearningController(learningService, employeeService, loggedIn);
        var onboarding = new HrOnboardingController(onboardingService, employeeService, loggedIn);

        assertAll(
                () -> performance.createGoal(ORG, me, new HrGoal(), p),
                () -> performance.updateGoalProgress(1L, ORG, 50, p),
                () -> performance.submitSelfAppraisal(me, ORG, 1L, 4, null, p),
                () -> performance.createOkr(ORG, Map.of("objective", "O", "employeeId", me), p),
                () -> performance.updateKeyResult(1L, ORG, 50, null, p),
                () -> performance.submitFeedback(1L, ORG, new HrFeedbackResponse(), p),
                () -> operations.createTask(ORG, Map.of("assignedToId", me, "title", "T"), p),
                () -> operations.updateTaskStatus(1L, Map.of("status", "DONE"), ORG, p),
                () -> operations.createTicket(ORG, new HrHelpDeskTicket(), p),
                () -> operations.resolveTicket(ORG, 1L, Map.of("resolution", "Fixed"), p),
                () -> operations.getEmployeeAssets(me, ORG, p),
                () -> learning.enroll(ORG, 1L, me, p),
                () -> learning.completeEnrollment(1L, ORG, null, null, p),
                () -> learning.addCertification(ORG, me, new HrCertification(), p),
                () -> learning.saveCareerPath(ORG, me, new HrCareerPath(), p),
                () -> onboarding.getEmployeeTasks(ORG, me, p),
                () -> onboarding.completeTask(ORG, 1L, p));
    }

    @Test
    void nobodyWritesSomeoneElsesSelfAppraisal() {
        var performance = new HrPerformanceController(mock(HrPerformanceService.class), employeeService, loggedIn);
        assertThrows(AccessDeniedException.class,
                () -> performance.submitSelfAppraisal(COLLEAGUE, ORG, 1L, 5, null, principals.get(Person.HR_ADMIN)));
    }

    @Test
    void aManagerCannotReachAnEmployeeOfAnotherOrganisation() {
        UserPrincipal manager = principals.get(Person.MANAGER);
        var learning = new HrLearningController(mock(HrLearningService.class), employeeService, loggedIn);
        assertThrows(AccessDeniedException.class, () -> learning.getCertifications(STRANGER, ORG, manager));
        assertThrows(AccessDeniedException.class, () -> learning.addCertification(ORG, STRANGER, new HrCertification(), manager));
    }

    @Test
    void recordsOfAnotherOrganisationAreNotFound() {
        HrGoalRepository goals = mock(HrGoalRepository.class);
        HrAppraisalFormRepository forms = mock(HrAppraisalFormRepository.class);
        HrGoal goal = new HrGoal();
        goal.setOrganizationId(OTHER_ORG);
        goal.setEmployee(employee(COLLEAGUE));
        when(goals.findById(1L)).thenReturn(Optional.of(goal));
        HrAppraisalForm form = HrAppraisalForm.builder().organizationId(ORG).employee(employee(COLLEAGUE)).build();
        when(forms.findById(1L)).thenReturn(Optional.of(form));
        HrPerformanceService service = new HrPerformanceService(mock(HrAppraisalCycleRepository.class), forms, goals,
                mock(HrOkrRepository.class), mock(HrOkrKeyResultRepository.class), mock(HrFeedbackRequestRepository.class),
                mock(HrFeedbackResponseRepository.class), employees);

        assertThrows(EntityNotFoundException.class, () -> service.goalOwner(ORG, 1L));
        assertEquals(COLLEAGUE, service.goalOwner(OTHER_ORG, 1L));
        assertThrows(EntityNotFoundException.class, () -> service.isReviewerOf(OTHER_ORG, 1L, 11L));
        assertThrows(AccessDeniedException.class, () -> service.isReviewerOf(ORG, 1L, COLLEAGUE));
        assertFalse(service.isReviewerOf(ORG, 1L, 11L));
        form.getEmployee().setReportingManagerId(11L);
        assertTrue(service.isReviewerOf(ORG, 1L, 11L));
    }

    @Test
    void aNewGoalNeverOverwritesAnExistingOne() {
        HrGoalRepository goals = mock(HrGoalRepository.class);
        HrPerformanceService service = new HrPerformanceService(mock(HrAppraisalCycleRepository.class), mock(HrAppraisalFormRepository.class),
                goals, mock(HrOkrRepository.class), mock(HrOkrKeyResultRepository.class), mock(HrFeedbackRequestRepository.class),
                mock(HrFeedbackResponseRepository.class), employees);
        when(employees.findById(11L)).thenReturn(Optional.of(employee(11L)));
        HrGoal goal = new HrGoal();
        goal.setId(500L);
        service.createGoal(ORG, 11L, goal);
        verify(goals).save(argThat(saved -> saved.getId() == null));
    }

    @Test
    void anObjectiveKeepsTheKeyResultsItWasSentWith() {
        HrPerformanceService service = mock(HrPerformanceService.class);
        long me = Person.EMPLOYEE.employeeId;
        new HrPerformanceController(service, employeeService, loggedIn).createOkr(ORG, Map.of("objective", "O", "employeeId", me,
                "keyResults", List.of(Map.of("title", "Reply within a day"), Map.of("title", "Open earlier", "targetValue", "8 am"))),
                principals.get(Person.EMPLOYEE));
        verify(service).createOkr(eq(ORG), eq(me), any(), argThat(results -> results.size() == 2
                && results.get(0).getTitle().equals("Reply within a day") && results.get(1).getTargetValue().equals("8 am")));
    }

    // Who gives out HR roles

    private HrRbacController rbac(HrRbacService service, HrOrganizationRepository organizations, AppUserRepository users) {
        return new HrRbacController(service, employeeService, loggedIn, organizations, users);
    }

    @TestFactory
    List<DynamicTest> hrRolesAreGivenAndTakenFromAbove() {
        HrRbacService service = mock(HrRbacService.class);
        when(service.roleOf(ORG, 1L)).thenReturn(HrmRole.HR_ADMIN);
        when(service.roleOf(ORG, 2L)).thenReturn(HrmRole.EMPLOYEE);
        HrRbacController controller = rbac(service, mock(HrOrganizationRepository.class), mock(AppUserRepository.class));
        List<DynamicTest> tests = new ArrayList<>(check(List.of(
                new Call("make an HR admin", p -> controller.grantRole(ORG, Map.of("employeeId", COLLEAGUE, "role", "HR_ADMIN"), p)),
                new Call("make an HR manager", p -> controller.grantRole(ORG, Map.of("employeeId", COLLEAGUE, "role", "HR_MANAGER"), p)),
                new Call("remove an HR admin", p -> controller.revokeRole(ORG, 1L, p))), List.of(Person.HR_ADMIN)));
        tests.addAll(check(List.of(
                new Call("make a manager", p -> controller.grantRole(ORG, Map.of("employeeId", COLLEAGUE, "role", "MANAGER"), p)),
                new Call("remove an employee role", p -> controller.revokeRole(ORG, 2L, p))), HR));
        return tests;
    }

    private HrRbacService realRbac() {
        when(employees.save(any())).thenAnswer(call -> {
            HrEmployee saved = call.getArgument(0);
            saved.setId(77L);
            when(employees.findByIdAndOrganizationId(77L, ORG)).thenReturn(Optional.of(saved));
            return saved;
        });
        when(roles.save(any())).thenAnswer(call -> call.getArgument(0));
        return new HrRbacService(roles, employees);
    }

    private static HrEmployeeRole adminRole(long id, EmploymentStatus status) {
        HrEmployee admin = employee(15L);
        admin.setEmploymentStatus(status);
        return HrEmployeeRole.builder().id(id).organizationId(ORG).employee(admin).role(HrmRole.HR_ADMIN).isActive(true).build();
    }

    @Test
    void whoeverCreatesAnOrganisationIsItsFirstHrAdmin() {
        HrOrganizationRepository organizations = mock(HrOrganizationRepository.class);
        when(organizations.save(any())).thenAnswer(call -> {
            HrOrganization org = call.getArgument(0);
            org.setId(ORG);
            return org;
        });
        HrOrganizationService service = new HrOrganizationService(organizations, mock(HrBranchRepository.class), mock(HrDepartmentRepository.class),
                mock(HrDesignationRepository.class), mock(HrHolidayRepository.class), realRbac(), employees, roles);

        service.createOrganization(1L, new CreateOrganizationRequest(), user(500L, 1L));

        verify(employees).save(argThat(e -> e.getManaUserId() == 500L && e.getFirstName().equals("Asha")
                && e.getLastName().equals("Rao Kumar") && e.getEmployeeCode().equals("EMP-0001") && e.getEmploymentType() != null));
        verify(roles).save(argThat(r -> r.getRole() == HrmRole.HR_ADMIN && r.getOrganizationId() == ORG && r.getEmployee().getManaUserId() == 500L));
    }

    @Test
    void aSocietyAdministratorAppointsOnlyTheFirstHrAdmin() {
        HrOrganizationRepository organizations = mock(HrOrganizationRepository.class);
        AppUserRepository users = mock(AppUserRepository.class);
        HrOrganization ours = HrOrganization.builder().id(ORG).communityId(1L).build();
        HrOrganization elsewhere = HrOrganization.builder().id(OTHER_ORG).communityId(2L).build();
        when(organizations.findById(ORG)).thenReturn(Optional.of(ours));
        when(organizations.findById(OTHER_ORG)).thenReturn(Optional.of(elsewhere));
        AppUser neighbour = user(500L, 1L);
        AppUser visitor = user(501L, 2L);
        when(users.findById(500L)).thenReturn(Optional.of(neighbour));
        when(users.findById(501L)).thenReturn(Optional.of(visitor));
        HrRbacController controller = rbac(realRbac(), organizations, users);
        UserPrincipal office = principals.get(Person.OUTSIDER);

        assertThrows(AccessDeniedException.class, () -> controller.appointFirstAdmin(OTHER_ORG, Map.of("manaUserId", 501L), office));
        assertThrows(IllegalArgumentException.class, () -> controller.appointFirstAdmin(ORG, Map.of("manaUserId", 501L), office));
        assertEquals(HrmRole.HR_ADMIN, controller.appointFirstAdmin(ORG, Map.of("manaUserId", 500L), office).getBody().getRole());

        when(roles.findByOrganizationIdAndIsActiveTrue(ORG)).thenReturn(List.of(adminRole(1L, EmploymentStatus.ACTIVE)));
        assertThrows(IllegalStateException.class, () -> controller.appointFirstAdmin(ORG, Map.of("manaUserId", 500L), office));

        when(roles.findByOrganizationIdAndIsActiveTrue(ORG)).thenReturn(List.of(adminRole(1L, EmploymentStatus.RESIGNED)));
        assertDoesNotThrow(() -> controller.appointFirstAdmin(ORG, Map.of("manaUserId", 500L), office));
    }

    @Test
    void theOnlyHrAdminCannotBeRemoved() {
        HrRbacService service = realRbac();
        HrEmployeeRole only = adminRole(1L, EmploymentStatus.ACTIVE);
        when(roles.findById(1L)).thenReturn(Optional.of(only));
        when(roles.findByOrganizationIdAndIsActiveTrue(ORG)).thenReturn(List.of(only));
        assertThrows(IllegalStateException.class, () -> service.revokeRole(ORG, 1L));
        when(roles.findByOrganizationIdAndIsActiveTrue(ORG)).thenReturn(List.of(only, adminRole(2L, EmploymentStatus.ACTIVE)));
        service.revokeRole(ORG, 1L);
        assertFalse(only.getIsActive());
    }

    // People who have left

    @TestFactory
    List<DynamicTest> hrRolesCountOnlyWhileThePersonWorksHere() {
        List<DynamicTest> tests = new ArrayList<>();
        for (EmploymentStatus status : EmploymentStatus.values()) {
            boolean works = status == EmploymentStatus.ACTIVE || status == EmploymentStatus.ON_NOTICE;
            for (Person person : MANAGERS) {
                tests.add(DynamicTest.dynamicTest(person + " who is " + status, () -> {
                    employees.findByIdAndOrganizationId(person.employeeId, ORG).orElseThrow().setEmploymentStatus(status);
                    Executable manage = () -> employeeService.verifyManagerAccess(ORG, person.userId());
                    Executable colleague = () -> employeeService.verifySelfOrManager(ORG, person.userId(), COLLEAGUE);
                    Executable hr = () -> employeeService.verifyHrAccess(ORG, person.userId());
                    Executable admin = () -> employeeService.verifyHrAdmin(ORG, person.userId());
                    allowed(works, manage);
                    allowed(works, colleague);
                    allowed(works && HR.contains(person), hr);
                    allowed(works && person == Person.HR_ADMIN, admin);
                    assertEquals(works && HR.contains(person), employeeService.hasHrRole(ORG, person.userId()));
                    // Their own records, such as payslips, stay open to them.
                    assertDoesNotThrow(() -> employeeService.verifySelfOrManager(ORG, person.userId(), person.employeeId));
                }));
            }
        }
        return tests;
    }

    private static void allowed(boolean expected, Executable check) {
        if (expected) assertDoesNotThrow(check);
        else assertThrows(AccessDeniedException.class, check);
    }

    @Test
    void aReviewerWhoHasLeftCannotReview() {
        HrPerformanceService service = mock(HrPerformanceService.class);
        when(service.isReviewerOf(ORG, 1L, 11L)).thenReturn(true);
        when(service.isReviewerOf(ORG, 1L, 15L)).thenReturn(true);
        var performance = new HrPerformanceController(service, employeeService, loggedIn);
        assertDoesNotThrow(() -> performance.submitManagerReview(1L, ORG, 4, null, principals.get(Person.EMPLOYEE)));
        for (Person person : List.of(Person.EMPLOYEE, Person.HR_ADMIN)) {
            employees.findByIdAndOrganizationId(person.employeeId, ORG).orElseThrow().setEmploymentStatus(EmploymentStatus.RESIGNED);
            assertThrows(AccessDeniedException.class, () -> performance.submitManagerReview(1L, ORG, 4, null, principals.get(person)));
        }
    }

    @Test
    void someoneWhoHasLeftIsNotGivenARole() {
        HrRbacService service = realRbac();
        HrEmployee colleague = employees.findByIdAndOrganizationId(COLLEAGUE, ORG).orElseThrow();
        assertEquals(HrmRole.MANAGER, service.grantRole(ORG, COLLEAGUE, HrmRole.MANAGER, 15L).getRole());
        colleague.setEmploymentStatus(EmploymentStatus.TERMINATED);
        assertThrows(IllegalStateException.class, () -> service.grantRole(ORG, COLLEAGUE, HrmRole.MANAGER, 15L));
    }

    @Test
    void reGrantingARevokedRoleReactivatesTheExistingRow() {
        HrRbacService service = realRbac();
        HrEmployeeRole inactive = HrEmployeeRole.builder()
                .id(88L).organizationId(ORG).employee(employee(COLLEAGUE))
                .role(HrmRole.HR_ADMIN).isActive(false).build();
        when(roles.findByOrganizationIdAndEmployeeIdAndRole(ORG, COLLEAGUE, HrmRole.HR_ADMIN))
                .thenReturn(Optional.of(inactive));

        HrEmployeeRole reactivated = service.grantRole(ORG, COLLEAGUE, HrmRole.HR_ADMIN, 15L);

        assertTrue(Boolean.TRUE.equals(reactivated.getIsActive()));
        assertEquals(15L, reactivated.getGrantedBy());
        verify(roles).save(inactive);
    }

    @Test
    void backfillAppointsAnHrAdminForExistingOrganisationsWithoutOne() {
        HrOrganizationRepository orgRepo = mock(HrOrganizationRepository.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        HrOrganization missingWithEmployees = HrOrganization.builder().id(1L).communityId(2L).organizationName("RWA 1").build();
        HrOrganization missingWithoutEmployees = HrOrganization.builder().id(2L).communityId(2L).organizationName("RWA 2").build();
        HrOrganization alreadyHasAdmin = HrOrganization.builder().id(3L).communityId(2L).organizationName("RWA 3").build();
        when(orgRepo.findAllScopes()).thenReturn(List.of(
                scope(1L, 2L), scope(2L, 2L), scope(3L, 2L)));
        when(orgRepo.getReferenceById(2L)).thenReturn(missingWithoutEmployees);

        HrEmployee regularEmp = HrEmployee.builder().id(101L).organization(missingWithEmployees).manaUserId(201L)
                .employmentStatus(EmploymentStatus.ACTIVE).build();
        HrEmployee societyAdminEmp = HrEmployee.builder().id(102L).organization(missingWithEmployees).manaUserId(202L)
                .employmentStatus(EmploymentStatus.ACTIVE).build();
        when(employees.findByOrganizationIdAndEmploymentStatusIn(eq(1L), any()))
                .thenReturn(List.of(regularEmp, societyAdminEmp));
        when(employees.findByIdAndOrganizationId(102L, 1L)).thenReturn(Optional.of(societyAdminEmp));

        AppUser normalUser = user(201L, 2L);
        normalUser.setRole("USER");
        AppUser societyAdminUser = user(202L, 2L);
        societyAdminUser.setRole("ADMIN");
        when(userRepo.findAllById(List.of(201L, 202L))).thenReturn(List.of(normalUser, societyAdminUser));

        when(employees.findByOrganizationIdAndEmploymentStatusIn(eq(2L), any())).thenReturn(List.of());
        when(employees.findByOrganizationId(eq(2L), any())).thenReturn(org.springframework.data.domain.Page.empty());
        when(employees.findByOrganizationIdAndManaUserId(2L, 202L)).thenReturn(Optional.empty());
        when(employees.countByOrganizationId(2L)).thenReturn(0L);
        when(userRepo.findByCommunityIdAndIsActiveTrue(2L)).thenReturn(List.of(normalUser, societyAdminUser));

        HrRbacService rbac = realRbac();
        doAnswer(call -> {
            HrEmployee saved = call.getArgument(0);
            if (saved.getId() == null) saved.setId(77L);
            when(employees.findByIdAndOrganizationId(saved.getId(), saved.getOrganization().getId()))
                    .thenReturn(Optional.of(saved));
            return saved;
        }).when(employees).save(any());

        HrEmployee existingAdminEmp = HrEmployee.builder().id(301L).organization(alreadyHasAdmin).manaUserId(301L)
                .employmentStatus(EmploymentStatus.ACTIVE).build();
        when(roles.findByOrganizationIdAndIsActiveTrue(1L)).thenReturn(List.of());
        when(roles.findByOrganizationIdAndIsActiveTrue(2L)).thenReturn(List.of());
        when(roles.findByOrganizationIdAndIsActiveTrue(3L)).thenReturn(List.of(
                HrEmployeeRole.builder().id(99L).organizationId(3L).employee(existingAdminEmp).role(HrmRole.HR_ADMIN).isActive(true).build()));

        HrAdminBackfillService backfill = new HrAdminBackfillService(orgRepo, employees, roles, userRepo, rbac);
        int appointed = backfill.appointMissingAdmins();

        assertEquals(2, appointed);
        verify(roles).save(argThat(r -> r.getOrganizationId().equals(1L) && r.getEmployee().getId().equals(102L) && r.getRole() == HrmRole.HR_ADMIN));
        verify(roles).save(argThat(r -> r.getOrganizationId().equals(2L) && r.getEmployee().getManaUserId().equals(202L) && r.getRole() == HrmRole.HR_ADMIN));
        verify(roles, never()).save(argThat(r -> r.getOrganizationId().equals(3L)));
    }

    private static HrOrganizationRepository.OrgScope scope(long id, long communityId) {
        return new HrOrganizationRepository.OrgScope() {
            @Override public Long getId() { return id; }
            @Override public Long getCommunityId() { return communityId; }
        };
    }
}
