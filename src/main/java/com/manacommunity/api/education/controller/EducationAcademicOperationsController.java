package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationAcademicOperationsService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
public class EducationAcademicOperationsController {
    private final EducationAcademicOperationsService service;

    @PostMapping("/institutions/{institutionId}/timetable-entries") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createTimetable(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.createTimetable(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/sections/{sectionId}/timetable")
    public List<Map<String,Object>> timetable(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId,@RequestParam(required=false)Long academicYearId){return service.timetable(actor,institutionId,sectionId,academicYearId);}
    @GetMapping("/institutions/{institutionId}/teachers/{teacherUserId}/timetable")
    public Map<String,Object> teacherTimetable(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long teacherUserId,@RequestParam(required=false)Long academicYearId){return service.teacherTimetable(actor,institutionId,teacherUserId,academicYearId);}
    @DeleteMapping("/institutions/{institutionId}/timetable-entries/{entryId}")
    public Map<String,Object> deactivateTimetable(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long entryId){return service.deactivateTimetable(actor,institutionId,entryId);}
    @PostMapping("/institutions/{institutionId}/timetable-entries/{entryId}/attendance")
    public List<Map<String,Object>> recordClassAttendance(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long entryId,@RequestBody Map<String,Object>body){return service.recordClassAttendance(actor,institutionId,entryId,body);}
    @GetMapping("/institutions/{institutionId}/timetable-entries/{entryId}/attendance")
    public List<Map<String,Object>> classAttendance(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long entryId,@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date){return service.classAttendance(actor,institutionId,entryId,date);}

    @PostMapping("/institutions/{institutionId}/sections/{sectionId}/homework") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createHomework(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId,@RequestBody Map<String,Object>body){body.put("sectionId",sectionId);return service.createLearningTask(actor,institutionId,"HOMEWORK",body);}
    @GetMapping("/institutions/{institutionId}/sections/{sectionId}/homework")
    public List<Map<String,Object>> homework(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId){return service.learningTasks(actor,institutionId,sectionId,"HOMEWORK");}
    @PostMapping("/institutions/{institutionId}/sections/{sectionId}/assignments") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createAssignment(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId,@RequestBody Map<String,Object>body){body.put("sectionId",sectionId);return service.createLearningTask(actor,institutionId,"ASSIGNMENT",body);}
    @GetMapping("/institutions/{institutionId}/sections/{sectionId}/assignments")
    public List<Map<String,Object>> assignments(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId){return service.learningTasks(actor,institutionId,sectionId,"ASSIGNMENT");}
    @PostMapping("/institutions/{institutionId}/learning-tasks/{taskId}/students/{studentId}/submissions") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> submitLearningTask(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long taskId,@PathVariable long studentId,@RequestBody Map<String,Object>body){return service.submitLearningTask(actor,institutionId,taskId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/learning-tasks/{taskId}/submissions")
    public List<Map<String,Object>> submissions(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long taskId){return service.submissions(actor,institutionId,taskId);}
    @PostMapping("/institutions/{institutionId}/submissions/{submissionId}/grade")
    public Map<String,Object> gradeSubmission(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long submissionId,@RequestBody Map<String,Object>body){return service.gradeSubmission(actor,institutionId,submissionId,body);}

    @PostMapping("/institutions/{institutionId}/examinations") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createExamination(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.createExamination(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/sections/{sectionId}/examinations")
    public List<Map<String,Object>> examinations(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId,@RequestParam(required=false)Long academicYearId){return service.examinations(actor,institutionId,sectionId,academicYearId);}
    @PatchMapping("/institutions/{institutionId}/examinations/{examId}/status")
    public Map<String,Object> examinationStatus(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId,@RequestBody Map<String,Object>body){return service.examinationStatus(actor,institutionId,examId,body.getOrDefault("status","").toString());}
    @PutMapping("/institutions/{institutionId}/examinations/{examId}/students/{studentId}/marks")
    public Map<String,Object> recordExamMark(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId,@PathVariable long studentId,@RequestBody Map<String,Object>body){return service.recordExamMark(actor,institutionId,examId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/examinations/{examId}/marks")
    public List<Map<String,Object>> examMarks(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId){return service.examMarks(actor,institutionId,examId);}
    @PostMapping("/institutions/{institutionId}/grading-scales") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createGradingScale(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.createGradingScale(actor,institutionId,body);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/report-cards/generate") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> generateReportCard(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object>body){return service.generateReportCard(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/report-cards")
    public List<Map<String,Object>> reportCards(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.reportCards(actor,institutionId,studentId);}
    @PostMapping("/institutions/{institutionId}/report-cards/{reportId}/publish")
    public Map<String,Object> publishReportCard(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long reportId){return service.publishReportCard(actor,institutionId,reportId);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/certificates") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> issueCertificate(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object>body){return service.issueCertificate(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/certificates")
    public List<Map<String,Object>> certificates(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.certificates(actor,institutionId,studentId);}
    @PostMapping("/institutions/{institutionId}/certificates/{certificateId}/revoke")
    public Map<String,Object> revokeCertificate(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long certificateId){return service.revokeCertificate(actor,institutionId,certificateId);}
    @GetMapping("/certificates/verify/{token}")
    public Map<String,Object> verifyCertificate(@AuthenticationPrincipal UserPrincipal actor,@PathVariable String token){return service.verifyCertificate(actor,token);}

    @PostMapping("/institutions/{institutionId}/virtual-classrooms") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createVirtualClass(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.createVirtualClass(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/sections/{sectionId}/virtual-classrooms")
    public List<Map<String,Object>> virtualClasses(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId){return service.virtualClasses(actor,institutionId,sectionId);}

    @PostMapping("/institutions/{institutionId}/question-bank") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createQuestion(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.createQuestion(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/courses/{courseId}/question-bank")
    public List<Map<String,Object>> questionBank(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long courseId){return service.questionBank(actor,institutionId,courseId);}

    @PostMapping("/institutions/{institutionId}/lesson-plans") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createLessonPlan(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.createLessonPlan(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/sections/{sectionId}/lesson-plans")
    public List<Map<String,Object>> lessonPlans(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId){return service.lessonPlans(actor,institutionId,sectionId);}
    @PatchMapping("/institutions/{institutionId}/lesson-plans/{planId}/status")
    public Map<String,Object> lessonPlanStatus(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long planId,@RequestBody Map<String,Object>body){return service.lessonPlanStatus(actor,institutionId,planId,body.getOrDefault("status","").toString());}

    @PostMapping("/institutions/{institutionId}/learning-materials") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createLearningMaterial(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.createLearningMaterial(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/sections/{sectionId}/learning-materials")
    public List<Map<String,Object>> learningMaterials(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId){return service.learningMaterials(actor,institutionId,sectionId);}

    @PostMapping("/institutions/{institutionId}/quizzes") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createQuiz(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.createQuiz(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/sections/{sectionId}/quizzes")
    public List<Map<String,Object>> quizzes(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId){return service.quizzes(actor,institutionId,sectionId);}
    @PostMapping("/institutions/{institutionId}/quizzes/{quizId}/questions") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addQuizQuestion(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long quizId,@RequestBody Map<String,Object>body){return service.addQuizQuestion(actor,institutionId,quizId,body);}
    @GetMapping("/institutions/{institutionId}/quizzes/{quizId}/questions")
    public List<Map<String,Object>> quizQuestions(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long quizId){return service.quizQuestions(actor,institutionId,quizId);}
    @PostMapping("/institutions/{institutionId}/quizzes/{quizId}/students/{studentId}/attempts") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> submitQuizAttempt(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long quizId,@PathVariable long studentId,@RequestBody Map<String,Object>body){return service.submitQuizAttempt(actor,institutionId,quizId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/quizzes/{quizId}/attempts")
    public List<Map<String,Object>> quizAttempts(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long quizId){return service.quizAttempts(actor,institutionId,quizId);}

    @PostMapping("/institutions/{institutionId}/courses/{courseId}/outcomes") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createCourseOutcome(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long courseId,@RequestBody Map<String,Object>body){return service.createCourseOutcome(actor,institutionId,courseId,body);}
    @GetMapping("/institutions/{institutionId}/courses/{courseId}/outcomes")
    public List<Map<String,Object>> courseOutcomes(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long courseId){return service.courseOutcomes(actor,institutionId,courseId);}
    @PostMapping("/institutions/{institutionId}/program-outcomes") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createProgramOutcome(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.createProgramOutcome(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/program-outcomes")
    public List<Map<String,Object>> programOutcomes(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.programOutcomes(actor,institutionId);}
    @PostMapping("/institutions/{institutionId}/co-po-mappings") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> mapCoPo(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object>body){return service.mapCoPo(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/co-po-mappings")
    public List<Map<String,Object>> coPoMappings(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.coPoMappings(actor,institutionId);}

    @PostMapping("/institutions/{institutionId}/examinations/{examId}/hall-tickets") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> issueHallTicket(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId,@RequestBody Map<String,Object>body){return service.issueHallTicket(actor,institutionId,examId,body);}
    @GetMapping("/institutions/{institutionId}/examinations/{examId}/hall-tickets")
    public List<Map<String,Object>> hallTickets(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId){return service.hallTickets(actor,institutionId,examId);}
    @PostMapping("/institutions/{institutionId}/examinations/{examId}/reevaluations") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> requestReevaluation(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId,@RequestBody Map<String,Object>body){return service.requestReevaluation(actor,institutionId,examId,body);}
    @GetMapping("/institutions/{institutionId}/examinations/{examId}/reevaluations")
    public List<Map<String,Object>> reevaluations(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId){return service.reevaluations(actor,institutionId,examId);}
    @PostMapping("/institutions/{institutionId}/reevaluations/{revId}/review")
    public Map<String,Object> reviewReevaluation(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long revId,@RequestBody Map<String,Object>body){return service.reviewReevaluation(actor,institutionId,revId,body);}

    @GetMapping("/institutions/{institutionId}/students/{studentId}/report-cards/{reportId}/export")
    public Map<String,Object> exportReportCard(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@PathVariable long reportId){return service.exportReportCard(actor,institutionId,studentId,reportId);}
    @GetMapping("/institutions/{institutionId}/certificates/{certificateId}/export")
    public Map<String,Object> exportCertificate(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long certificateId){return service.exportCertificate(actor,institutionId,certificateId);}

    @GetMapping(value="/institutions/{institutionId}/students/{studentId}/report-cards/{reportId}/pdf", produces=org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public org.springframework.http.ResponseEntity<byte[]> reportCardPdf(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@PathVariable long reportId){
        return org.springframework.http.ResponseEntity.ok().header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"report-card-"+reportId+".pdf\"").body(service.reportCardPdf(actor,institutionId,studentId,reportId));
    }
    @GetMapping(value="/institutions/{institutionId}/students/{studentId}/certificates/{certificateId}/pdf", produces=org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public org.springframework.http.ResponseEntity<byte[]> certificatePdf(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@PathVariable long certificateId){
        return org.springframework.http.ResponseEntity.ok().header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"certificate-"+certificateId+".pdf\"").body(service.certificatePdf(actor,institutionId,studentId,certificateId));
    }
    @GetMapping(value="/institutions/{institutionId}/hall-tickets/{hallTicketId}/pdf", produces=org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public org.springframework.http.ResponseEntity<byte[]> hallTicketPdf(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long hallTicketId){
        return org.springframework.http.ResponseEntity.ok().header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"hall-ticket-"+hallTicketId+".pdf\"").body(service.hallTicketPdf(actor,institutionId,hallTicketId));
    }

    @PostMapping("/institutions/{institutionId}/courses/{courseId}/draft-mcqs")
    public Map<String,Object> draftMcqs(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long courseId,@RequestBody Map<String,Object>body){return service.draftMcqs(actor,institutionId,courseId,body);}
    @PostMapping("/institutions/{institutionId}/courses/{courseId}/draft-lesson-plan")
    public Map<String,Object> draftLessonPlan(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long courseId,@RequestBody Map<String,Object>body){return service.draftLessonPlan(actor,institutionId,courseId,body);}

    @GetMapping("/institutions/{institutionId}/courses/{courseId}/obe-attainment")
    public Map<String,Object> obeAttainment(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long courseId,@RequestParam(required=false) Long academicYearId,@RequestParam(defaultValue="60") double targetPercent){return service.courseObeAttainment(actor,institutionId,courseId,academicYearId,targetPercent);}

    @PostMapping("/institutions/{institutionId}/examinations/{examId}/invigilators") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> assignInvigilator(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId,@RequestBody Map<String,Object>body){return service.assignInvigilator(actor,institutionId,examId,body);}
    @GetMapping("/institutions/{institutionId}/examinations/{examId}/invigilators")
    public List<Map<String,Object>> invigilators(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId){return service.invigilators(actor,institutionId,examId);}
    @DeleteMapping("/institutions/{institutionId}/examinations/{examId}/invigilators/{invigilatorId}")
    public Map<String,Object> removeInvigilator(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId,@PathVariable long invigilatorId){return service.removeInvigilator(actor,institutionId,examId,invigilatorId);}

    @GetMapping(value="/institutions/{institutionId}/examinations/{examId}/question-paper/pdf", produces=org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public org.springframework.http.ResponseEntity<byte[]> questionPaperPdf(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId,@RequestParam(required=false) List<Long> questionIds,@RequestParam(required=false) Integer limit){
        return org.springframework.http.ResponseEntity.ok().header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"question-paper-"+examId+".pdf\"").body(service.questionPaperPdf(actor,institutionId,examId,questionIds,limit));
    }
    @GetMapping(value="/institutions/{institutionId}/sections/{sectionId}/consolidated-marks/pdf", produces=org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public org.springframework.http.ResponseEntity<byte[]> consolidatedMarksPdf(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long sectionId,@RequestParam(required=false) Long academicYearId){
        return org.springframework.http.ResponseEntity.ok().header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"consolidated-marks-section-"+sectionId+".pdf\"").body(service.consolidatedMarksPdf(actor,institutionId,sectionId,academicYearId));
    }

    @PostMapping("/institutions/{institutionId}/examinations/{examId}/seating/auto-assign") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> autoAssignSeating(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId,@RequestBody(required=false) Map<String,Object>body){return service.autoAssignSeating(actor,institutionId,examId,body==null?Map.of():body);}
    @GetMapping("/institutions/{institutionId}/examinations/{examId}/seating")
    public List<Map<String,Object>> seatingAllocations(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId){return service.seatingAllocations(actor,institutionId,examId);}
    @GetMapping(value="/institutions/{institutionId}/examinations/{examId}/seating/pdf", produces=org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public org.springframework.http.ResponseEntity<byte[]> seatingChartPdf(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId){
        return org.springframework.http.ResponseEntity.ok().header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"exam-seating-"+examId+".pdf\"").body(service.seatingChartPdf(actor,institutionId,examId));
    }

    @PostMapping("/institutions/{institutionId}/examinations/{examId}/omr-evaluate")
    public Map<String,Object> evaluateOmrBatch(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long examId,@RequestBody Map<String,Object>body){return service.evaluateOmrBatch(actor,institutionId,examId,body);}
    @PostMapping("/institutions/{institutionId}/students/{studentId}/report-cards/{reportId}/explain")
    public Map<String,Object> explainReportCard(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@PathVariable long reportId,@RequestBody(required=false) Map<String,Object>body){return service.explainReportCard(actor,institutionId,studentId,reportId,body);}
}
