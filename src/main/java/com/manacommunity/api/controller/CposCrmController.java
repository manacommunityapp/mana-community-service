package com.manacommunity.api.controller;

import com.manacommunity.api.dto.*;
import com.manacommunity.api.service.impl.CposCrmServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import org.springframework.http.HttpStatus;

import com.manacommunity.api.user.security.UserPrincipal;

@RestController
@RequestMapping("/api/v1/cpos/crm")
@RequiredArgsConstructor
public class CposCrmController {

    private final CposCrmServiceImpl crmService;
    private final LoggedInUserService loggedInUserService;

    public record StageRequest(@NotBlank String stage,
                               @Size(max = 1000) String reason) {}
    public record ActivityRequest(@NotBlank @Size(max = 40) String type, @NotBlank @Size(max = 4000) String note) {}
    public record FollowUpRequest(@NotNull LocalDateTime followUpAt, @Size(max = 4000) String note) {}
    public record RejectRequest(@NotBlank @Size(max = 1000) String reason) {}
    public record AgentPoolRequest(@NotEmpty @Size(max = 100) List<@NotBlank @Size(max = 120) String> agents) {}
    public record AssignRequest(@NotBlank @Size(max = 120) String agentName) {}
    public record EmailTemplateRequest(@NotBlank @Size(max = 160) String name, @NotBlank @Size(max = 300) String subject, @NotBlank @Size(max = 50000) String body) {}
    public record SendEmailRequest(@Email @Size(max = 320) String to, @Size(max = 300) String subject, @NotBlank @Size(max = 50000) String body) {}
    public record CallRequest(@NotBlank @Pattern(regexp = "CONNECTED|MISSED|BUSY") String outcome, @Min(0) @Max(1440) Integer durationMin, @Size(max = 4000) String notes, LocalDateTime followUpAt) {}
    public record TagRequest(@NotBlank @Size(max = 60) String name, @Pattern(regexp = "#[0-9a-fA-F]{6}") String color) {}
    public record SalesTargetRequest(@NotBlank @Size(max = 120) String agentName, @Min(1) @Max(12) Integer month, @Min(2000) @Max(2200) Integer year, @Min(0) Integer targetLeadsClosed, @Min(0) Integer targetRevenueLakhs) {}
    public record CampaignRequest(@NotBlank @Size(max = 300) String subject, @NotBlank @Size(max = 100000) String bodyHtml, @Size(max = 40) String filterStage, @Size(max = 80) String filterSource) {}
    public record SmsRequest(@NotBlank @Size(max = 1600) String message) {}
    public record ApprovalRequest(@NotBlank @Size(max = 2000) String reason) {}
    public record ApprovalDecisionRequest(@NotNull Boolean approve, @Size(max = 2000) String comment) {}
    public record AutoWhatsappRequest(boolean enabled, @Size(max = 120) String template) {}
    public record PortalEmailParseRequest(@NotBlank @Size(max = 20000) String rawEmailText, @Size(max = 40) String portalHint) {}
    public record VisitStatusRequest(@NotBlank @Pattern(regexp = "(?i)SCHEDULED|COMPLETED|CANCELLED|NO_SHOW") String status, @Size(max = 1000) String feedback) {}
    public record ToggleActiveRequest(boolean active) {}

