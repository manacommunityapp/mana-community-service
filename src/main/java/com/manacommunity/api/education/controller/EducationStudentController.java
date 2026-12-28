package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationStudentService;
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
public class EducationStudentController {
    private final EducationStudentService service;

    @GetMapping("/institutions/{institutionId}/students/{studentId}")
    public Map<String,Object> profile(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.profile(actor,institutionId,studentId);}

    @PatchMapping("/institutions/{institutionId}/students/{studentId}")
    public Map<String,Object> updateProfile(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.updateProfile(actor,institutionId,studentId,body);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/guardians") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addGuardian(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.addGuardian(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/guardians")
    public List<Map<String,Object>> guardians(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.guardians(actor,institutionId,studentId);}
    @PostMapping("/institutions/{institutionId}/students/{studentId}/guardians/{guardianId}/consent")
    public Map<String,Object> guardianConsent(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@PathVariable long guardianId,@RequestBody Map<String,Object> body){return service.guardianConsent(actor,institutionId,studentId,guardianId,body.getOrDefault("decision","").toString());}
    @GetMapping("/parents/me/children")
    public List<Map<String,Object>> children(@AuthenticationPrincipal UserPrincipal actor){return service.children(actor);}
    @GetMapping("/parents/me/children/{studentId}/attendance")
    public List<Map<String,Object>> childAttendance(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long studentId){return service.childAttendance(actor,studentId);}
    @GetMapping("/parents/me/children/{studentId}/academics")
    public List<Map<String,Object>> childAcademics(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long studentId){return service.childAcademics(actor,studentId);}
    @GetMapping("/parents/me/children/{studentId}/fees")
    public Map<String,Object> childFees(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long studentId){return service.childFees(actor,studentId);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/id-cards") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> issueIdCard(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.issueIdCard(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/id-cards")
    public Map<String,Object> idCard(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.idCard(actor,institutionId,studentId);}
    @GetMapping(value="/institutions/{institutionId}/students/{studentId}/id-cards/pdf", produces=org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public org.springframework.http.ResponseEntity<byte[]> idCardPdf(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"student-id-card-"+studentId+".pdf\"")
                .body(service.idCardPdf(actor,institutionId,studentId));
    }
    @DeleteMapping("/institutions/{institutionId}/students/{studentId}/id-cards")
    public Map<String,Object> revokeIdCard(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.revokeIdCard(actor,institutionId,studentId);}
    @GetMapping("/id-cards/verify/{token}")
    public Map<String,Object> verifyIdCard(@AuthenticationPrincipal UserPrincipal actor,@PathVariable String token){return service.verifyIdCard(actor,token);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/documents") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> attachDocument(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.attachDocument(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/documents")
    public List<Map<String,Object>> documents(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.documents(actor,institutionId,studentId);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/documents/{documentId}/versions")
    public List<Map<String,Object>> documentVersions(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@PathVariable long documentId){return service.documentVersions(actor,institutionId,studentId,documentId);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/documents/audit")
    public List<Map<String,Object>> documentAudit(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.documentAudit(actor,institutionId,studentId);}
    @PostMapping("/institutions/{institutionId}/documents/{documentId}/download")
    public Map<String,Object> recordDocumentDownload(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long documentId){return service.recordDocumentDownload(actor,institutionId,documentId);}
    @PostMapping("/institutions/{institutionId}/documents/{documentId}/review")
    public Map<String,Object> reviewDocument(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long documentId,@RequestBody Map<String,Object> body){return service.reviewDocument(actor,institutionId,documentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/lifecycle")
    public Map<String,Object> studentLifecycle(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.studentLifecycle(actor,institutionId,studentId);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/attendance") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> recordAttendance(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.recordAttendance(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/attendance")
    public List<Map<String,Object>> attendance(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.attendance(actor,institutionId,studentId);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/attendance/audit")
    public List<Map<String,Object>> attendanceAudit(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.attendanceAudit(actor,institutionId,studentId);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/academic-records") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addAcademicRecord(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.addAcademicRecord(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/academic-records")
    public List<Map<String,Object>> academicHistory(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.academicHistory(actor,institutionId,studentId);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/parent-messages") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> sendParentMessage(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.sendParentMessage(actor,institutionId,studentId,body);}
    @GetMapping("/parents/me/inbox")
    public List<Map<String,Object>> parentInbox(@AuthenticationPrincipal UserPrincipal actor){return service.parentInbox(actor);}
    @PostMapping("/parents/me/messages") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> sendParentReply(@AuthenticationPrincipal UserPrincipal actor,@RequestBody Map<String,Object> body){return service.sendParentReply(actor,body);}
    @GetMapping("/institutions/{institutionId}/parent-messages/inbox")
    public List<Map<String,Object>> staffInbox(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.staffInbox(actor,institutionId);}
    @PostMapping("/parent-messages/{messageId}/read")
    public Map<String,Object> markMessageRead(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long messageId){return service.markMessageRead(actor,messageId);}

    @GetMapping("/institutions/{institutionId}/students/{studentId}/transfer-history")
    public List<Map<String,Object>> transferHistory(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.transferHistory(actor,institutionId,studentId);}

    @PutMapping("/institutions/{institutionId}/students/{studentId}/medical")
    public Map<String,Object> upsertMedical(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.upsertMedical(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/medical")
    public Map<String,Object> medical(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.medical(actor,institutionId,studentId);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/preschool-logs") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> logPreschool(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.recordPreschoolLog(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/preschool-logs")
    public List<Map<String,Object>> preschoolLogs(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.preschoolLogs(actor,institutionId,studentId);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/pickup-otp") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> issuePickupOtp(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.issuePickupOtp(actor,institutionId,studentId);}
    @PostMapping("/institutions/{institutionId}/students/{studentId}/pickup-otp/verify")
    public Map<String,Object> verifyPickupOtp(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.verifyPickupOtp(actor,institutionId,studentId,body);}

    @PostMapping("/institutions/{institutionId}/attendance/sync-batch")
    public Map<String,Object> syncAttendanceBatch(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.syncAttendanceBatch(actor,institutionId,body);}

    @PutMapping("/institutions/{institutionId}/students/{studentId}/safety-controls")
    public Map<String,Object> upsertSafetyControls(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.upsertSafetyControls(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/safety-controls")
    public Map<String,Object> safetyControls(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.safetyControls(actor,institutionId,studentId);}

    @PostMapping("/institutions/{institutionId}/students/{studentId}/pickup-delegates") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addPickupDelegate(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.addPickupDelegate(actor,institutionId,studentId,body);}
    @GetMapping("/institutions/{institutionId}/students/{studentId}/pickup-delegates")
    public List<Map<String,Object>> pickupDelegates(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.pickupDelegates(actor,institutionId,studentId);}
    @DeleteMapping("/institutions/{institutionId}/students/{studentId}/pickup-delegates/{delegateId}")
    public Map<String,Object> revokePickupDelegate(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@PathVariable long delegateId){return service.revokePickupDelegate(actor,institutionId,studentId,delegateId);}

    @PostMapping("/institutions/{institutionId}/diary") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createDiaryEntry(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.createDiaryEntry(actor,institutionId,body);}
    @GetMapping("/institutions/{institutionId}/diary")
    public List<Map<String,Object>> diaryEntries(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestParam(required=false) Long sectionId,@RequestParam(required=false) Long studentId){return service.diaryEntries(actor,institutionId,sectionId,studentId);}
    @PostMapping("/institutions/{institutionId}/diary/{entryId}/acknowledge") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> acknowledgeDiaryEntry(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long entryId,@RequestBody Map<String,Object> body){return service.acknowledgeDiaryEntry(actor,institutionId,entryId,body);}
}
