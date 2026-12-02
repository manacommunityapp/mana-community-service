package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationBuddyService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController @RequestMapping("/api/education") @RequiredArgsConstructor
public class EducationBuddyController {
    private final EducationBuddyService service;
    @PostMapping("/institutions/{institutionId}/students/{studentId}/buddy")
    public Map<String,Object> ask(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object>body){return service.ask(actor,institutionId,studentId,body);}
}
