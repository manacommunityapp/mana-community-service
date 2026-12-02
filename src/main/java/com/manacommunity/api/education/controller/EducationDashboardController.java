package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationDashboardService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
public class EducationDashboardController {
    private final EducationDashboardService service;
    @GetMapping("/parents/me/dashboard") public Map<String,Object> parent(@AuthenticationPrincipal UserPrincipal actor){return service.parentDashboard(actor);}
    @GetMapping("/students/me/dashboard") public Map<String,Object> student(@AuthenticationPrincipal UserPrincipal actor){return service.studentDashboard(actor);}
    @GetMapping("/notifications/me") public List<Map<String,Object>> inbox(@AuthenticationPrincipal UserPrincipal actor,@RequestParam(defaultValue="30") int limit){return service.inbox(actor,limit);}
    @PostMapping("/notifications/{notificationId}/read") public Map<String,Object> read(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long notificationId){return service.markRead(actor,notificationId);}
}
