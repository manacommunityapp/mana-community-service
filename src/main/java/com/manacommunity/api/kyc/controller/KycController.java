package com.manacommunity.api.kyc.controller;

import com.manacommunity.api.kyc.dto.*;
import com.manacommunity.api.kyc.entity.KycDocument;
import com.manacommunity.api.kyc.entity.KycVerificationRequest;
import com.manacommunity.api.kyc.service.KycIdNumberProtector;
import com.manacommunity.api.kyc.service.KycService;
import com.manacommunity.api.kyc.service.KycVerificationService;
import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/kyc")
@RequiredArgsConstructor
public class KycController {

    private final KycVerificationService kycService;
    private final KycService kycDocumentService;
    private final KycIdNumberProtector idNumberProtector;
    private final LoggedInUserService loggedInUserService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.storage.FileStorageService fileStorageService;

    @GetMapping({"/status", "/my-status"})
    public ResponseEntity<ApiResponse<KycVerificationRequest>> getStatus(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return kycService.getKycStatus(user.getId())
                .map(r -> ResponseEntity.ok(ApiResponse.ok(r)))
                .orElse(ResponseEntity.ok(ApiResponse.ok(null, "No KYC submission found")));
    }

    @PostMapping("/aadhaar/initiate")
    public ResponseEntity<ApiResponse<KycVerificationRequest>> initiateAadhaar(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody AadhaarInitiateRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        idNumberProtector.rejectRawIdNumber(req.getAadhaarNumber(), "aadhaarNumber", "'aadhaarHash'");
        Long communityId = resolveCallerCommunityId(principal, user, req.getCommunityId());
        KycVerificationRequest result = kycService.initiateAadhaarOtp(
                user.getId(), communityId, req.getAadhaarHash(), req.getAadhaarLast4());
        return ResponseEntity.ok(ApiResponse.ok(result, "OTP sent to registered Aadhaar mobile"));
    }

    @PostMapping("/aadhaar/verify")
    public ResponseEntity<ApiResponse<KycVerificationRequest>> verifyAadhaar(
            @RequestBody AadhaarVerifyRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        kycService.requireOwnRequest(req.getRequestId(), loggedInUserService.resolve(principal).getId());
        KycVerificationRequest result = kycService.verifyAadhaarOtp(req.getRequestId(), req.getOtp());
        String message = "VERIFIED".equals(result.getStatus()) ? "KYC verified" : "OTP verification failed";
        return ResponseEntity.ok(ApiResponse.ok(result, message));
    }

    @PostMapping("/{requestId}/verify-otp")
    public ResponseEntity<ApiResponse<KycVerificationRequest>> verifyAadhaarByPath(
            @PathVariable Long requestId,
            @RequestBody java.util.Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        kycService.requireOwnRequest(requestId, loggedInUserService.resolve(principal).getId());
        String otp = body != null ? body.get("otp") : null;
        KycVerificationRequest result = kycService.verifyAadhaarOtp(requestId, otp);
        String message = "VERIFIED".equals(result.getStatus()) ? "KYC verified" : "OTP verification failed";
        return ResponseEntity.ok(ApiResponse.ok(result, message));
    }

    @PostMapping("/document")
    public ResponseEntity<ApiResponse<KycVerificationRequest>> submitDocument(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody DocumentSubmitRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        idNumberProtector.rejectRawIdNumber(req.getIdNumber(), "idNumber",
                "'idNumberHash' and 'idNumberLast4'");
        Long communityId = resolveCallerCommunityId(principal, user, req.getCommunityId());
        KycVerificationRequest result = kycService.submitDocumentForReview(
                user.getId(), communityId, req.getIdType(),
                req.getIdNumberHash(), req.getIdNumberLast4(), req.getDocumentUrl());
        return ResponseEntity.ok(ApiResponse.ok(result, "Document submitted for review"));
    }

