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
}