    private static Map<String, String> asStringMap(String... keyValues) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) values.put(keyValues[i], keyValues[i + 1]);
        return values;
    }

    private static Map<String, Object> asObjectMap(Object... keyValues) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) values.put((String) keyValues[i], keyValues[i + 1]);
        return values;
    }

    // ── Leads ──────────────────────────────────────────────────────────────

    @GetMapping("/leads")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Page<CposCrmLeadDto>> getLeads(
            @RequestParam(required = false) String stage,
            @RequestParam(required = false) String projectName,
            @RequestParam(required = false) Long pipelineId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (page < 0 || size < 1) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                "page must be non-negative and size must be positive");
        String normalizedStage = stage != null && !stage.isBlank() ? stage.trim().toUpperCase(java.util.Locale.ROOT) : null;
        if (pipelineId == null && normalizedStage != null && !List.of("NEW", "CONTACTED", "QUALIFIED", "SITE_VISIT", "NEGOTIATION", "CLOSED", "LOST").contains(normalizedStage)) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid CRM lead stage");
        }
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getLeads(user, normalizedStage, projectName, pipelineId, PageRequest.of(page, Math.min(size, 100))));
    }

    @GetMapping("/leads/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> getLead(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getLeadById(user, id));
    }

    @PostMapping("/leads")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> createLead(
            @Valid @RequestBody CposCrmLeadRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.createLead(user, req));
    }

    @PutMapping("/leads/{id}/stage")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> updateStage(
            @PathVariable Long id,
            @Valid @RequestBody StageRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.updateStage(user, id, body.stage(), body.reason()));
    }

    @PostMapping("/leads/{id}/activities")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmActivityDto> addActivity(
            @PathVariable Long id,
            @Valid @RequestBody ActivityRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(
                crmService.addActivity(user, id, body.type(), body.note()));
    }

    @PutMapping("/leads/{id}/followup")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> setFollowUp(
            @PathVariable Long id,
            @Valid @RequestBody FollowUpRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.setFollowUp(user, id, body.followUpAt(), body.note()));
    }

    @GetMapping("/leads/due-followups")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Page<CposCrmLeadDto>> getDueFollowUps(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (page < 0 || size < 1) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                "page must be non-negative and size must be positive");
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getDueFollowUps(user, PageRequest.of(page, Math.min(size, 100))));
    }

    @DeleteMapping("/leads/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> deleteLead(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        crmService.deleteLead(user, id);
        return ResponseEntity.noContent().build();
    }

    // ── Analytics ──────────────────────────────────────────────────────────

    @GetMapping("/analytics")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmAnalyticsDto> getAnalytics(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getAnalytics(user));
    }

    // ── Brokers ────────────────────────────────────────────────────────────

    @GetMapping("/brokers")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposBrokerDto>> getBrokers(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getBrokers(user));
    }

    @PostMapping("/brokers")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public ResponseEntity<CposBrokerDto> createBroker(
            @Valid @RequestBody CposBrokerDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.createBroker(user, req));
    }

    @GetMapping("/commissions")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposBrokerCommissionDto>> getCommissions(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getCommissions(user));
    }

    @PostMapping("/brokers/{brokerId}/link/{leadId}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public ResponseEntity<CposBrokerCommissionDto> linkBroker(
            @PathVariable Long brokerId,
            @PathVariable Long leadId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.linkBrokerToLead(user, brokerId, leadId));
    }

    @PutMapping("/commissions/{id}/approve")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public ResponseEntity<CposBrokerCommissionDto> approveCommission(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.approveCommission(user, id));
    }

    @RequestMapping(value = "/commissions/{id}/payout", method = {RequestMethod.POST, RequestMethod.PUT})
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public ResponseEntity<CposBrokerCommissionDto> payoutCommission(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) CposBrokerPayoutRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.payoutCommission(user, id, req));
    }

    @PostMapping("/commissions/{id}/reject")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public ResponseEntity<CposBrokerCommissionDto> rejectCommission(
            @PathVariable Long id,
            @Valid @RequestBody RejectRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.rejectCommission(user, id, body.reason()));
    }

    // ── Portal Inbound Integration ─────────────────────────────────────────

    @GetMapping("/integrations")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmInboundConfigDto> getIntegrationConfig(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getOrCreateInboundConfig(user));
    }

    @PutMapping("/integrations/agents")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmInboundConfigDto> updateAgentPool(
            @Valid @RequestBody AgentPoolRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.updateInboundConfig(user, body.agents()));
    }

    // ── RBAC / Team ────────────────────────────────────────────────────────

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, String>> getCrmMe(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String agentName = user.getFullName() != null ? user.getFullName() : user.getEmail();
        return ResponseEntity.ok(Map.of(
                "role", crmService.getCrmRole(user),
                "agentName", agentName
        ));
    }

    @GetMapping("/agents")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<String>> getAgents(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getAgents(user));
    }

    @PutMapping("/leads/{id}/assign")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> assignLead(
            @PathVariable Long id,
            @Valid @RequestBody AssignRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.assignLead(user, id, body.agentName()));
    }

    // ── Export ────────────────────────────────────────────────────────────

    @GetMapping("/export/leads.csv") // the type is set on the answer, so callers that ask for JSON errors are served too
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<byte[]> exportLeadsCsv(
            @RequestParam(required = false) String stage,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String csv = crmService.exportLeadsCsv(user, stage);
        byte[] bytes = csv.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"crm-leads.csv\"")
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(bytes);
    }

    // ── Email Templates ────────────────────────────────────────────────────

    @GetMapping("/email-templates")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmEmailTemplateDto>> getEmailTemplates(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getEmailTemplates(user));
    }

    @PostMapping("/email-templates")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmEmailTemplateDto> createEmailTemplate(
            @Valid @RequestBody EmailTemplateRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(crmService.createEmailTemplate(user,
                asStringMap("name", body.name(), "subject", body.subject(), "body", body.body())));
    }

    @PutMapping("/email-templates/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmEmailTemplateDto> updateEmailTemplate(
            @PathVariable Long id,
            @Valid @RequestBody EmailTemplateRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.updateEmailTemplate(user, id,
                asStringMap("name", body.name(), "subject", body.subject(), "body", body.body())));
    }

    @DeleteMapping("/email-templates/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> deleteEmailTemplate(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        crmService.deleteEmailTemplate(user, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/leads/{id}/send-email")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmActivityDto> sendLeadEmail(
            @PathVariable Long id,
            @Valid @RequestBody SendEmailRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.sendLeadEmail(user, id,
                asStringMap("to", body.to(), "subject", body.subject(), "body", body.body())));
    }

    // ── Document Vault ─────────────────────────────────────────────────────

    @PostMapping(value = "/leads/{id}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmDocumentDto> uploadDocument(
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(crmService.uploadDocument(user, id, file));
    }

    @GetMapping("/leads/{id}/documents")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmDocumentDto>> getDocuments(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getDocuments(user, id));
    }

    @DeleteMapping("/leads/{id}/documents/{docId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> deleteDocument(
            @PathVariable Long id,
            @PathVariable Long docId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        crmService.deleteDocument(user, id, docId);
        return ResponseEntity.noContent().build();
    }

    // ── Call Logging ───────────────────────────────────────────────────────

    @PostMapping("/leads/{id}/calls")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmActivityDto> logCall(
            @PathVariable Long id,
            @Valid @RequestBody CallRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.logCall(user, id, body.outcome(), body.durationMin(), body.notes(), body.followUpAt()));
    }

    // ── Duplicate check ────────────────────────────────────────────────────

    @GetMapping("/leads/check-duplicate")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Boolean>> checkDuplicate(
            @RequestParam(required = false) String phone,
            @RequestParam(required = false) String email,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        boolean dup = crmService.isDuplicateLead(user.getCommunity().getId(), phone, email);
        return ResponseEntity.ok(Map.of("duplicate", dup));
    }

    // ── CSV Import ─────────────────────────────────────────────────────────

    @PostMapping(value = "/leads/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CrmImportResultDto> importLeads(
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal UserPrincipal principal) throws IOException {
        AppUser user = loggedInUserService.resolve(principal);
        String csv = new String(file.getBytes(), StandardCharsets.UTF_8);
        return ResponseEntity.ok(crmService.importLeadsCsv(user, csv));
    }

    // ── Tags ───────────────────────────────────────────────────────────────

    @GetMapping("/tags")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmTagDto>> getTags(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getTags(user));
    }

    @PostMapping("/tags")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmTagDto> createTag(
            @Valid @RequestBody TagRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(crmService.createTag(user, body.name(), body.color()));
    }

    @DeleteMapping("/tags/{tagId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> deleteTag(
            @PathVariable Long tagId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        crmService.deleteTag(user, tagId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/leads/{id}/tags/{tagId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> addTagToLead(
            @PathVariable Long id, @PathVariable Long tagId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.addTagToLead(user, id, tagId));
    }

    @DeleteMapping("/leads/{id}/tags/{tagId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> removeTagFromLead(
            @PathVariable Long id, @PathVariable Long tagId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.removeTagFromLead(user, id, tagId));
    }

    // ── Sales Targets ──────────────────────────────────────────────────────

    @GetMapping("/targets")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmSalesTargetDto>> getSalesTargets(
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        YearMonth now = YearMonth.now();
        return ResponseEntity.ok(crmService.getSalesTargets(user,
                month != null ? month : now.getMonthValue(),
                year  != null ? year  : now.getYear()));
    }

    @PutMapping("/targets")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmSalesTargetDto> upsertSalesTarget(
            @Valid @RequestBody SalesTargetRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        YearMonth now = YearMonth.now();
        return ResponseEntity.ok(crmService.upsertSalesTarget(
                user, body.agentName(), body.month() != null ? body.month() : now.getMonthValue(),
                body.year() != null ? body.year() : now.getYear(),
                body.targetLeadsClosed() != null ? body.targetLeadsClosed() : 0,
                body.targetRevenueLakhs() != null ? body.targetRevenueLakhs() : 0));
    }

    // ── Leaderboard ────────────────────────────────────────────────────────

    @GetMapping("/leaderboard")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmAnalyticsDto.LeaderboardEntryDto>> getLeaderboard(
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        YearMonth now = YearMonth.now();
        return ResponseEntity.ok(crmService.getLeaderboard(user,
                month != null ? month : now.getMonthValue(),
                year  != null ? year  : now.getYear()));
    }

    // ── Stale Leads ────────────────────────────────────────────────────────

    @GetMapping("/leads/stale")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmLeadDto>> getStaleLeads(
            @RequestParam(defaultValue = "7") int staleDays,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getStaleLeads(user, staleDays));
    }

    // ── Bulk Email Campaigns ───────────────────────────────────────────────

    @GetMapping("/email-campaigns")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CrmEmailCampaignDto>> getEmailCampaigns(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getEmailCampaigns(user));
    }

    @PostMapping("/email-campaigns")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CrmEmailCampaignDto> sendBulkEmailCampaign(
            @Valid @RequestBody CampaignRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.sendBulkEmailCampaign(user,
                asObjectMap("subject", body.subject(), "bodyHtml", body.bodyHtml(), "filterStage", body.filterStage(), "filterSource", body.filterSource())));
    }

    // ── SMS ────────────────────────────────────────────────────────────────

    @PostMapping("/leads/{id}/sms")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> sendLeadSms(
            @PathVariable Long id,
            @Valid @RequestBody SmsRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        crmService.sendLeadSms(user, id, body.message());
        return ResponseEntity.ok().build();
    }

    // ── Approval Workflows ─────────────────────────────────────────────────

    @GetMapping("/leads/pending-approval")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmLeadDto>> getLeadsAwaitingApproval(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getLeadsAwaitingApproval(user));
    }

    @PostMapping("/leads/{id}/request-approval")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> requestApproval(
            @PathVariable Long id,
            @Valid @RequestBody ApprovalRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.requestApproval(user, id, body.reason()));
    }

    @PostMapping("/leads/{id}/approve")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> approveOrRejectLead(
            @PathVariable Long id,
            @Valid @RequestBody ApprovalDecisionRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.approveOrRejectLead(user, id, body.approve(), body.comment()));
    }

    // ── Email Drip Sequences ───────────────────────────────────────────────

    @GetMapping("/drip-sequences")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmDripSequenceDto>> getDripSequences(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.getDripSequences(user));
    }

    @PostMapping("/drip-sequences")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmDripSequenceDto> createDripSequence(
            @Valid @RequestBody CposCrmDripSequenceDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(crmService.createDripSequence(user, req));
    }

    @DeleteMapping("/drip-sequences/{seqId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> deleteDripSequence(
            @PathVariable Long seqId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        crmService.deleteDripSequence(user, seqId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Public inbound webhook — authenticated by X-Portal-Key header (API key).
     * Must be added to Spring Security's permitAll list:
     *   .requestMatchers(HttpMethod.POST, "/api/v1/cpos/crm/leads/inbound").permitAll()
     */
    @PostMapping("/leads/inbound")
    public ResponseEntity<CposCrmLeadDto> inboundLead(
            @RequestHeader(value = "X-Portal-Key", required = false) String apiKey,
            @Valid @RequestBody CposCrmInboundLeadRequest req) {
        if (apiKey == null || apiKey.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return ResponseEntity.ok(crmService.createInboundLead(apiKey, req));
        } catch (com.manacommunity.api.exception.ResourceNotFoundException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
    }

    @PutMapping("/integrations/whatsapp")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmInboundConfigDto> updateAutoWhatsapp(
            @Valid @RequestBody AutoWhatsappRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.updateAutoWhatsapp(loggedInUserService.resolve(principal), body.enabled(), body.template()));
    }

    @PostMapping("/leads/inbound/parse-email")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> parsePortalEmail(
            @Valid @RequestBody PortalEmailParseRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.parsePortalEmailAndCreate(
                loggedInUserService.resolve(principal), body.rawEmailText(), body.portalHint()));
    }

    // ── Custom & Project-Scoped Pipelines ─────────────────────────────────

    @GetMapping("/pipelines")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmPipelineDto>> getPipelines(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.getPipelines(loggedInUserService.resolve(principal)));
    }

    @PostMapping("/pipelines")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmPipelineDto> createPipeline(
            @RequestBody CposCrmPipelineDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(crmService.createPipeline(loggedInUserService.resolve(principal), req));
    }

    @DeleteMapping("/pipelines/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> deletePipeline(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        crmService.deletePipeline(loggedInUserService.resolve(principal), id);
        return ResponseEntity.noContent().build();
    }

    // ── Unit Inventory Linked to Leads ────────────────────────────────────

    @GetMapping("/units")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmUnitDto>> getUnits(
            @RequestParam(required = false) String projectName,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.getUnits(loggedInUserService.resolve(principal), projectName));
    }

    @PostMapping("/units")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmUnitDto> createUnit(
            @RequestBody CposCrmUnitDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(crmService.createUnit(loggedInUserService.resolve(principal), req));
    }

    @PostMapping("/leads/{leadId}/link-unit/{unitId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> linkUnitToLead(
            @PathVariable Long leadId,
            @PathVariable Long unitId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.linkUnitToLead(loggedInUserService.resolve(principal), leadId, unitId));
    }

    @PostMapping("/units/{unitId}/release")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmUnitDto> releaseUnit(
            @PathVariable Long unitId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.releaseUnit(loggedInUserService.resolve(principal), unitId));
    }

    // ── Site Visit Scheduling / Calendar ──────────────────────────────────

    @GetMapping("/site-visits")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmSiteVisitDto>> getSiteVisits(
            @RequestParam(required = false) String agentName,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.getSiteVisits(loggedInUserService.resolve(principal), agentName));
    }

    @PostMapping("/leads/{leadId}/site-visits")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmSiteVisitDto> scheduleSiteVisit(
            @PathVariable Long leadId,
            @RequestBody CposCrmSiteVisitDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(crmService.scheduleSiteVisit(loggedInUserService.resolve(principal), leadId, req));
    }

    @PutMapping("/site-visits/{visitId}/status")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmSiteVisitDto> updateSiteVisitStatus(
            @PathVariable Long visitId,
            @Valid @RequestBody VisitStatusRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.updateSiteVisitStatus(
                loggedInUserService.resolve(principal), visitId, body.status(), body.feedback()));
    }

    // ── Cost Sheet / Payment Plan Generator ───────────────────────────────

    @PostMapping("/leads/{leadId}/cost-sheet")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmCostSheetDto> generateCostSheet(
            @PathVariable Long leadId,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.generateCostSheet(
                loggedInUserService.resolve(principal), leadId, body != null ? body : Map.of()));
    }

    // ── Pre-Launch Interest Registration ──────────────────────────────────

    @GetMapping("/prelaunch")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmPrelaunchDto>> getPrelaunch(
            @RequestParam(required = false) String projectName,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.getPrelaunchRegistrations(loggedInUserService.resolve(principal), projectName));
    }

    @PostMapping("/prelaunch")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmPrelaunchDto> registerPrelaunch(
            @RequestBody CposCrmPrelaunchDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(crmService.registerPrelaunch(loggedInUserService.resolve(principal), req));
    }

    @PostMapping("/prelaunch/{regId}/convert")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmLeadDto> convertPrelaunch(
            @PathVariable Long regId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.convertPrelaunchToLead(loggedInUserService.resolve(principal), regId));
    }

    // ── Visual Workflow Rules ─────────────────────────────────────────────

    @GetMapping("/workflows")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<CposCrmWorkflowRuleDto>> getWorkflows(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.getWorkflowRules(loggedInUserService.resolve(principal)));
    }

    @PostMapping("/workflows")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmWorkflowRuleDto> createWorkflow(
            @RequestBody CposCrmWorkflowRuleDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(crmService.createWorkflowRule(loggedInUserService.resolve(principal), req));
    }

    @PutMapping("/workflows/{ruleId}/toggle")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmWorkflowRuleDto> toggleWorkflow(
            @PathVariable Long ruleId,
            @RequestBody ToggleActiveRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.toggleWorkflowRule(loggedInUserService.resolve(principal), ruleId, body.active()));
    }

    @DeleteMapping("/workflows/{ruleId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> deleteWorkflow(@PathVariable Long ruleId, @AuthenticationPrincipal UserPrincipal principal) {
        crmService.deleteWorkflowRule(loggedInUserService.resolve(principal), ruleId);
        return ResponseEntity.noContent().build();
    }

    // ── Server-Side Custom Report Query ───────────────────────────────────

    @PostMapping("/reports/query")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmReportQueryDto.ReportResult> runCustomReport(
            @RequestBody CposCrmReportQueryDto query,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.runCustomReport(loggedInUserService.resolve(principal), query));
    }

    // ── Broker Self-Service Portal ────────────────────────────────────────

    @GetMapping("/broker-portal/summary")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposCrmBrokerPortalDto> getBrokerPortalSummary(
            @RequestParam(required = false) Long brokerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(crmService.getBrokerPortalSummary(loggedInUserService.resolve(principal), brokerId));
    }

    @PostMapping("/broker-portal/{brokerId}/submit-lead")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CposBrokerCommissionDto> submitBrokerPortalLead(
            @PathVariable Long brokerId,
            @Valid @RequestBody CposCrmLeadRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(crmService.submitBrokerPortalLead(loggedInUserService.resolve(principal), brokerId, req));
    }
}
