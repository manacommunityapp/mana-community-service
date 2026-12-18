package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.security.EducationPermissionService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Roles, the permission matrix, campus scope and class teachers. */
@RestController
@RequestMapping("/api/education/institutions/{institutionId}/access")
@RequiredArgsConstructor
public class EducationAccessController {
    private final EducationPermissionService service;

    @GetMapping("/me")
    public Map<String, Object> me(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.myAccess(a, institutionId);
    }

    @GetMapping("/catalogue")
    public Map<String, Object> catalogue(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.catalogue(a, institutionId);
    }

    @PutMapping("/roles/{roleCode}/permissions")
    public Map<String, Object> setPermissions(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable String roleCode,
                                              @RequestBody Map<String, Object> body) {
        return service.setRolePermissions(a, institutionId, roleCode, strings(body.get("permissions")));
    }

    @PostMapping("/roles/{roleCode}/reset")
    public Map<String, Object> reset(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable String roleCode) {
        return service.resetRolePermissions(a, institutionId, roleCode);
    }

    @GetMapping("/members")
    public List<Map<String, Object>> members(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.members(a, institutionId);
    }

    @PutMapping("/members/{userId}/roles")
    public Map<String, Object> assignRoles(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long userId,
                                           @RequestBody Map<String, Object> body) {
        return service.assignRoles(a, institutionId, userId, strings(body.get("roles")));
    }

    @PutMapping("/members/{userId}/campuses")
    public Map<String, Object> setCampuses(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long userId,
                                           @RequestBody Map<String, Object> body) {
        return service.setBranchScope(a, institutionId, userId, longs(body.get("branchIds")));
    }

    @PutMapping("/sections/{sectionId}/class-teacher")
    public Map<String, Object> setClassTeacher(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long sectionId,
                                               @RequestBody Map<String, Object> body) {
        Object raw = body.get("userId");
        Long userId = raw == null || raw.toString().isBlank() ? null : Long.valueOf(raw.toString());
        return service.setClassTeacher(a, institutionId, sectionId, userId);
    }

    @GetMapping("/audit")
    public List<Map<String, Object>> audit(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.auditLog(a, institutionId);
    }

    private static List<String> strings(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        return list.stream().map(String::valueOf).toList();
    }

    private static List<Long> longs(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        return list.stream().map(o -> Long.valueOf(String.valueOf(o))).toList();
    }
}
