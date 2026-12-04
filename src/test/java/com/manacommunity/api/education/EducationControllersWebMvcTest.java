package com.manacommunity.api.education;

import com.manacommunity.api.education.controller.*;
import com.manacommunity.api.education.service.*;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.support.WithMockUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({
        EducationAdminController.class,
        EducationStudentController.class,
        EducationAcademicOperationsController.class,
        EducationFinanceController.class,
        EducationCampusController.class,
        EducationDashboardController.class,
        EducationParentCommunityController.class,
        EducationEcosystemController.class,
        EducationCareerController.class,
        EducationBuddyController.class
})
class EducationControllersWebMvcTest extends BaseWebMvcTest {

    @MockitoBean private EducationAdminService adminService;
    @MockitoBean private EducationStudentService studentService;
    @MockitoBean private EducationAcademicOperationsService opsService;
    @MockitoBean private EducationFinanceService financeService;
    @MockitoBean private EducationCampusService campusService;
    @MockitoBean private EducationDashboardService dashboardService;
    @MockitoBean private EducationParentCommunityService groupService;
    @MockitoBean private EducationEcosystemService ecosystemService;
    @MockitoBean private EducationCareerService careerService;
    @MockitoBean private EducationBuddyService buddyService;

    @Test
    @WithMockUserPrincipal(id = 10L, role = "ADMIN")
    void allTenEducationControllersRouteAndSerializeCleanly() throws Exception {
        when(adminService.institutions(any())).thenReturn(List.of(Map.of("id", 1, "name", "Mana High")));
        mockMvc.perform(get("/api/education/institutions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Mana High"));

        when(adminService.subscriptionPlans(any())).thenReturn(List.of(Map.of("code", "FREE_PILOT")));
        mockMvc.perform(get("/api/education/subscription-plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("FREE_PILOT"));

        when(studentService.guardians(any(), eq(1L), eq(5L))).thenReturn(List.of(Map.of("id", 9, "relationship", "PARENT")));
        mockMvc.perform(get("/api/education/institutions/1/students/5/guardians"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].relationship").value("PARENT"));

        when(opsService.submitQuizAttempt(any(), eq(1L), eq(4L), eq(5L), anyMap()))
                .thenReturn(Map.of("id", 55, "passed", true));
        mockMvc.perform(post("/api/education/institutions/1/quizzes/4/students/5/attempts")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\":{\"1\":\"A\"}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.passed").value(true));

        when(financeService.structures(any(), eq(1L))).thenReturn(List.of(Map.of("id", 3, "name", "Annual Tuition")));
        mockMvc.perform(get("/api/education/institutions/1/finance/fee-structures"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Annual Tuition"));

        when(campusService.ingestDeviceEvent(eq(1L), eq("GATE-1"), eq("sec-1"), anyMap()))
                .thenReturn(Map.of("id", 99, "status", "RECORDED"));
        mockMvc.perform(post("/api/education/institutions/1/campus/device-events")
                        .with(csrf())
                        .header("X-Education-Device", "GATE-1")
                        .header("X-Education-Secret", "sec-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credential\":\"CARD-1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RECORDED"));

        when(dashboardService.parentDashboard(any())).thenReturn(Map.of("unreadCount", 2));
        mockMvc.perform(get("/api/education/parents/me/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(2));

        when(groupService.groups(any(), eq(1L))).thenReturn(List.of(Map.of("id", 7, "name", "Grade 5 Parents")));
        mockMvc.perform(get("/api/education/institutions/1/parent-groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Grade 5 Parents"));

        when(ecosystemService.standings(any(), eq(2L))).thenReturn(List.of(Map.of("team_name", "Titans", "points", 6)));
        mockMvc.perform(get("/api/education/sports/leagues/2/standings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].points").value(6));

        when(ecosystemService.networkPosts(any(), any())).thenReturn(List.of(Map.of("id", 12, "title", "Science Expo")));
        mockMvc.perform(get("/api/education/network/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Science Expo"));

        when(careerService.analytics(any(), eq(1L))).thenReturn(Map.of("students", Map.of("admitted", 42)));
        mockMvc.perform(get("/api/education/institutions/1/reports/analytics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students.admitted").value(42));

        when(buddyService.ask(any(), eq(1L), eq(5L), anyMap())).thenReturn(Map.of("answer", "Focus on algebra chapter 3."));
        mockMvc.perform(post("/api/education/institutions/1/students/5/buddy")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"What should I revise?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Focus on algebra chapter 3."));

        when(adminService.enquiries(any(), eq(1L))).thenReturn(List.of(Map.of("id", 15, "applicant_name", "Aarav")));
        mockMvc.perform(get("/api/education/institutions/1/enquiries"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].applicant_name").value("Aarav"));

        when(studentService.issuePickupOtp(any(), eq(1L), eq(5L))).thenReturn(Map.of("studentId", 5, "otp", "123456"));
        mockMvc.perform(post("/api/education/institutions/1/students/5/pickup-otp").with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.otp").value("123456"));

        when(opsService.coPoMappings(any(), eq(1L))).thenReturn(List.of(Map.of("co_code", "CO1", "po_code", "PO1")));
        mockMvc.perform(get("/api/education/institutions/1/co-po-mappings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].co_code").value("CO1"));

        when(ecosystemService.tutors(any(), any())).thenReturn(List.of(Map.of("display_name", "Dr. Rao")));
        mockMvc.perform(get("/api/education/tutors"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].display_name").value("Dr. Rao"));

        when(opsService.reportCardPdf(any(), eq(1L), eq(5L), eq(11L))).thenReturn("%PDF-1.4\n".getBytes());
        mockMvc.perform(get("/api/education/institutions/1/students/5/report-cards/11/pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        when(studentService.syncAttendanceBatch(any(), eq(1L), anyMap())).thenReturn(Map.of("syncedCount", 2));
        mockMvc.perform(post("/api/education/institutions/1/attendance/sync-batch")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"records\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.syncedCount").value(2));

        when(adminService.substitutions(any(), eq(1L))).thenReturn(List.of(Map.of("id", 7)));
        mockMvc.perform(get("/api/education/institutions/1/substitutions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(7));

        when(financeService.dunningRules(any(), eq(1L))).thenReturn(List.of(Map.of("name", "7-Day Grace")));
        mockMvc.perform(get("/api/education/institutions/1/finance/dunning-rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("7-Day Grace"));

        when(careerService.publicEndowments(any())).thenReturn(List.of(Map.of("title", "STEM Scholarship Fund")));
        mockMvc.perform(get("/api/education/endowments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("STEM Scholarship Fund"));

        when(ecosystemService.bridgedSportsTournaments(any(), eq(1L), any())).thenReturn(List.of(Map.of("tournament_name", "Inter-School Cricket Cup", "web_path", "/sports")));
        mockMvc.perform(get("/api/education/institutions/1/sports/tournaments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tournament_name").value("Inter-School Cricket Cup"));

        when(ecosystemService.bridgedCommunityEvents(any(), eq(1L), any())).thenReturn(List.of(Map.of("title", "Annual Day 2026", "web_path", "/events")));
        mockMvc.perform(get("/api/education/institutions/1/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Annual Day 2026"));

        when(adminService.publicInstitutionByCode("MHS")).thenReturn(Map.of("code", "MHS", "name", "Mana High School"));
        mockMvc.perform(get("/api/education/public/institutions/MHS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Mana High School"));

        when(adminService.promotions(any(), eq(1L))).thenReturn(List.of(Map.of("action", "PROMOTED")));
        mockMvc.perform(get("/api/education/institutions/1/promotions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("PROMOTED"));

        when(opsService.courseObeAttainment(any(), eq(1L), eq(8L), any(), eq(60.0))).thenReturn(Map.of("directAttainmentLevel", 3));
        mockMvc.perform(get("/api/education/institutions/1/courses/8/obe-attainment"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.directAttainmentLevel").value(3));

        when(opsService.questionPaperPdf(any(), eq(1L), eq(50L), any(), any())).thenReturn("%PDF-1.4\n".getBytes());
        mockMvc.perform(get("/api/education/institutions/1/examinations/50/question-paper/pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        when(campusService.boardingLogs(any(), eq(1L), any(), any())).thenReturn(List.of(Map.of("event_type", "BOARDED")));
        mockMvc.perform(get("/api/education/institutions/1/campus/transport/boarding-logs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].event_type").value("BOARDED"));

        when(financeService.checkoutOptions(any(), eq(1L))).thenReturn(Map.of("primaryGateway", "CASHFREE"));
        mockMvc.perform(get("/api/education/institutions/1/finance/checkout-options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.primaryGateway").value("CASHFREE"));

        when(adminService.publicInstitutionMicrosite("MHS")).thenReturn(Map.of("applyPath", "/education/apply/MHS"));
        mockMvc.perform(get("/api/education/public/institutions/MHS/microsite"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applyPath").value("/education/apply/MHS"));

        when(adminService.institutionModules(any(), eq(1L))).thenReturn(Map.of("planCode", "CAMPUS_PRO"));
        mockMvc.perform(get("/api/education/institutions/1/modules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planCode").value("CAMPUS_PRO"));

        when(studentService.diaryEntries(any(), eq(1L), any(), any())).thenReturn(List.of(Map.of("title", "Homework Note")));
        mockMvc.perform(get("/api/education/institutions/1/diary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Homework Note"));

        when(ecosystemService.eventTicketCategories(any(), eq(1L), eq(77L))).thenReturn(List.of(Map.of("name", "VIP Pass")));
        mockMvc.perform(get("/api/education/institutions/1/events/77/ticket-categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("VIP Pass"));

        when(ecosystemService.eventGallery(any(), eq(1L), eq(77L))).thenReturn(List.of(Map.of("album_name", "Annual Day")));
        mockMvc.perform(get("/api/education/institutions/1/events/77/gallery"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].album_name").value("Annual Day"));

        when(opsService.seatingAllocations(any(), eq(1L), eq(50L))).thenReturn(List.of(Map.of("room_number", "Hall-A", "seat_number", "S01")));
        mockMvc.perform(get("/api/education/institutions/1/examinations/50/seating"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].room_number").value("Hall-A"));

        when(opsService.seatingChartPdf(any(), eq(1L), eq(50L))).thenReturn("%PDF-1.4\n".getBytes());
        mockMvc.perform(get("/api/education/institutions/1/examinations/50/seating/pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        when(careerService.analyticsTrends(any(), eq(1L), eq(30))).thenReturn(Map.of("days", 30));
        mockMvc.perform(get("/api/education/institutions/1/reports/trends"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(30));

        when(ecosystemService.moderationReports(any(), eq(1L), any())).thenReturn(List.of(Map.of("target_type", "NETWORK_POST", "status", "OPEN")));
        mockMvc.perform(get("/api/education/institutions/1/moderation/reports"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].target_type").value("NETWORK_POST"));

        when(opsService.teacherTimetable(any(), eq(1L), eq(10L), any())).thenReturn(Map.of("teacherUserId", 10L, "totalPeriods", 3));
        mockMvc.perform(get("/api/education/institutions/1/teachers/10/timetable"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPeriods").value(3));

        when(campusService.hostelLeaves(any(), eq(1L), any(), any())).thenReturn(List.of(Map.of("id", 5, "leave_type", "OUTING")));
        mockMvc.perform(get("/api/education/institutions/1/campus/hostel/leaves"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].leave_type").value("OUTING"));

        when(studentService.idCardPdf(any(), eq(1L), eq(7L))).thenReturn("%PDF-1.4\n".getBytes());
        mockMvc.perform(get("/api/education/institutions/1/students/7/id-cards/pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        when(campusService.payslipPdf(any(), eq(1L), eq(12L), eq(81L))).thenReturn("%PDF-1.4\n".getBytes());
        mockMvc.perform(get("/api/education/institutions/1/campus/payroll-runs/12/lines/81/pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        when(studentService.attendanceAudit(any(), eq(1L), eq(7L))).thenReturn(List.of(Map.of("previous_status", "ABSENT", "new_status", "PRESENT", "reason", "Late slip")));
        mockMvc.perform(get("/api/education/institutions/1/students/7/attendance/audit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].previous_status").value("ABSENT"));

        when(studentService.documentVersions(any(), eq(1L), eq(7L), eq(15L))).thenReturn(List.of(Map.of("id", 15, "version_number", 2, "is_latest", true)));
        mockMvc.perform(get("/api/education/institutions/1/students/7/documents/15/versions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].version_number").value(2));

        when(studentService.documentAudit(any(), eq(1L), eq(7L))).thenReturn(List.of(Map.of("id", 1, "action", "DOWNLOAD")));
        mockMvc.perform(get("/api/education/institutions/1/students/7/documents/audit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("DOWNLOAD"));

        when(studentService.recordDocumentDownload(any(), eq(1L), eq(15L))).thenReturn(Map.of("documentId", 15, "downloadAudited", true));
        mockMvc.perform(post("/api/education/institutions/1/documents/15/download").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.downloadAudited").value(true));

        when(studentService.studentLifecycle(any(), eq(1L), eq(7L))).thenReturn(Map.of("student", Map.of("id", 7, "status", "GRADUATED"), "stages", List.of(Map.of("stage", "ADMISSION"))));
        mockMvc.perform(get("/api/education/institutions/1/students/7/lifecycle"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stages[0].stage").value("ADMISSION"));

        when(careerService.exportInstitutionBundle(any(), eq(1L))).thenReturn(Map.of("exportId", 88, "schemaVersion", "mana.education.portability.v1", "recordCount", 12));
        mockMvc.perform(get("/api/education/institutions/1/export-bundle"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schemaVersion").value("mana.education.portability.v1"));
    }
}
