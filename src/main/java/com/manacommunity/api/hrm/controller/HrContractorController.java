package com.manacommunity.api.hrm.controller;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.hrm.service.ContractorWorkforceService;
import com.manacommunity.api.hrm.service.ContractorWorkforceService.AgencyHours;
import com.manacommunity.api.hrm.service.ContractorWorkforceService.AgencyRequest;
import com.manacommunity.api.hrm.service.ContractorWorkforceService.AgencyView;
import com.manacommunity.api.hrm.service.ContractorWorkforceService.WorkerRequest;
import com.manacommunity.api.hrm.service.ContractorWorkforceService.WorkerUpdateRequest;
import com.manacommunity.api.hrm.service.ContractorWorkforceService.WorkerView;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

@RestController
@RequestMapping("/api/v1/hr/contractors")
@RequiredArgsConstructor
// Who may manage contractors is decided in ContractorWorkforceService: the society office roles, or an
// active HR admin or HR manager of the organisation.
@PreAuthorize("isAuthenticated()")
public class HrContractorController {

    private final ContractorWorkforceService contractors;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/{orgId}/agencies")
    public List<AgencyView> getAgencies(@PathVariable Long orgId, @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.agencies(loggedInUserService.resolve(principal), orgId);
    }

    @PostMapping("/{orgId}/agencies")
    public AgencyView createAgency(@PathVariable Long orgId, @RequestBody AgencyRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.createAgency(loggedInUserService.resolve(principal), orgId, request);
    }

    @PutMapping("/{orgId}/agencies/{agencyId}")
    public AgencyView updateAgency(@PathVariable Long orgId, @PathVariable Long agencyId,
                                   @RequestBody AgencyRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.updateAgency(loggedInUserService.resolve(principal), orgId, agencyId, request);
    }

    @DeleteMapping("/{orgId}/agencies/{agencyId}")
    public AgencyView deactivateAgency(@PathVariable Long orgId, @PathVariable Long agencyId,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.deactivateAgency(loggedInUserService.resolve(principal), orgId, agencyId);
    }

    @PutMapping("/{orgId}/workers/{workerId}")
    public WorkerView updateWorker(@PathVariable Long orgId, @PathVariable Long workerId,
                                   @RequestBody WorkerUpdateRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.updateWorker(loggedInUserService.resolve(principal), orgId, workerId, request);
    }

    @GetMapping("/{orgId}/workers")
    public List<WorkerView> getWorkers(@PathVariable Long orgId, @RequestParam(required = false) Long agencyId,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.workers(loggedInUserService.resolve(principal), orgId, agencyId);
    }

    @PostMapping("/{orgId}/workers")
    public WorkerView createWorker(@PathVariable Long orgId, @RequestBody WorkerRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.createWorker(loggedInUserService.resolve(principal), orgId, request);
    }

    public record EnrollWorkerFaceRequest(String faceImageBase64, boolean dpdpConsentSigned) {}

    @PostMapping("/{orgId}/workers/{workerId}/enroll-face")
    public WorkerView enrollWorkerFace(@PathVariable Long orgId, @PathVariable Long workerId,
                                       @RequestBody EnrollWorkerFaceRequest request,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.enrollWorkerFace(loggedInUserService.resolve(principal), orgId, workerId,
                request.faceImageBase64(), request.dpdpConsentSigned());
    }

    @GetMapping("/{orgId}/billing")
    public List<AgencyHours> getHours(@PathVariable Long orgId, @RequestParam(required = false) String month,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.hours(loggedInUserService.resolve(principal), orgId, month(month));
    }

    private static YearMonth month(String value) {
        if (value == null || value.isBlank()) return YearMonth.now();
        try {
            return YearMonth.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("Give the month as yyyy-MM.");
        }
    }
}
