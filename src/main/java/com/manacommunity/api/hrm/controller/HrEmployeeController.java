package com.manacommunity.api.hrm.controller;

import com.manacommunity.api.hrm.dto.*;
import com.manacommunity.api.hrm.entity.HrEmployeeDocument;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/hr/organizations/{orgId}/employees")
@RequiredArgsConstructor
public class HrEmployeeController {

    private final HrEmployeeService employeeService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EmployeeResponse> getMyProfile(
            @PathVariable Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(employeeService.toEmployeeResponse(
                employeeService.findByOrgAndManaUser(orgId, user.getId())));
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EmployeeResponse> createEmployee(
            @PathVariable Long orgId,
            @Valid @RequestBody CreateEmployeeRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyManagerAccess(orgId, user.getId());
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(employeeService.createEmployee(orgId, communityId, request, user.getId()));
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Page<EmployeeListResponse>> listEmployees(
            @PathVariable Long orgId,
            @RequestParam(required = false) EmploymentStatus status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.resolveAndVerifyMembership(orgId, user.getId());
        int safeSize = Math.min(Math.max(size, 1), 100);
        // P0: if search param provided, use search query
        if (search != null && !search.isBlank()) {
            return ResponseEntity.ok(employeeService.searchEmployees(orgId, search,
                    PageRequest.of(page, safeSize, Sort.by("firstName").ascending())));
        }
        return ResponseEntity.ok(employeeService.listEmployees(orgId, status,
                PageRequest.of(page, safeSize, Sort.by("firstName").ascending())));
    }

    @GetMapping("/{employeeId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EmployeeResponse> getEmployee(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.resolveAndVerifyMembership(orgId, user.getId());
        return ResponseEntity.ok(employeeService.getEmployee(orgId, employeeId));
    }

    @PutMapping("/{employeeId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EmployeeResponse> updateEmployee(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @Valid @RequestBody UpdateEmployeeRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyManagerAccess(orgId, user.getId());
        return ResponseEntity.ok(employeeService.updateEmployee(orgId, employeeId, request, user.getId()));
    }

    @PostMapping("/{employeeId}/documents")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> uploadDocument(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @Valid @RequestBody UploadDocumentRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyManagerAccess(orgId, user.getId());
        employeeService.uploadDocument(orgId, employeeId, request, user.getId());
        return ResponseEntity.ok().build();
    }

    @GetMapping("/{employeeId}/documents")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrEmployeeDocument>> listDocuments(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifySelfOrManager(orgId, user.getId(), employeeId);
        return ResponseEntity.ok(employeeService.listDocuments(employeeId));
    }

    @PatchMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EmployeeResponse> selfServiceUpdate(
            @PathVariable Long orgId,
            @Valid @RequestBody SelfServiceUpdateRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long employeeId = employeeService.findByOrgAndManaUser(orgId, user.getId()).getId();
        return ResponseEntity.ok(employeeService.selfServiceUpdate(employeeId, request));
    }

    @GetMapping("/{employeeId}/history")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<EmploymentHistoryResponse>> getEmploymentHistory(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifySelfOrManager(orgId, user.getId(), employeeId);
        return ResponseEntity.ok(employeeService.getEmploymentHistory(orgId, employeeId));
    }

    @GetMapping("/hierarchy")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<OrgHierarchyNode>> getOrgHierarchy(
            @PathVariable Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.resolveAndVerifyMembership(orgId, user.getId());
        return ResponseEntity.ok(employeeService.getOrgHierarchy(orgId));
    }

    // P0: secure document download — verifies org+employee ownership before redirect
    @GetMapping("/{employeeId}/documents/{docId}/download")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> downloadDocument(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @PathVariable Long docId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifySelfOrManager(orgId, user.getId(), employeeId);
        String url = employeeService.getSecureDocumentUrl(orgId, employeeId, docId);
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, url)
                .build();
    }
}
