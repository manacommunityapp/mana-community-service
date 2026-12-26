package com.manacommunity.api.cfbos.approval.controller;

import com.manacommunity.api.cfbos.approval.dto.*;
import com.manacommunity.api.cfbos.approval.service.ApprovalWorkflowService;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Each step names the role that decides it, so the service checks who may see and decide a request. */
@RestController
@RequestMapping("/api/cfbos/approvals")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ApprovalController {

    private final ApprovalWorkflowService workflowService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping("/submit")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<ApprovalResponse> submit(@RequestBody SubmitApprovalRequest request,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        request.setSubmittedBy(principal.getId());
        request.setCommunityId(AccessRules.callersSociety(null));
        return ResponseEntity.ok(workflowService.submitRequest(request));
    }

    @PostMapping("/action")
    public ResponseEntity<ApprovalResponse> action(@RequestBody ApprovalActionRequest request,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(workflowService.processAction(request, loggedInUserService.resolve(principal)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApprovalResponse> getById(@PathVariable Long id,
                                                    @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(workflowService.getRequestById(id, loggedInUserService.resolve(principal)));
    }

    @GetMapping("/pending")
    public ResponseEntity<List<ApprovalResponse>> getPending(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(workflowService.getPendingRequests(loggedInUserService.resolve(principal)));
    }
}
