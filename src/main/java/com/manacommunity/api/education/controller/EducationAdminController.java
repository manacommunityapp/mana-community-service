package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationAdminService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
public class EducationAdminController {
    private final EducationAdminService service;

    @PostMapping("/institutions")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> onboard(@AuthenticationPrincipal UserPrincipal actor,@RequestBody Map<String,Object> body){return service.onboard(actor,body);}
    @GetMapping("/institutions")
    public List<Map<String,Object>> institutions(@AuthenticationPrincipal UserPrincipal actor){return service.institutions(actor);}
    @GetMapping("/institutions/{institutionId}")
    public Map<String,Object> institution(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.institution(actor,institutionId);}

    @GetMapping("/institutions/{institutionId}/{resource:branches|members|academic-years|departments|courses|classes|sections|students|enrollments|curricula|calendar|teacher-allocations|verification}")
    public List<Map<String,Object>> list(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable String resource){return service.list(actor,institutionId,resource);}

    @PostMapping("/institutions/{institutionId}/branches") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> branch(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.addBranch(actor,institutionId,body);}
    @PostMapping("/institutions/{institutionId}/members") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> member(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.addMember(actor,institutionId,body);}
    @PostMapping("/institutions/{institutionId}/verification") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> submitVerification(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.submitVerification(actor,institutionId,body);}
    @PostMapping("/institutions/{institutionId}/verification/{verificationId}/review")
    public Map<String,Object> reviewVerification(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long verificationId,@RequestBody Map<String,Object> body){return service.reviewVerification(actor,institutionId,verificationId,body);}
    @GetMapping("/institutions/{institutionId}/verification/{verificationId}/evidence")
    public List<Map<String,Object>> verificationEvidence(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long verificationId){return service.verificationEvidence(actor,institutionId,verificationId);}

    @PostMapping("/institutions/{institutionId}/academic-years/{yearId}/activate")
    public Map<String,Object> activateYear(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long yearId){return service.activateYear(actor,institutionId,yearId);}

    @PatchMapping("/institutions/{institutionId}/{resource:branches|academic-years|students|curricula|calendar}/{recordId}/status")
    public Map<String,Object> changeStatus(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable String resource,@PathVariable long recordId,@RequestBody Map<String,Object> body){return service.changeStatus(actor,institutionId,resource,recordId,body);}

