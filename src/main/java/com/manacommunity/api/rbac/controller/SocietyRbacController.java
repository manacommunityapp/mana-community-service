package com.manacommunity.api.rbac.controller;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.rbac.service.SocietyPersonaRbacService;
import com.manacommunity.api.rbac.service.SocietyPersonaRbacService.*;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/rbac")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class SocietyRbacController {

    private final SocietyPersonaRbacService rbacService;

    @PostMapping("/evaluate")
    public ResponseEntity<Map<String, Object>> evaluate(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Long callerId = ErpTenantGuard.requireUserId(principal);
        Long actorUserId = Long.parseLong(body.get("userId").toString());
        boolean staff = ErpTenantGuard.isCommunityStaff(principal);
        if (!staff && !callerId.equals(actorUserId)) {
            throw new AccessDeniedException("Residents may only evaluate RBAC permissions for themselves.");
        }

        Long requestedTargetCommunityId = body.get("targetCommunityId") != null
                ? Long.parseLong(body.get("targetCommunityId").toString()) : null;
        Long scopedTargetCommunityId = requestedTargetCommunityId != null
                ? ErpTenantGuard.resolveScopedCommunityId(principal, requestedTargetCommunityId)
                : (ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal));

        Long actorCommunityId = body.get("actorCommunityId") != null
                ? Long.parseLong(body.get("actorCommunityId").toString()) : null;
        if (!ErpTenantGuard.isSuperAdmin(principal)) {
            actorCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, actorCommunityId);
        }

        ActorContext actor = ActorContext.builder()
                .userId(staff ? actorUserId : callerId)
                .rawRole(body.get("rawRole").toString())
                .communityId(actorCommunityId)
                .flatId(body.get("actorFlatId") != null ? Long.parseLong(body.get("actorFlatId").toString()) : null)
                .build();

        Long targetFlatId = body.get("targetFlatId") != null
                ? Long.parseLong(body.get("targetFlatId").toString()) : null;
        PersonaCapability cap = PersonaCapability.valueOf(body.get("capability").toString());

        boolean allowed = rbacService.isAuthorized(actor, scopedTargetCommunityId, targetFlatId, cap);
        return ResponseEntity.ok(Map.of(
                "allowed", allowed,
                "persona", SocietyPersonaRbacService.resolvePersona(actor.rawRole()).name(),
                "capability", cap.name()
        ));
    }
}
