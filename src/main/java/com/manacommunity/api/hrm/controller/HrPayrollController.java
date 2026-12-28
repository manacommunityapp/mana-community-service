package com.manacommunity.api.hrm.controller;

import com.manacommunity.api.hrm.dto.HrStatutoryDtos.PayrollSettingsRequest;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.PayrollSettingsResponse;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.StatutoryProfileRequest;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.StatutoryProfileResponse;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.TaxDeclarationRequest;
import com.manacommunity.api.hrm.dto.HrStatutoryDtos.TaxDeclarationResponse;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.service.HrAuditService;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.hrm.service.HrPayrollDocumentService;
import com.manacommunity.api.hrm.service.HrPayrollService;
import com.manacommunity.api.hrm.service.HrStatutoryProfileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ContentDisposition;
import org.springframework.security.access.AccessDeniedException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/v1/hr/payroll")
@RequiredArgsConstructor
public class HrPayrollController {

    private final HrPayrollService payrollService;
    private final HrEmployeeService employeeService;
    private final LoggedInUserService loggedInUserService;
    private final HrPayrollDocumentService documentService;
    private final HrStatutoryProfileService statutoryProfileService;
    @Autowired(required = false)
    private HrAuditService auditService;

    @PostMapping("/organizations/{orgId}/runs")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HrPayrollRun> createRun(
            @PathVariable Long orgId,
            @RequestBody Map<String, Integer> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        HrEmployee emp = employeeService.findByOrgAndManaUser(orgId, user.getId());
        return ResponseEntity.ok(payrollService.createRun(orgId, body.get("month"), body.get("year"), emp.getId()));
    }

    @PostMapping("/organizations/{orgId}/runs/{runId}/process")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HrPayrollRun> processRun(
            @PathVariable Long orgId,
            @PathVariable Long runId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        HrEmployee emp = employeeService.findByOrgAndManaUser(orgId, user.getId());
        return ResponseEntity.ok(payrollService.processPayroll(orgId, runId, emp.getId()));
    }

    @PostMapping("/organizations/{orgId}/runs/{runId}/approve")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HrPayrollRun> approveRun(
            @PathVariable Long orgId,
            @PathVariable Long runId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        HrEmployee emp = employeeService.findByOrgAndManaUser(orgId, user.getId());
        return ResponseEntity.ok(payrollService.approvePayroll(orgId, runId, emp.getId()));
    }

    @PostMapping("/organizations/{orgId}/runs/{runId}/publish")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> publishPayslips(
            @PathVariable Long orgId,
            @PathVariable Long runId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        payrollService.publishPayslips(orgId, runId);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/organizations/{orgId}/runs")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrPayrollRun>> getRuns(
            @PathVariable Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        return ResponseEntity.ok(payrollService.getRuns(orgId));
    }

    @GetMapping("/organizations/{orgId}/runs/{runId}/payslips")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrPayslip>> getRunPayslips(
            @PathVariable Long orgId,
            @PathVariable Long runId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        return ResponseEntity.ok(payrollService.getPayslips(orgId, runId));
    }

    @GetMapping("/my-payslips")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrPayslip>> getMyPayslips(
            @RequestParam(required = false) Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (orgId != null) {
            HrEmployee emp = employeeService.findByOrgAndManaUser(orgId, user.getId());
            return ResponseEntity.ok(payrollService.getMyPayslips(emp.getId()));
        }
        List<HrPayslip> all = employeeService.getEmployeesByManaUserId(user.getId()).stream()
                .flatMap(emp -> payrollService.getMyPayslips(emp.getId()).stream())
                .toList();
        return ResponseEntity.ok(all);
    }

    @PostMapping("/organizations/{orgId}/employees/{employeeId}/salary-structure")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HrSalaryStructure> setSalaryStructure(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @RequestBody HrSalaryStructure structure,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        HrEmployee emp = employeeService.findByOrgAndManaUser(orgId, user.getId());
        return ResponseEntity.ok(payrollService.setSalaryStructure(orgId, employeeId, structure, emp.getId()));
    }

    @GetMapping("/employees/{employeeId}/salary-history")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrSalaryStructure>> getSalaryHistory(
            @PathVariable Long employeeId,
            @RequestParam Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        return ResponseEntity.ok(payrollService.getSalaryHistory(orgId, employeeId));
    }

    @GetMapping("/organizations/{orgId}/components")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrSalaryComponent>> getComponents(
            @PathVariable Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.resolveAndVerifyMembership(orgId, user.getId());
        return ResponseEntity.ok(payrollService.getComponents(orgId));
    }