    @PostMapping("/institutions/{institutionId}/{resource:academic-years|departments|courses|classes|sections|students|curricula|calendar|teacher-allocations}") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable String resource,@RequestBody Map<String,Object> body){return service.create(actor,institutionId,resource,body);}
    @PostMapping("/institutions/{institutionId}/students/{studentId}/admit") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> admit(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.admit(actor,institutionId,studentId,body);}
    @PostMapping("/institutions/{institutionId}/students/{studentId}/transfer") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> transfer(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.transfer(actor,institutionId,studentId,body);}
    @PostMapping("/institutions/{institutionId}/curricula/{curriculumId}/syllabus-units") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addSyllabusUnit(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long curriculumId,@RequestBody Map<String,Object> body){return service.addSyllabusUnit(actor,institutionId,curriculumId,body);}
    @GetMapping("/institutions/{institutionId}/curricula/{curriculumId}/syllabus-units")
    public List<Map<String,Object>> syllabus(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long curriculumId){return service.syllabus(actor,institutionId,curriculumId);}

    @GetMapping("/subscription-plans")
    public List<Map<String,Object>> subscriptionPlans(@AuthenticationPrincipal UserPrincipal actor){return service.subscriptionPlans(actor);}
    @GetMapping("/institutions/{institutionId}/subscription")
    public Map<String,Object> subscription(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.subscription(actor,institutionId);}
    @PutMapping("/institutions/{institutionId}/subscription")
    public Map<String,Object> updateSubscription(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.updateSubscription(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/subscription/invoices")
    public List<Map<String,Object>> subscriptionInvoices(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.subscriptionInvoices(actor,institutionId);}
    @PostMapping("/institutions/{institutionId}/subscription/check-renewals")
    public Map<String,Object> checkRenewals(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.checkSubscriptionRenewals(actor,institutionId);}

    @PostMapping("/institutions/{institutionId}/enquiries") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createEnquiry(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.createEnquiry(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/enquiries")
    public List<Map<String,Object>> enquiries(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.enquiries(actor,institutionId);}
    @PatchMapping("/institutions/{institutionId}/enquiries/{enquiryId}/status")
    public Map<String,Object> updateEnquiryStatus(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long enquiryId,@RequestBody Map<String,Object> body){return service.updateEnquiryStatus(actor,institutionId,enquiryId,body);}

    @PostMapping("/institutions/{institutionId}/merit-lists") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createMeritList(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.createMeritList(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/merit-lists")
    public List<Map<String,Object>> meritLists(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.meritLists(actor,institutionId);}
    @PostMapping("/institutions/{institutionId}/merit-lists/{listId}/entries") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addMeritEntry(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long listId,@RequestBody Map<String,Object> body){return service.addMeritEntry(actor,institutionId,listId,body);}
    @GetMapping("/institutions/{institutionId}/merit-lists/{listId}/entries")
    public List<Map<String,Object>> meritEntries(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long listId){return service.meritEntries(actor,institutionId,listId);}

    @PostMapping("/institutions/{institutionId}/leaves") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createLeave(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.createLeave(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/leaves")
    public List<Map<String,Object>> leaves(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.leaves(actor,institutionId);}
    @PostMapping("/institutions/{institutionId}/leaves/{leaveId}/review")
    public Map<String,Object> reviewLeave(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long leaveId,@RequestBody Map<String,Object> body){return service.reviewLeave(actor,institutionId,leaveId,body);}

    @PostMapping("/institutions/{institutionId}/staff-attendance") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> markStaffAttendance(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.recordStaffAttendance(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/staff-attendance")
    public List<Map<String,Object>> staffAttendance(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.staffAttendance(actor,institutionId);}

    @PostMapping("/institutions/{institutionId}/tickets") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createTicket(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.createTicket(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/tickets")
    public List<Map<String,Object>> tickets(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.tickets(actor,institutionId);}
    @PatchMapping("/institutions/{institutionId}/tickets/{ticketId}/status")
    public Map<String,Object> updateTicketStatus(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long ticketId,@RequestBody Map<String,Object> body){return service.updateTicketStatus(actor,institutionId,ticketId,body);}

    @PostMapping("/institutions/{institutionId}/students/bulk-import") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> bulkImportStudents(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody List<Map<String,Object>> rows){return service.bulkImportStudents(actor,institutionId,rows);}
    @PostMapping(value="/institutions/{institutionId}/students/bulk-import-file", consumes=org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE) @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> bulkImportStudentsFile(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestParam long branchId,@RequestPart("file") org.springframework.web.multipart.MultipartFile file){return service.bulkImportStudentsFile(actor,institutionId,branchId,file);}

    @PostMapping("/institutions/{institutionId}/promotions") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> promoteStudents(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.promoteStudents(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/promotions")
    public List<Map<String,Object>> promotions(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.promotions(actor,institutionId);}

    @GetMapping("/public/institutions")
    public List<Map<String,Object>> publicInstitutions(@RequestParam(required=false) String city, @RequestParam(required=false) String q){return service.listPublicInstitutions(city,q);}
    @GetMapping("/public/institutions/{code}")
    public Map<String,Object> publicInstitution(@PathVariable String code){return service.publicInstitutionByCode(code);}
    @GetMapping("/public/institutions/{code}/microsite")
    public Map<String,Object> publicMicrosite(@PathVariable String code){return service.publicInstitutionMicrosite(code);}
    @PostMapping("/public/institutions/{code}/enquiries") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> submitPublicEnquiry(@PathVariable String code,@RequestBody Map<String,Object> body){return service.submitPublicEnquiry(code,body);}
    @PostMapping("/institutions/{institutionId}/enquiries/{enquiryId}/convert") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> convertEnquiry(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long enquiryId,@RequestBody(required=false) Map<String,Object> body){return service.convertEnquiryToStudent(actor,institutionId,enquiryId,body==null?Map.of():body);}

    @GetMapping("/institutions/{institutionId}/modules")
    public Map<String,Object> institutionModules(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.institutionModules(actor,institutionId);}
    @PutMapping("/institutions/{institutionId}/modules/overrides")
    public Map<String,Object> updateModuleOverrides(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.updateModuleOverrides(actor,institutionId,body);}

    @GetMapping("/institutions/{institutionId}/substitutions/candidates")
    public List<Map<String,Object>> substitutionCandidates(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestParam int dayOfWeek,@RequestParam String startsAt,@RequestParam String endsAt,@RequestParam java.time.LocalDate substitutionDate,@RequestParam(required=false) Long excludeTeacherUserId){return service.substitutionCandidates(actor,institutionId,dayOfWeek,startsAt,endsAt,substitutionDate,excludeTeacherUserId);}
    @PostMapping("/institutions/{institutionId}/substitutions") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> assignSubstitution(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.assignSubstitution(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/substitutions")
    public List<Map<String,Object>> substitutions(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.substitutions(actor,institutionId);}
}
