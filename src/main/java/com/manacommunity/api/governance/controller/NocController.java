package com.manacommunity.api.governance.controller;

import com.manacommunity.api.governance.entity.NocRequest;
import com.manacommunity.api.governance.repository.NocRequestRepository;
import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Year;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/governance/noc")
@RequiredArgsConstructor
public class NocController {

    private final NocRequestRepository nocRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.platform.audit.AuditJournalService auditJournalService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.ErpPdfGeneratorService pdfGeneratorService;

    @GetMapping(value = "/{id}/pdf", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadNocPdf(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requirePrincipal(principal);
        NocRequest noc = nocRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("NOC request not found: " + id));
        requireSameCommunity(principal, noc.getCommunityId());
        if (!isStaff(principal) && !principal.getUserId().equals(noc.getResidentId())) {
            throw new AccessDeniedException("Cannot download another resident's NOC PDF.");
        }
        var generator = pdfGeneratorService != null
                ? pdfGeneratorService : new com.manacommunity.api.finance.service.ErpPdfGeneratorService();
        byte[] pdf = generator.generateNocPdf(noc);
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"noc-" + noc.getId() + ".pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @GetMapping("/my")
    public ResponseEntity<ApiResponse<List<NocRequest>>> getMyRequests(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long residentId) {
        requirePrincipal(principal);
        if (residentId != null && !principal.getUserId().equals(residentId) && !isStaff(principal)) {
            throw new AccessDeniedException("Cannot view another resident's NOC requests.");
        }
        Long targetResidentId = residentId != null ? residentId : principal.getUserId();
        return ok(nocRepo.findByResidentIdOrderByCreatedAtDesc(targetResidentId));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<NocRequest>> submitRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody NocRequest request) {
        requirePrincipal(principal);
        Long communityId = resolveScopedCommunityId(principal, request.getCommunityId());
        request.setResidentId(principal.getUserId());
        request.setCommunityId(communityId);
        request.setStatus("PENDING");
        request.setNocNumber(null);
        NocRequest saved = nocRepo.save(request);
        if (auditJournalService != null) {
            auditJournalService.recordBusiness(
                    "NOC_SUBMITTED", "NocRequest", String.valueOf(saved.getId()),
                    saved.getCommunityId(), Map.of("residentId", saved.getResidentId()));
        }
        return ok(saved);
    }

    @GetMapping("/pending")
    public ResponseEntity<ApiResponse<List<NocRequest>>> getPending(@AuthenticationPrincipal UserPrincipal principal) {
        requireStaff(principal);
        Long communityId = requireCommunityId(principal);
        return ok(nocRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, "PENDING"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<NocRequest>>> getAll(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status) {
        requireStaff(principal);
        Long communityId = requireCommunityId(principal);
        List<NocRequest> list = status != null
                ? nocRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, status)
                : nocRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        return ok(list);
    }

    @PutMapping("/{id}/review")
    @Transactional
    public ResponseEntity<ApiResponse<NocRequest>> review(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requireStaff(principal);
        return nocRepo.findById(id).map(noc -> {
            requireSameCommunity(principal, noc.getCommunityId());
            String decision = body.get("decision").toString(); // APPROVED or REJECTED
            noc.setStatus(decision.equals("APPROVED") ? "APPROVED" : "REJECTED");
            noc.setReviewedBy(principal.getUserId());
            noc.setReviewerNotes(body.containsKey("notes") ? body.get("notes").toString() : null);
            noc.setDecidedAt(OffsetDateTime.now());
            if ("APPROVED".equals(decision)) {
                long seq = nocRepo.countByCommunityIdAndStatus(noc.getCommunityId(), "APPROVED") + 1;
                noc.setNocNumber(String.format("NOC/%d/%04d", Year.now().getValue(), seq));
                noc.setValidUntil(LocalDate.now().plusMonths(6));
            }
            NocRequest saved = nocRepo.save(noc);
            if (auditJournalService != null) {
                auditJournalService.recordBusiness(
                        "NOC_REVIEWED", "NocRequest", String.valueOf(saved.getId()),
                        saved.getCommunityId(), Map.of("decision", saved.getStatus(), "reviewerId", saved.getReviewedBy()));
            }
            return ok(saved);
        }).orElse(ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.error("NOC request not found")));
    }

    private void requirePrincipal(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
    }

    private Long requireCommunityId(UserPrincipal principal) {
        Long commId = principal.getCommunityId();
        if (commId == null) {
            throw new AccessDeniedException("No community is associated with this account.");
        }
        return commId;
    }

    private boolean isSuperAdmin(UserPrincipal principal) {
        return principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    private boolean isStaff(UserPrincipal principal) {
        return principal.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                .anyMatch(a -> Set.of("ROLE_ADMIN", "ROLE_COMMUNITY_ADMIN", "ROLE_COMMITTEE_MEMBER", "ROLE_SUPER_ADMIN").contains(a));
    }

    private void requireStaff(UserPrincipal principal) {
        requirePrincipal(principal);
        if (!isStaff(principal)) {
            throw new AccessDeniedException("Community governance staff privileges required.");
        }
    }

    private void requireSameCommunity(UserPrincipal principal, Long communityId) {
        if (isSuperAdmin(principal)) return;
        Long callerCommunityId = requireCommunityId(principal);
        if (communityId == null || !callerCommunityId.equals(communityId)) {
            throw new AccessDeniedException("Cross-community NOC access denied.");
        }
    }

    private Long resolveScopedCommunityId(UserPrincipal principal, Long requestedCommunityId) {
        if (isSuperAdmin(principal)) {
            return requestedCommunityId != null ? requestedCommunityId : requireCommunityId(principal);
        }
        Long callerCommunityId = requireCommunityId(principal);
        if (requestedCommunityId != null && !callerCommunityId.equals(requestedCommunityId)) {
            throw new AccessDeniedException("Cannot submit NOC for another community.");
        }
        return callerCommunityId;
    }

    private <T> ResponseEntity<ApiResponse<T>> ok(T data) {
        return ResponseEntity.ok(ApiResponse.ok(data));
    }
}