    @PostMapping("/organizations/{orgId}/components")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HrSalaryComponent> saveComponent(
            @PathVariable Long orgId,
            @RequestBody HrSalaryComponent component,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        return ResponseEntity.ok(payrollService.saveComponent(orgId, component));
    }

    /** Payslip PDF: the employee's own published payslip, or any payslip of the organisation for HR. */
    @GetMapping("/payslips/{payslipId}/pdf")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<byte[]> getPayslipPdf(
            @PathVariable Long payslipId,
            @RequestParam Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        HrEmployee me = employeeService.resolveAndVerifyMembership(orgId, user.getId());
        HrPayslip slip = documentService.requirePayslip(orgId, payslipId);
        boolean own = slip.getEmployee() != null && Objects.equals(slip.getEmployee().getId(), me.getId())
                && Boolean.TRUE.equals(slip.getIsPublished());
        if (!own && !employeeService.hasHrRole(orgId, user.getId())) {
            throw new AccessDeniedException("You can download only your own published payslips");
        }
        byte[] pdf = documentService.payslipPdf(orgId, payslipId);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("payslip-" + payslipId + ".pdf").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(pdf);
    }

    /** Bulk-NEFT bank advice CSV for an approved run. HR only; every download is audit-logged. */
    @GetMapping("/organizations/{orgId}/runs/{runId}/bank-advice")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<byte[]> getBankAdvice(
            @PathVariable Long orgId,
            @PathVariable Long runId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        HrPayrollDocumentService.BankAdvice advice = documentService.bankAdvice(orgId, runId);
        if (auditService != null) {
            auditService.log(orgId, user.getId(), null, "EXPORT_BANK_ADVICE", "PAYROLL_RUN", runId,
                    advice.fileName(), null, "rows=" + advice.rows() + ", missingBankDetails=" + advice.missingBankDetails());
        }
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(advice.fileName()).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Missing-Bank-Details", String.valueOf(advice.missingBankDetails()))
                .body(advice.csv().getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/organizations/{orgId}/employees/{employeeId}/statutory-profile")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<StatutoryProfileResponse> getStatutoryProfile(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        return ResponseEntity.ok(statutoryProfileService.getProfile(orgId, employeeId));
    }

    @PutMapping("/organizations/{orgId}/employees/{employeeId}/statutory-profile")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<StatutoryProfileResponse> updateStatutoryProfile(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @RequestBody StatutoryProfileRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        StatutoryProfileResponse response = statutoryProfileService.updateProfile(orgId, employeeId, request);
        if (auditService != null) {
            auditService.log(orgId, user.getId(), null, "UPDATE_STATUTORY_PROFILE", "EMPLOYEE", employeeId,
                    null, null, "bankDetailsComplete=" + response.bankDetailsComplete());
        }
        return ResponseEntity.ok(response);
    }

    @GetMapping("/my-statutory-profile")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<StatutoryProfileResponse> getMyStatutoryProfile(
            @RequestParam Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        HrEmployee me = employeeService.resolveAndVerifyMembership(orgId, user.getId());
        return ResponseEntity.ok(statutoryProfileService.getProfile(orgId, me.getId()));
    }

    @GetMapping("/my-tax-declaration")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<TaxDeclarationResponse> getMyTaxDeclaration(
            @RequestParam Long orgId,
            @RequestParam(required = false) String financialYear,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        HrEmployee me = employeeService.resolveAndVerifyMembership(orgId, user.getId());
        return ResponseEntity.ok(statutoryProfileService.getDeclaration(orgId, me.getId(), financialYear));
    }

    @PutMapping("/my-tax-declaration")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<TaxDeclarationResponse> saveMyTaxDeclaration(
            @RequestParam Long orgId,
            @RequestBody TaxDeclarationRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        HrEmployee me = employeeService.resolveAndVerifyMembership(orgId, user.getId());
        return ResponseEntity.ok(statutoryProfileService.saveDeclaration(orgId, me.getId(), request));
    }

    @GetMapping("/organizations/{orgId}/settings")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PayrollSettingsResponse> getPayrollSettings(
            @PathVariable Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        return ResponseEntity.ok(statutoryProfileService.getPayrollSettings(orgId));
    }

    @PutMapping("/organizations/{orgId}/settings")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PayrollSettingsResponse> updatePayrollSettings(
            @PathVariable Long orgId,
            @RequestBody PayrollSettingsRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyHrAccess(orgId, user.getId());
        return ResponseEntity.ok(statutoryProfileService.updatePayrollSettings(orgId, request));
    }
}