    private static Long resolveCallerCommunityId(UserPrincipal principal, AppUser user, Long requestedCommunityId) {
        Long callerCommunityId = principal != null && principal.getCommunityId() != null
                ? principal.getCommunityId()
                : (user.getCommunity() != null ? user.getCommunity().getId() : null);
        if (AccessRules.isPlatformAdmin(user)) {
            return requestedCommunityId != null ? requestedCommunityId : callerCommunityId;
        }
        if (callerCommunityId == null) {
            throw new AccessDeniedException("User does not belong to a community");
        }
        if (requestedCommunityId != null && !requestedCommunityId.equals(callerCommunityId)) {
            throw new AccessDeniedException("Cannot submit KYC verification for another community");
        }
        return callerCommunityId;
    }

    @PostMapping(value = "/document/upload", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<KycVerificationRequest>> uploadDocument(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam("file") org.springframework.web.multipart.MultipartFile file,
            @RequestParam(value = "idType", required = false, defaultValue = "PASSPORT") String idType) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("KYC document file is required");
        }
        if (file.getSize() > 5L * 1024 * 1024) {
            throw new IllegalArgumentException("KYC document must not exceed 5 MB");
        }
        String ct = file.getContentType();
        if (ct == null || !(ct.startsWith("image/") || "application/pdf".equalsIgnoreCase(ct))) {
            throw new IllegalArgumentException("Only image or PDF KYC documents are allowed");
        }
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = principal != null && principal.getCommunityId() != null
                ? principal.getCommunityId()
                : (user.getCommunity() != null ? user.getCommunity().getId() : null);
        String documentUrl;
        if (fileStorageService != null) {
            com.manacommunity.api.storage.StoredFileDto stored = fileStorageService.store(
                    file, user.getId(), "kyc/user-" + user.getId());
            documentUrl = stored.url();
        } else {
            documentUrl = "/api/files/kyc/user-" + user.getId() + "/" + java.util.UUID.randomUUID();
        }
        KycVerificationRequest result = kycService.submitUploadedDocument(
                user.getId(), communityId, idType, documentUrl);
        return ResponseEntity.ok(ApiResponse.ok(result, "Document uploaded for review"));
    }

    // ── Document submission (mobile onboarding) ───────────────────────────
    // The client sends idNumberHash + idNumberLast4; the raw number is never
    // transmitted and a request that still carries documentNumber is refused with 400.

    @GetMapping("/documents")
    public ResponseEntity<ApiResponse<KycSummaryResponse>> listDocuments(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ApiResponse.ok(kycDocumentService.getStatus(user)));
    }

    @PostMapping("/submit")
    public ResponseEntity<ApiResponse<KycDocument>> submit(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody KycSubmitRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        KycDocument doc = kycDocumentService.submit(req, user);
        return ResponseEntity.ok(ApiResponse.ok(doc, "KYC document submitted for review"));
    }

    @PutMapping("/documents/{id}")
    public ResponseEntity<ApiResponse<KycDocument>> resubmitDocument(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody KycSubmitRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        KycDocument doc = kycDocumentService.resubmit(id, req, user);
        return ResponseEntity.ok(ApiResponse.ok(doc, "KYC document resubmitted for review"));
    }

    @GetMapping("/pending")
    @PreAuthorize("hasAnyRole('FACILITY_MANAGER','COMMUNITY_ADMIN','ADMIN','SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<List<KycVerificationRequest>>> getPending(@AuthenticationPrincipal UserPrincipal principal
) {
        Long communityId = principal.getCommunityId();
        return ResponseEntity.ok(ApiResponse.ok(kycService.getPendingReviews(communityId)));
    }

    @RequestMapping(value = "/{id}/approve", method = {RequestMethod.PUT, RequestMethod.POST})
    @PreAuthorize("hasAnyRole('FACILITY_MANAGER','COMMUNITY_ADMIN','ADMIN','SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<KycVerificationRequest>> approve(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        KycVerificationRequest result = kycService.approveManualKyc(id, user.getId());
        return ResponseEntity.ok(ApiResponse.ok(result, "KYC approved"));
    }

    @RequestMapping(value = "/{id}/reject", method = {RequestMethod.PUT, RequestMethod.POST})
    @PreAuthorize("hasAnyRole('FACILITY_MANAGER','COMMUNITY_ADMIN','ADMIN','SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<KycVerificationRequest>> reject(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody KycRejectRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        KycVerificationRequest result = kycService.rejectKyc(id, user.getId(), req.getReason());
        return ResponseEntity.ok(ApiResponse.ok(result, "KYC rejected"));
    }
}
