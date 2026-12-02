package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationParentCommunityService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController @RequestMapping("/api/education") @RequiredArgsConstructor
public class EducationParentCommunityController {
    private final EducationParentCommunityService service;
    @PostMapping("/institutions/{institutionId}/parent-groups") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> create(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.create(a,institutionId,b);}
    @GetMapping("/institutions/{institutionId}/parent-groups") public List<Map<String,Object>> groups(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.groups(a,institutionId);}
    @PostMapping("/parent-groups/{groupId}/join") public Map<String,Object> join(@AuthenticationPrincipal UserPrincipal a,@PathVariable long groupId){return service.join(a,groupId);}
    @PostMapping("/parent-groups/{groupId}/posts") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> post(@AuthenticationPrincipal UserPrincipal a,@PathVariable long groupId,@RequestBody Map<String,Object>b){return service.post(a,groupId,b);}
    @GetMapping("/parent-groups/{groupId}/posts") public List<Map<String,Object>> posts(@AuthenticationPrincipal UserPrincipal a,@PathVariable long groupId){return service.posts(a,groupId);}
}
