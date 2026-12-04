package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationCareerService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class EducationCareerController {
    private final EducationCareerService service;

    @PutMapping("/api/education/institutions/{institutionId}/students/{studentId}/account")
    public Map<String,Object> linkStudentAccount(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object>b){return service.linkStudentAccount(a,institutionId,studentId,b);}

    @PostMapping("/api/education/institutions/{institutionId}/students/{studentId}/alumni") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addAlumnus(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object>b){return service.addAlumnus(a,institutionId,studentId,b);}
    @GetMapping("/api/education/institutions/{institutionId}/alumni")
    public List<Map<String,Object>> alumni(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.alumni(a,institutionId);}
    @PatchMapping("/api/education/alumni/{profileId}")
    public Map<String,Object> updateAlumni(@AuthenticationPrincipal UserPrincipal a,@PathVariable long profileId,@RequestBody Map<String,Object>b){return service.updateAlumniProfile(a,profileId,b);}
    @GetMapping("/api/education/alumni/network")
    public List<Map<String,Object>> alumniNetwork(@AuthenticationPrincipal UserPrincipal a){return service.network(a);}
    @PostMapping("/api/education/alumni/{profileId}/connections") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> connect(@AuthenticationPrincipal UserPrincipal a,@PathVariable long profileId,@RequestBody Map<String,Object>b){return service.connectAlumni(a,profileId,b);}
    @PostMapping("/api/education/alumni/connections/{connectionId}/review")
    public Map<String,Object> reviewConnection(@AuthenticationPrincipal UserPrincipal a,@PathVariable long connectionId,@RequestBody Map<String,Object>b){return service.reviewConnection(a,connectionId,String.valueOf(b.get("status")).toUpperCase());}

    @PostMapping("/api/education/institutions/{institutionId}/placement/employers") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> employer(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createEmployer(a,institutionId,b);}
    @PostMapping("/api/education/institutions/{institutionId}/placement/jobs") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> job(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createJob(a,institutionId,b);}
    @PatchMapping("/api/education/institutions/{institutionId}/placement/jobs/{jobId}/status")
    public Map<String,Object> jobStatus(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long jobId,@RequestBody Map<String,Object>b){return service.jobStatus(a,institutionId,jobId,String.valueOf(b.get("status")));}
    @GetMapping("/api/education/institutions/{institutionId}/placement/jobs")
    public List<Map<String,Object>> jobs(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.jobs(a,institutionId);}
    @PostMapping("/api/education/institutions/{institutionId}/placement/jobs/{jobId}/students/{studentId}/applications") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> apply(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long jobId,@PathVariable long studentId,@RequestBody Map<String,Object>b){return service.apply(a,institutionId,jobId,studentId,b);}
    @GetMapping("/api/education/institutions/{institutionId}/students/{studentId}/placement-applications")
    public List<Map<String,Object>> myApplications(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long studentId){return service.myApplications(a,institutionId,studentId);}
    @GetMapping("/api/education/institutions/{institutionId}/placement/jobs/{jobId}/applications")
    public List<Map<String,Object>> applications(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long jobId){return service.applications(a,institutionId,jobId);}
    @PatchMapping("/api/education/institutions/{institutionId}/placement/applications/{applicationId}/status")
    public Map<String,Object> applicationStatus(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long applicationId,@RequestBody Map<String,Object>b){return service.applicationStatus(a,institutionId,applicationId,String.valueOf(b.get("status")),b);}
    @GetMapping("/api/education/institutions/{institutionId}/reports/overview")
    public Map<String,Object> overview(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.overview(a,institutionId);}
    @GetMapping("/api/education/institutions/{institutionId}/reports/analytics")
    public Map<String,Object> analytics(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.analytics(a,institutionId);}
    @GetMapping("/api/education/institutions/{institutionId}/reports/trends")
    public Map<String,Object> analyticsTrends(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestParam(defaultValue="30") int days){return service.analyticsTrends(a,institutionId,days);}
    @GetMapping("/api/education/institutions/{institutionId}/export-bundle")
    public Map<String,Object> exportInstitutionBundle(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.exportInstitutionBundle(a,institutionId);}

    @PostMapping("/api/education/institutions/{institutionId}/alumni/{alumniProfileId}/mentorships") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> requestMentorship(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long alumniProfileId,@RequestBody Map<String,Object>b){return service.requestMentorship(a,institutionId,alumniProfileId,b);}
    @GetMapping("/api/education/institutions/{institutionId}/mentorships")
    public List<Map<String,Object>> mentorships(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.mentorships(a,institutionId);}
    @PatchMapping("/api/education/institutions/{institutionId}/mentorships/{mentorshipId}/status")
    public Map<String,Object> updateMentorshipStatus(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long mentorshipId,@RequestBody Map<String,Object>b){return service.updateMentorshipStatus(a,institutionId,mentorshipId,b);}

    @PostMapping("/api/education/institutions/{institutionId}/endowments") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createEndowment(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createEndowment(a,institutionId,b);}
    @GetMapping("/api/education/institutions/{institutionId}/endowments")
    public List<Map<String,Object>> endowments(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.endowments(a,institutionId);}
    @GetMapping("/api/education/endowments")
    public List<Map<String,Object>> publicEndowments(@AuthenticationPrincipal UserPrincipal a){return service.publicEndowments(a);}
    @PostMapping("/api/education/endowments/{campaignId}/pledge") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> pledgeEndowment(@AuthenticationPrincipal UserPrincipal a,@PathVariable long campaignId,@RequestBody Map<String,Object>b){return service.pledgeEndowment(a,campaignId,b);}
    @GetMapping("/api/education/institutions/{institutionId}/endowments/{campaignId}/pledges")
    public List<Map<String,Object>> endowmentPledges(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long campaignId){return service.endowmentPledges(a,institutionId,campaignId);}
}
