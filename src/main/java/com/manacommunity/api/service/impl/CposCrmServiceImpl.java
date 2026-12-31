package com.manacommunity.api.service.impl;

import com.manacommunity.api.dto.*;
import com.manacommunity.api.email.EmailMessage;
import com.manacommunity.api.email.EmailService;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.WhatsAppTemplateRequest;
import com.manacommunity.api.notification.orchestrator.provider.WhatsAppProvider;
import com.manacommunity.api.notification.provider.SmsProvider;
import com.manacommunity.api.notification.provider.SmsSendRequest;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.storage.FileStorageService;
import com.manacommunity.api.storage.StoredFileDto;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CposCrmServiceImpl {

    private static final List<String> STAGE_ORDER =
            List.of("NEW", "CONTACTED", "QUALIFIED", "SITE_VISIT", "NEGOTIATION", "CLOSED");
    static final String LOST = "LOST";

    private final CposCrmLeadRepository leadRepo;
    private final CposCrmActivityRepository activityRepo;
    private final CposBrokerRepository brokerRepo;
    private final CposBrokerCommissionRepository commissionRepo;
    private final CommunityRepository communityRepo;
    private final CposCrmInboundConfigRepository inboundConfigRepo;
    private final CposCrmDocumentRepository documentRepo;
    private final FileStorageService fileStorageService;
    private final CposCrmEmailTemplateRepository emailTemplateRepo;
    private final EmailService emailService;
    private final AppUserRepository appUserRepo;
    private final ExpoPushService expoPushService;
    private final CposCrmTagRepository tagRepo;
    private final CposCrmSalesTargetRepository salesTargetRepo;
    private final CposCrmEmailCampaignRepository emailCampaignRepo;
    private final SmsProvider smsProvider;
    private final CposCrmDripSequenceRepository dripSequenceRepo;
    private final CposCrmDripStepRepository dripStepRepo;

    @Autowired(required = false)
    private CposCrmPipelineRepository pipelineRepo;
    @Autowired(required = false)
    private CposCrmUnitRepository unitRepo;
    @Autowired(required = false)
    private CposCrmSiteVisitRepository siteVisitRepo;
    @Autowired(required = false)
    private CposCrmPrelaunchRegistrationRepository prelaunchRepo;
    @Autowired(required = false)
    private CposCrmWorkflowRuleRepository workflowRuleRepo;
    @Autowired(required = false)
    private WhatsAppProvider whatsAppProvider;

    // ── RBAC helpers ──────────────────────────────────────────────────────

    /** They run the society's CRM. Every CRM record belongs to one society, and only that society's is read. */
    private static final List<String> CRM_ADMIN_ROLES = List.of("ADMIN", "MANAGER", "COMMUNITY_ADMIN", "SUPER_ADMIN");

    private static boolean isCrmAdmin(AppUser user) {
        return CRM_ADMIN_ROLES.stream().anyMatch(user::hasRole);
    }

    public String getCrmRole(AppUser user) {
        return isCrmAdmin(user) ? "ADMIN" : "AGENT";
    }

    // ── Leads ─────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<CposCrmLeadDto> getLeads(AppUser user, String stage, org.springframework.data.domain.Pageable pageable) {
        return getLeads(user, stage, null, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<CposCrmLeadDto> getLeads(AppUser user, String stage, String projectName, Long pipelineId, org.springframework.data.domain.Pageable pageable) {
        Long communityId = user.getCommunity().getId();
        Page<CposCrmLead> leads;
        if (isCrmAdmin(user)) {
            leads = leadRepo.findByCommunityAndStage(communityId, stage, pageable);
        } else {
            String agentName = user.getFullName() != null ? user.getFullName() : user.getEmail();
            leads = leadRepo.findByCommunityAndAssignedToAndStage(communityId, agentName, stage, pageable);
        }
        if ((projectName == null || projectName.isBlank()) && pipelineId == null) {
            return leads.map(this::toLeadDto);
        }
        List<CposCrmLeadDto> filtered = leads.getContent().stream()
                .filter(l -> projectName == null || projectName.isBlank() || projectName.equalsIgnoreCase(l.getProjectName()))
                .filter(l -> pipelineId == null || pipelineId.equals(l.getPipelineId()))
                .map(this::toLeadDto)
                .collect(Collectors.toList());
        return new org.springframework.data.domain.PageImpl<>(filtered, pageable, filtered.size());
    }

    @Transactional(readOnly = true)
    public List<String> getAgents(AppUser user) {
        return leadRepo.findDistinctAgents(user.getCommunity().getId());
    }

    @Transactional
    public CposCrmLeadDto assignLead(AppUser admin, Long leadId, String agentName) {
        if (!isCrmAdmin(admin)) {
            throw new com.manacommunity.api.exception.ResourceNotFoundException("Access denied");
        }
        CposCrmLead lead = leadRepo.findByIdAndCommunity(leadId, admin.getCommunity().getId())
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("Lead not found: " + leadId));
        lead.setAssignedTo(agentName);
        CposCrmLeadDto result = toLeadDto(leadRepo.save(lead));
        String adminName = admin.getFullName() != null ? admin.getFullName() : admin.getEmail();
        expoPushService.notifyCrmLeadAssigned(
                findAgentUserId(admin.getCommunity().getId(), agentName).orElse(null),
                lead.getLeadName(), adminName, lead.getId());
        return result;
    }

    private java.util.Optional<Long> findAgentUserId(Long communityId, String agentName) {
        if (agentName == null || agentName.isBlank()) return java.util.Optional.empty();
        return appUserRepo.findFirstByCommunityIdAndFullNameIgnoreCase(communityId, agentName)
                .map(AppUser::getId);
    }

    // ── Document Vault ────────────────────────────────────────────────────

    @Transactional
    public CposCrmDocumentDto uploadDocument(AppUser user, Long leadId, MultipartFile file) {
        Long communityId = user.getCommunity().getId();
        CposCrmLead lead = leadFor(user, leadId);
        String customPath = String.format("crm/%d/%d", communityId, leadId);
        StoredFileDto stored = fileStorageService.store(file, user.getId(), customPath);
        String uploader = user.getFullName() != null ? user.getFullName() : user.getEmail();
        CposCrmDocument doc = CposCrmDocument.builder()
                .lead(lead)
                .communityId(communityId)
                .fileName(stored.originalName())
                .fileUrl(stored.url())
                .fileSize(stored.sizeBytes())
                .mimeType(stored.contentType())
                .uploadedBy(uploader)
                .build();
        return toDocDto(documentRepo.save(doc));
    }

    @Transactional(readOnly = true)
    public List<CposCrmDocumentDto> getDocuments(AppUser user, Long leadId) {
        leadFor(user, leadId);
        return documentRepo
                .findByLeadIdAndCommunityIdOrderByCreatedAtDesc(leadId, user.getCommunity().getId())
                .stream().map(this::toDocDto).collect(Collectors.toList());
    }

    @Transactional
    public void deleteDocument(AppUser user, Long leadId, Long docId) {
        leadFor(user, leadId);
        CposCrmDocument doc = documentRepo.findByIdAndCommunityId(docId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Document not found: " + docId));
        if (!doc.getLead().getId().equals(leadId)) {
            throw new ResourceNotFoundException("Document not found: " + docId);
        }
        documentRepo.delete(doc);
    }

    // ── CSV Export ────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public String exportLeadsCsv(AppUser user, String stage) {
        Long communityId = user.getCommunity().getId();
        List<CposCrmLead> leads;
        if (isCrmAdmin(user)) {
            leads = stage != null
                    ? leadRepo.findByCommunityAndStage(communityId, stage, PageRequest.of(0, 5000)).getContent()
                    : leadRepo.findByCommunityIdAndDeletedFalseOrderByCreatedAtDesc(communityId);
        } else {
            String agentName = user.getFullName() != null ? user.getFullName() : user.getEmail();
            leads = stage != null
                    ? leadRepo.findByCommunityAndAssignedToAndStage(communityId, agentName, stage, PageRequest.of(0, 5000)).getContent()
                    : leadRepo.findByCommunityIdAndAssignedToAndDeletedFalseOrderByCreatedAtDesc(communityId, agentName);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("ID,Lead Name,Email,Phone,Source,Stage,Lead Type,Budget (L),Assigned To,AI Score,Days in Pipeline,Follow-up At,Created At\n");
        for (CposCrmLead l : leads) {
            sb.append(csvField(String.valueOf(l.getId()))).append(',');
            sb.append(csvField(l.getLeadName())).append(',');
            sb.append(csvField(l.getEmail())).append(',');
            sb.append(csvField(l.getPhone())).append(',');
            sb.append(csvField(l.getSource())).append(',');
            sb.append(csvField(l.getStage())).append(',');
            sb.append(csvField(l.getLeadType())).append(',');
            sb.append(l.getBudgetLakhs()).append(',');
            sb.append(csvField(l.getAssignedTo())).append(',');
            sb.append(computeScore(l)).append(',');
            sb.append(l.getDaysTotal()).append(',');
            sb.append(csvField(l.getFollowUpAt() != null ? l.getFollowUpAt().toString() : "")).append(',');
            sb.append(csvField(l.getCreatedAt() != null ? l.getCreatedAt().toString() : "")).append('\n');
        }
        return sb.toString();
    }

    private static String csvField(String value) {
        if (value == null || value.isEmpty()) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private CposCrmDocumentDto toDocDto(CposCrmDocument d) {
        return CposCrmDocumentDto.builder()
                .id(d.getId())
                .leadId(d.getLead().getId())
                .fileName(d.getFileName())
                .fileUrl(d.getFileUrl())
                .fileSize(d.getFileSize())
                .mimeType(d.getMimeType())
                .uploadedBy(d.getUploadedBy())
                .createdAt(d.getCreatedAt())
                .build();
    }

    // ── Email Templates ───────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<CposCrmEmailTemplateDto> getEmailTemplates(AppUser user) {
        return emailTemplateRepo.findByCommunityIdOrderByCreatedAtDesc(user.getCommunity().getId())
                .stream().map(this::toEmailTemplateDto).collect(Collectors.toList());
    }

    @Transactional
    public CposCrmEmailTemplateDto createEmailTemplate(AppUser user, Map<String, String> req) {
        String author = user.getFullName() != null ? user.getFullName() : user.getEmail();
        CposCrmEmailTemplate tpl = CposCrmEmailTemplate.builder()
                .communityId(user.getCommunity().getId())
                .name(req.getOrDefault("name", "Untitled"))
                .subject(req.getOrDefault("subject", ""))
                .body(req.getOrDefault("body", ""))
                .createdBy(author)
                .build();
        return toEmailTemplateDto(emailTemplateRepo.save(tpl));
    }

    @Transactional
    public CposCrmEmailTemplateDto updateEmailTemplate(AppUser user, Long templateId, Map<String, String> req) {
        requireCrmAdmin(user);
        CposCrmEmailTemplate tpl = emailTemplateRepo.findByIdAndCommunityId(templateId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Template not found: " + templateId));
        if (req.containsKey("name")) tpl.setName(req.get("name"));
        if (req.containsKey("subject")) tpl.setSubject(req.get("subject"));
        if (req.containsKey("body")) tpl.setBody(req.get("body"));
        return toEmailTemplateDto(emailTemplateRepo.save(tpl));
    }

    @Transactional
    public void deleteEmailTemplate(AppUser user, Long templateId) {
        requireCrmAdmin(user);
        CposCrmEmailTemplate tpl = emailTemplateRepo.findByIdAndCommunityId(templateId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Template not found: " + templateId));
        emailTemplateRepo.delete(tpl);
    }

    @Transactional
    public CposCrmActivityDto sendLeadEmail(AppUser user, Long leadId, Map<String, String> req) {
        Long communityId = user.getCommunity().getId();
        CposCrmLead lead = leadFor(user, leadId);

        String to = req.get("to");
        if (to == null || to.isBlank()) {
            to = lead.getEmail();
        }
        if (to == null || to.isBlank()) {
            throw new IllegalArgumentException("Lead has no email address");
        }
        String agentName = user.getFullName() != null ? user.getFullName() : user.getEmail();
        String subject = interpolate(req.getOrDefault("subject", "(no subject)"), lead, agentName);
        String htmlBody = interpolate(req.getOrDefault("body", ""), lead, agentName);

        emailService.send(EmailMessage.builder()
                .to(to)
                .toName(lead.getLeadName())
                .subject(subject)
                .htmlBody(wrapHtml(htmlBody, subject))
                .build());

        CposCrmActivity activity = CposCrmActivity.builder()
                .lead(lead)
                .activityType("EMAIL")
                .note("Email sent: " + subject)
                .createdBy(agentName)
                .build();
        applyEngagementBoost(lead, 8);
        leadRepo.save(lead);
        return toActivityDto(activityRepo.save(activity));
    }

    private String interpolate(String text, CposCrmLead lead, String agentName) {
        return text
                .replace("{{leadName}}", lead.getLeadName() != null ? lead.getLeadName() : "")
                .replace("{{agentName}}", agentName != null ? agentName : "")
                .replace("{{phone}}", lead.getPhone() != null ? lead.getPhone() : "")
                .replace("{{email}}", lead.getEmail() != null ? lead.getEmail() : "");
    }

    private String wrapHtml(String body, String subject) {
        return "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><title>" + subject +
               "</title></head><body style=\"font-family:Arial,sans-serif;color:#222;\">" +
               body + "</body></html>";
    }

    private CposCrmEmailTemplateDto toEmailTemplateDto(CposCrmEmailTemplate t) {
        return CposCrmEmailTemplateDto.builder()
                .id(t.getId())
                .name(t.getName())
                .subject(t.getSubject())
                .body(t.getBody())
                .createdBy(t.getCreatedBy())
                .createdAt(t.getCreatedAt())
                .updatedAt(t.getUpdatedAt())
                .build();
    }

    @Transactional(readOnly = true)
    public CposCrmLeadDto getLeadById(AppUser user, Long id) {
        CposCrmLead lead = leadFor(user, id);
        CposCrmLeadDto dto = toLeadDto(lead);
        dto.setActivities(activityRepo.findByLeadIdOrderByCreatedAtDesc(id)
                .stream().map(this::toActivityDto).collect(Collectors.toList()));
        return dto;
    }

    @Transactional
    public CposCrmLeadDto createLead(AppUser user, CposCrmLeadRequest req) {
        Community community = communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        CposCrmLead lead = CposCrmLead.builder()
                .community(community)
                .leadName(req.getLeadName())
                .email(req.getEmail())
                .phone(req.getPhone())
                .source(req.getSource() != null ? req.getSource() : "PORTAL")
                .leadType(req.getLeadType() != null ? req.getLeadType() : "APARTMENT")
                .budgetLakhs(req.getBudgetLakhs() != null ? req.getBudgetLakhs() : 0)
                .budgetDisplay(req.getBudgetDisplay())
                .assignedTo(req.getAssignedTo() != null ? req.getAssignedTo() : user.getFullName())
                .pipelineId(req.getPipelineId())
                .projectName(req.getProjectName())
                .unitId(req.getUnitId())
                .unitNumber(req.getUnitNumber())
                .build();
        CposCrmLead saved = leadRepo.save(lead);
        evaluateWorkflowRules(saved, "LEAD_CREATED");
        return toLeadDto(saved);
    }

    @Transactional
    public CposCrmLeadDto updateStage(AppUser user, Long id, String stage) {
        return updateStage(user, id, stage, null);
    }

    /** A lead can be marked LOST from any stage (no approval needed) and reopened later; the reason is kept as an activity. */
    @Transactional
    public CposCrmLeadDto updateStage(AppUser user, Long id, String stage, String reason) {
        CposCrmLead lead = leadFor(user, id);
        if (stage == null || stage.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Stage is required");
        String normalizedStage = stage.trim().toUpperCase(Locale.ROOT);
        if (LOST.equals(normalizedStage)) {
            if (!LOST.equals(lead.getStage())) {
                lead.setDaysTotal(lead.getDaysTotal() + lead.getDaysInStage());
                lead.setDaysInStage(0);
                lead.setStage(LOST);
                lead.setStageChangedAt(LocalDateTime.now());
                leadRepo.save(lead);
                activityRepo.save(CposCrmActivity.builder().lead(lead).activityType("LOST")
                        .note(reason == null || reason.isBlank() ? "Marked lost" : reason.trim())
                        .createdBy(user.getFullName()).build());
            }
            return toLeadDto(lead);
        }
        List<String> effectiveOrder = STAGE_ORDER;
        if (lead.getPipelineId() != null && pipelineRepo != null) {
            Optional<CposCrmPipeline> custom = pipelineRepo.findByIdAndCommunityId(lead.getPipelineId(), user.getCommunity().getId());
            if (custom.isPresent()) {
                List<String> parsed = parsePipelineStageKeys(custom.get().getStagesJson());
                if (!parsed.isEmpty()) effectiveOrder = parsed;
            }
        }
        int prevIdx = effectiveOrder.indexOf(lead.getStage());
        int newIdx  = effectiveOrder.indexOf(normalizedStage);
        if (newIdx < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid stage: " + stage);
        if (lead.getPipelineId() == null && newIdx > STAGE_ORDER.indexOf("QUALIFIED") && !"APPROVED".equals(lead.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Approval is required before advancing beyond QUALIFIED");
        }
        // advance days_in_stage only on forward moves
        if (newIdx > prevIdx) {
            lead.setDaysTotal(lead.getDaysTotal() + lead.getDaysInStage());
            lead.setDaysInStage(0);
        }
        lead.setStage(normalizedStage);
        lead.setStageChangedAt(LocalDateTime.now());

        if (newIdx > prevIdx && lead.getAssignedTo() != null) {
            expoPushService.notifyCrmStageChanged(
                    findAgentUserId(user.getCommunity().getId(), lead.getAssignedTo()).orElse(null),
                    lead.getLeadName(), normalizedStage, lead.getId());
        }

        CposCrmLead saved = leadRepo.save(lead);
        evaluateWorkflowRules(saved, "STAGE_CHANGED");
        return toLeadDto(saved);
    }

    @Transactional
    public CposCrmActivityDto addActivity(AppUser user, Long leadId, String type, String note) {
        CposCrmLead lead = leadFor(user, leadId);
        CposCrmActivity activity = CposCrmActivity.builder()
                .lead(lead)
                .activityType(type.toUpperCase())
                .note(note)
                .createdBy(user.getFullName())
                .build();
        // bump days_in_stage and behavioural engagement boost
        lead.setDaysInStage(lead.getDaysInStage() + 1);
        String upperType = type.toUpperCase(Locale.ROOT);
        if ("VISIT".equals(upperType)) applyEngagementBoost(lead, 12);
        else if ("OFFER".equals(upperType)) applyEngagementBoost(lead, 15);
        else if ("WHATSAPP".equals(upperType)) applyEngagementBoost(lead, 4);
        leadRepo.save(lead);
        return toActivityDto(activityRepo.save(activity));
    }

    @Transactional
    public void deleteLead(AppUser user, Long id) {
        CposCrmLead lead = leadFor(user, id);
        lead.setDeleted(true);
        leadRepo.save(lead);
    }

    // ── Analytics ─────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public CposCrmAnalyticsDto getAnalytics(AppUser user) {
        Long communityId = user.getCommunity().getId();
        List<CposCrmLead> allLeads = leadRepo.findByCommunityIdAndDeletedFalseOrderByCreatedAtDesc(communityId);

        long total = allLeads.size();
        long closed = allLeads.stream().filter(l -> "CLOSED".equals(l.getStage())).count();
        int conversionPct = total > 0 ? (int) Math.round((closed * 100.0) / total) : 0;
        double avgDays = total > 0 ? allLeads.stream().mapToInt(CposCrmLead::getDaysTotal).average().orElse(0) : 0;

        // AI score approximation: budget ≥ 200L = high score
        long hot = allLeads.stream().filter(l -> l.getBudgetLakhs() >= 200 && "NEGOTIATION".equals(l.getStage())).count()
                + allLeads.stream().filter(l -> "CLOSED".equals(l.getStage())).count();

        // Funnel: cumulative — leads that have reached each stage or beyond
        List<CposCrmAnalyticsDto.FunnelStageDto> funnel = STAGE_ORDER.stream().map(stage -> {
            int stageIdx = STAGE_ORDER.indexOf(stage);
            long count = allLeads.stream()
                    .filter(l -> STAGE_ORDER.indexOf(l.getStage()) >= stageIdx).count();
            int pct = total > 0 ? (int) Math.round((count * 100.0) / total) : 0;
            return CposCrmAnalyticsDto.FunnelStageDto.builder().stage(stage).count(count).pct(pct).build();
        }).collect(Collectors.toList());

        // Source breakdown
        Map<String, Long> sourceBreakdown = allLeads.stream()
                .collect(Collectors.groupingBy(CposCrmLead::getSource, Collectors.counting()));

        // Stage velocity
        Map<String, Double> stageVelocity = allLeads.stream()
                .collect(Collectors.groupingBy(CposCrmLead::getStage,
                        Collectors.averagingInt(CposCrmLead::getDaysInStage)));

        // Agent stats
        Map<String, List<CposCrmLead>> byAgent = allLeads.stream()
                .filter(l -> l.getAssignedTo() != null)
                .collect(Collectors.groupingBy(CposCrmLead::getAssignedTo));
        List<CposCrmAnalyticsDto.AgentStatDto> agentStats = byAgent.entrySet().stream().map(e -> {
            List<CposCrmLead> aLeads = e.getValue();
            long aClosed = aLeads.stream().filter(l -> "CLOSED".equals(l.getStage())).count();
            long aInNeg  = aLeads.stream().filter(l -> "NEGOTIATION".equals(l.getStage())).count();
            long pipeline = aLeads.stream().mapToLong(CposCrmLead::getBudgetLakhs).sum();
            int avgScore  = computeAvgScore(aLeads);
            return CposCrmAnalyticsDto.AgentStatDto.builder()
                    .agent(e.getKey()).totalLeads(aLeads.size())
                    .closed(aClosed).inNegotiation(aInNeg)
                    .avgScore(avgScore).pipelineLakhs(pipeline)
                    .build();
        }).collect(Collectors.toList());

        // Call outcome breakdown
        List<CposCrmAnalyticsDto.CallOutcomeDto> callOutcomes = activityRepo.countCallOutcomesByCommunity(communityId)
                .stream().map(row -> CposCrmAnalyticsDto.CallOutcomeDto.builder()
                        .outcome((String) row[0])
                        .count(((Number) row[1]).longValue())
                        .build())
                .collect(Collectors.toList());

        // Hourly activity heatmap (0–23)
        Map<Integer, Long> hourMap = activityRepo.countActivitiesByHour(communityId)
                .stream().collect(Collectors.toMap(r -> ((Number) r[0]).intValue(), r -> ((Number) r[1]).longValue()));
        List<CposCrmAnalyticsDto.HourlyActivityDto> hourlyActivity = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            hourlyActivity.add(CposCrmAnalyticsDto.HourlyActivityDto.builder()
                    .hour(h).count(hourMap.getOrDefault(h, 0L)).build());
        }

        // Sales forecast: probability-weighted pipeline
        Map<String, Integer> stageProbability = Map.of(
                "NEW", 5, "CONTACTED", 15, "QUALIFIED", 35, "SITE_VISIT", 55, "NEGOTIATION", 75, "CLOSED", 100);
        List<CposCrmAnalyticsDto.StageForecastDto> stageForecast = STAGE_ORDER.stream().map(stage -> {
            List<CposCrmLead> stageLeads = allLeads.stream()
                    .filter(l -> stage.equals(l.getStage())).collect(Collectors.toList());
            int prob = stageProbability.getOrDefault(stage, 0);
            long weighted = stageLeads.stream()
                    .mapToLong(l -> Math.round(l.getBudgetLakhs() * prob / 100.0)).sum();
            return CposCrmAnalyticsDto.StageForecastDto.builder()
                    .stage(stage).leads(stageLeads.size())
                    .probabilityPct(prob).weightedRevenueLakhs(weighted).build();
        }).collect(Collectors.toList());
        long totalWeighted = stageForecast.stream().mapToLong(CposCrmAnalyticsDto.StageForecastDto::getWeightedRevenueLakhs).sum();
        long pipelineLeads = allLeads.stream().filter(l -> !"CLOSED".equals(l.getStage()) && !LOST.equals(l.getStage())).count();

        return CposCrmAnalyticsDto.builder()
                .totalLeads(total)
                .overallConversionPct(conversionPct)
                .avgDaysTotal(avgDays)
                .hotLeads(hot)
                .funnel(funnel)
                .sourceBreakdown(sourceBreakdown)
                .stageVelocity(stageVelocity)
                .agentStats(agentStats)
                .callOutcomes(callOutcomes)
                .hourlyActivity(hourlyActivity)
                .forecast(CposCrmAnalyticsDto.ForecastDto.builder()
                        .weightedRevenueLakhs(totalWeighted)
                        .totalPipelineLeads(pipelineLeads)
                        .byStage(stageForecast).build())
                .build();
    }

    // ── Brokers ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<CposBrokerDto> getBrokers(AppUser user) {
        Long communityId = user.getCommunity().getId();
        return brokerRepo.findByCommunityIdAndActiveTrueOrderByBrokerNameAsc(communityId)
                .stream().map(this::toBrokerDto).collect(Collectors.toList());
    }

    @Transactional
    public CposBrokerDto createBroker(AppUser user, CposBrokerDto req) {
        Community community = communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        CposBroker broker = CposBroker.builder()
                .community(community)
                .brokerName(req.getBrokerName())
                .firmName(req.getFirmName())
                .phone(req.getPhone())
                .email(req.getEmail())
                .commissionRate(req.getCommissionRate() != null ? req.getCommissionRate() : new BigDecimal("2.00"))
                .build();
        return toBrokerDto(brokerRepo.save(broker));
    }

    @Transactional
    public CposBrokerCommissionDto linkBrokerToLead(AppUser user, Long brokerId, Long leadId) {
        requireCrmAdmin(user);
        Long communityId = user.getCommunity().getId();
        CposBroker broker = brokerRepo.findByIdAndCommunityId(brokerId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Broker not found: " + brokerId));
        CposCrmLead lead = leadFor(user, leadId);
        BigDecimal commLakhs = broker.getCommissionRate()
                .multiply(BigDecimal.valueOf(lead.getBudgetLakhs()))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        CposBrokerCommission bc = CposBrokerCommission.builder()
                .broker(broker).lead(lead)
                .commissionRate(broker.getCommissionRate())
                .commissionLakhs(commLakhs)
                .status("CLOSED".equals(lead.getStage()) ? "APPROVED" : "PENDING")
                .build();
        return toCommissionDto(commissionRepo.save(bc));
    }

    @Transactional(readOnly = true)
    public List<CposBrokerCommissionDto> getCommissions(AppUser user) {
        requireCrmAdmin(user);
        return commissionRepo.findByCommunityId(user.getCommunity().getId())
                .stream().map(this::toCommissionDto).collect(Collectors.toList());
    }

    @Transactional
    public CposBrokerCommissionDto approveCommission(AppUser user, Long commissionId) {
        requireCrmAdmin(user);
        CposBrokerCommission bc = commissionRepo.findByIdAndCommunityId(commissionId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Commission not found: " + commissionId));
        if (!"PENDING".equals(bc.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending commissions can be approved");
        bc.setStatus("APPROVED");
        return toCommissionDto(commissionRepo.save(bc));
    }

    @Transactional
    public CposBrokerCommissionDto payoutCommission(AppUser user, Long commissionId, CposBrokerPayoutRequest req) {
        requireCrmAdmin(user);
        CposBrokerCommission bc = commissionRepo.findByIdAndCommunityId(commissionId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Commission not found: " + commissionId));
        if (!"APPROVED".equals(bc.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only approved commissions can be paid");
        String method = req != null && req.getPaymentMethod() != null && !req.getPaymentMethod().isBlank()
                ? req.getPaymentMethod().trim() : "BANK_TRANSFER";
        String ref = req != null && req.getPaymentReference() != null && !req.getPaymentReference().isBlank()
                ? req.getPaymentReference().trim() : "PAY-" + System.currentTimeMillis();
        bc.setStatus("PAID");
        bc.setPaidAt(LocalDateTime.now());
        bc.setPaymentMethod(method);
        bc.setPaymentReference(ref);
        bc.setGlVoucherNumber("GL-CRM-" + bc.getId());
        return toCommissionDto(commissionRepo.save(bc));
    }

    @Transactional
    public CposBrokerCommissionDto rejectCommission(AppUser user, Long commissionId, String reason) {
        requireCrmAdmin(user);
        CposBrokerCommission bc = commissionRepo.findByIdAndCommunityId(commissionId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Commission not found: " + commissionId));
        if (!"PENDING".equals(bc.getStatus())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending commissions can be rejected");
        bc.setStatus("REJECTED");
        return toCommissionDto(commissionRepo.save(bc));
    }

    private static void requireCrmAdmin(AppUser user) {
        if (!isCrmAdmin(user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "CRM administrator privileges are required");
        }
    }

    private static String agentNameOf(AppUser user) {
        return user.getFullName() != null ? user.getFullName() : user.getEmail();
    }

    /**
     * A lead in the caller's society that the caller may work on: CRM admins see every lead,
     * everyone else only leads assigned to them (the same rule as the lead list). Other leads
     * are reported as missing so their existence is not revealed.
     */
    private CposCrmLead leadFor(AppUser user, Long leadId) {
        CposCrmLead lead = leadRepo.findByIdAndCommunity(leadId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Lead not found: " + leadId));
        if (!isCrmAdmin(user) && !Objects.equals(lead.getAssignedTo(), agentNameOf(user))) {
            throw new ResourceNotFoundException("Lead not found: " + leadId);
        }
        return lead;
    }

    // ── Mappers ───────────────────────────────────────────────────────────

    private CposCrmLeadDto toLeadDto(CposCrmLead l) {
        List<CposCrmLeadDto.TagDto> tagDtos = l.getTags() == null ? List.of() :
                l.getTags().stream()
                        .map(t -> CposCrmLeadDto.TagDto.builder()
                                .id(t.getId()).name(t.getName()).color(t.getColor()).build())
                        .collect(Collectors.toList());
        return CposCrmLeadDto.builder()
                .id(l.getId())
                .leadName(l.getLeadName())
                .email(l.getEmail())
                .phone(l.getPhone())
                .source(l.getSource())
                .stage(l.getStage())
                .leadType(l.getLeadType())
                .budgetLakhs(l.getBudgetLakhs())
                .budgetDisplay(l.getBudgetDisplay())
                .assignedTo(l.getAssignedTo())
                .daysInStage(l.getDaysInStage())
                .daysTotal(l.getDaysTotal())
                .aiScore(computeScore(l))
                .followUpAt(l.getFollowUpAt())
                .followUpNote(l.getFollowUpNote())
                .createdAt(l.getCreatedAt())
                .updatedAt(l.getUpdatedAt())
                .tags(tagDtos)
                .approvalStatus(l.getApprovalStatus())
                .approvalReason(l.getApprovalReason())
                .approvalComment(l.getApprovalComment())
                .pipelineId(l.getPipelineId())
                .projectName(l.getProjectName())
                .unitId(l.getUnitId())
                .unitNumber(l.getUnitNumber())
                .portalLeadId(l.getPortalLeadId())
                .engagementScoreBoost(l.getEngagementScoreBoost())
                .build();
    }

    private CposCrmActivityDto toActivityDto(CposCrmActivity a) {
        return CposCrmActivityDto.builder()
                .id(a.getId())
                .activityType(a.getActivityType())
                .note(a.getNote())
                .createdBy(a.getCreatedBy())
                .callOutcome(a.getCallOutcome())
                .callDurationMin(a.getCallDurationMin())
                .createdAt(a.getCreatedAt())
                .build();
    }

    @Transactional
    public CposCrmActivityDto logCall(AppUser user, Long leadId,
                                      String outcome, Integer durationMin,
                                      String notes, LocalDateTime followUpAt) {
        CposCrmLead lead = leadFor(user, leadId);

        String noteText = buildCallNote(outcome, durationMin, notes);
        CposCrmActivity activity = CposCrmActivity.builder()
                .lead(lead)
                .activityType("CALL")
                .note(noteText)
                .createdBy(user.getFullName() != null ? user.getFullName() : user.getEmail())
                .callOutcome(outcome)
                .callDurationMin(durationMin)
                .build();
        activityRepo.save(activity);

        if ("CONNECTED".equals(outcome)) applyEngagementBoost(lead, 5);
        else if ("MISSED".equals(outcome)) applyEngagementBoost(lead, -5);
        if (followUpAt != null) {
            String followUpNote = "MISSED".equals(outcome) ? "Missed call — scheduled callback"
                    : "Busy — scheduled callback";
            lead.setFollowUpAt(followUpAt);
            lead.setFollowUpNote(followUpNote);
        }
        leadRepo.save(lead);

        return toActivityDto(activity);
    }

    private String buildCallNote(String outcome, Integer durationMin, String notes) {
        StringBuilder sb = new StringBuilder();
        if ("CONNECTED".equals(outcome)) sb.append("Call connected");
        else if ("MISSED".equals(outcome)) sb.append("Call missed");
        else if ("BUSY".equals(outcome)) sb.append("Line busy");
        else sb.append("Call");
        if (durationMin != null && durationMin > 0) sb.append(" (").append(durationMin).append(" min)");
        if (notes != null && !notes.isBlank()) sb.append(": ").append(notes.trim());
        return sb.toString();
    }

    private CposBrokerDto toBrokerDto(CposBroker b) {
        long closedLeads = b.getCommissions().stream()
                .filter(bc -> "CLOSED".equals(bc.getLead().getStage())).count();
        BigDecimal totalComm = b.getCommissions().stream()
                .map(CposBrokerCommission::getCommissionLakhs)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return CposBrokerDto.builder()
                .id(b.getId())
                .brokerName(b.getBrokerName())
                .firmName(b.getFirmName())
                .phone(b.getPhone())
                .email(b.getEmail())
                .commissionRate(b.getCommissionRate())
                .totalLeads(b.getCommissions().size())
                .closedLeads((int) closedLeads)
                .totalCommissionLakhs(totalComm)
                .build();
    }

    private CposBrokerCommissionDto toCommissionDto(CposBrokerCommission bc) {
        return CposBrokerCommissionDto.builder()
                .id(bc.getId())
                .brokerId(bc.getBroker().getId())
                .brokerName(bc.getBroker().getBrokerName())
                .firmName(bc.getBroker().getFirmName())
                .leadId(bc.getLead().getId())
                .leadName(bc.getLead().getLeadName())
                .budgetLakhs(bc.getLead().getBudgetLakhs())
                .leadStage(bc.getLead().getStage())
                .commissionRate(bc.getCommissionRate())
                .commissionLakhs(bc.getCommissionLakhs())
                .status(bc.getStatus())
                .paidAt(bc.getPaidAt())
                .paymentReference(bc.getPaymentReference())
                .paymentMethod(bc.getPaymentMethod())
                .glVoucherNumber(bc.getGlVoucherNumber())
                .createdAt(bc.getCreatedAt())
                .build();
    }

    @Transactional
    public CposCrmLeadDto setFollowUp(AppUser user, Long id, LocalDateTime followUpAt, String note) {
        CposCrmLead lead = leadFor(user, id);
        lead.setFollowUpAt(followUpAt);
        lead.setFollowUpNote(note);
        return toLeadDto(leadRepo.save(lead));
    }

    @Transactional(readOnly = true)
    public Page<CposCrmLeadDto> getDueFollowUps(AppUser user, org.springframework.data.domain.Pageable pageable) {
        String assignedTo = isCrmAdmin(user) ? null : (user.getFullName() != null ? user.getFullName() : user.getEmail());
        return leadRepo.findDueFollowUps(user.getCommunity().getId(), assignedTo, LocalDateTime.now(), pageable)
                .map(this::toLeadDto);
    }

    private int computeScore(CposCrmLead l) {
        int budget = l.getBudgetLakhs() >= 200 ? 25 : l.getBudgetLakhs() >= 100 ? 20 : l.getBudgetLakhs() >= 60 ? 14 : 8;
        int stageIdx = STAGE_ORDER.indexOf(l.getStage());
        int stagePts = stageIdx >= 0 ? Math.round((float) stageIdx / (STAGE_ORDER.size() - 1) * 25) : 0;
        int velocity = l.getDaysInStage() <= 2 ? 10 : l.getDaysInStage() <= 5 ? 7 : l.getDaysInStage() <= 10 ? 4 : 1;
        int source = ("WALK_IN".equals(l.getSource()) || "REFERRAL".equals(l.getSource())) ? 15
                   : "BROKER".equals(l.getSource()) ? 12 : 8;
        int behavior = l.getEngagementScoreBoost() != null ? l.getEngagementScoreBoost() : 0;
        return Math.max(0, Math.min(100, budget + stagePts + velocity + source + behavior));
    }

    private static void applyEngagementBoost(CposCrmLead lead, int delta) {
        int cur = lead.getEngagementScoreBoost() != null ? lead.getEngagementScoreBoost() : 0;
        lead.setEngagementScoreBoost(Math.max(-10, Math.min(30, cur + delta)));
    }

    private int computeAvgScore(List<CposCrmLead> leads) {
        return leads.isEmpty() ? 0 :
                (int) Math.round(leads.stream().mapToInt(this::computeScore).average().orElse(0));
    }

    // ── Portal Inbound Integration ─────────────────────────────────────────

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Transactional
    public CposCrmInboundConfigDto getOrCreateInboundConfig(AppUser user) {
        requireCrmAdmin(user);
        Long communityId = user.getCommunity().getId();
        CposCrmInboundConfig cfg = inboundConfigRepo.findByCommunityId(communityId)
                .orElseGet(() -> {
                    Community community = communityRepo.findById(communityId)
                            .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
                    String key = java.util.UUID.randomUUID().toString().replace("-", "");
                    CposCrmInboundConfig newCfg = CposCrmInboundConfig.builder()
                            .community(community)
                            .apiKey(key)
                            .agentPool("[]")
                            .build();
                    return inboundConfigRepo.save(newCfg);
                });
        long inboundCount = leadRepo.findByCommunityIdAndDeletedFalseOrderByCreatedAtDesc(communityId)
                .stream().filter(l -> "PORTAL".equals(l.getSource())).count();
        return toCfgDto(cfg, inboundCount);
    }

    @Transactional
    public CposCrmInboundConfigDto updateInboundConfig(AppUser user, List<String> agentPool) {
        requireCrmAdmin(user);
        CposCrmInboundConfig cfg = inboundConfigRepo.findByCommunityId(user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Integration config not found"));
        try {
            cfg.setAgentPool(MAPPER.writeValueAsString(agentPool));
            cfg.setUpdatedAt(LocalDateTime.now());
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid agent pool", e);
        }
        inboundConfigRepo.save(cfg);
        return toCfgDto(cfg, 0L);
    }

    @Transactional
    public CposCrmInboundConfigDto updateAutoWhatsapp(AppUser user, boolean enabled, String template) {
        requireCrmAdmin(user);
        CposCrmInboundConfig cfg = inboundConfigRepo.findByCommunityId(user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Integration config not found"));
        cfg.setAutoWhatsappEnabled(enabled);
        if (template != null && !template.isBlank()) cfg.setAutoWhatsappTemplate(template.trim());
        cfg.setUpdatedAt(LocalDateTime.now());
        inboundConfigRepo.save(cfg);
        return toCfgDto(cfg, 0L);
    }

    @Transactional
    public CposCrmLeadDto createInboundLead(String apiKey, CposCrmInboundLeadRequest req) {
        CposCrmInboundConfig cfg = inboundConfigRepo.findByApiKey(apiKey)
                .orElseThrow(() -> new ResourceNotFoundException("Invalid API key"));
        Community community = cfg.getCommunity();
        String portal = req.getPortal() != null ? req.getPortal().trim().toUpperCase(Locale.ROOT) : "PORTAL";

        // Deduplicate by portalLeadId, phone, or email
        Optional<CposCrmLead> existing = Optional.empty();
        if (req.getPortalLeadId() != null && !req.getPortalLeadId().isBlank()) {
            existing = leadRepo.findFirstByCommunityIdAndPortalLeadIdAndDeletedFalse(community.getId(), req.getPortalLeadId().trim());
        }
        if (existing.isEmpty() && req.getPhone() != null && !req.getPhone().isBlank()) {
            existing = leadRepo.findFirstByCommunityIdAndPhoneAndDeletedFalse(community.getId(), req.getPhone().trim());
        }
        if (existing.isEmpty() && req.getEmail() != null && !req.getEmail().isBlank()) {
            existing = leadRepo.findFirstByCommunityIdAndEmailAndDeletedFalse(community.getId(), req.getEmail().trim());
        }
        if (existing.isPresent()) {
            CposCrmLead dup = existing.get();
            activityRepo.save(CposCrmActivity.builder()
                    .lead(dup).activityType("NOTE")
                    .note("Duplicate inbound enquiry merged from " + portal
                            + (req.getPortalLeadId() != null ? " (Ref: " + req.getPortalLeadId() + ")" : ""))
                    .createdBy("System").build());
            return toLeadDto(dup);
        }

        List<String> pool = parsePool(cfg.getAgentPool());
        String assignedTo = pool.isEmpty() ? null : pool.get(cfg.getRrIndex() % pool.size());
        if (!pool.isEmpty()) {
            cfg.setRrIndex((cfg.getRrIndex() + 1) % pool.size());
            inboundConfigRepo.save(cfg);
        }

        String normalizedSource = (portal.contains("FACEBOOK") || portal.contains("INSTAGRAM") || portal.contains("GOOGLE"))
                ? "SOCIAL_MEDIA" : "PORTAL";
        double budgetLakhsRaw = req.getBudgetLakhs() != null ? req.getBudgetLakhs() : 0;
        int budgetLakhs = (int) budgetLakhsRaw;
        CposCrmLead lead = CposCrmLead.builder()
                .community(community)
                .leadName(req.getName() != null ? req.getName() : "Unknown")
                .phone(req.getPhone())
                .email(req.getEmail())
                .source(normalizedSource)
                .stage("NEW")
                .leadType(req.getPropertyType() != null ? req.getPropertyType() : "Residential")
                .budgetLakhs(budgetLakhs)
                .budgetDisplay(budgetLakhsRaw > 0 ? String.format("₹%.0f L", budgetLakhsRaw) : null)
                .assignedTo(assignedTo)
                .portalLeadId(req.getPortalLeadId())
                .daysInStage(0)
                .daysTotal(0)
                .build();
        CposCrmLead saved = leadRepo.save(lead);

        String note = String.format("Inbound lead from %s%s", portal,
                req.getPortalLeadId() != null ? " (Ref: " + req.getPortalLeadId() + ")" : "");
        activityRepo.save(CposCrmActivity.builder()
                .lead(saved)
                .activityType("NOTE")
                .note(note)
                .createdBy("System")
                .build());

        if (cfg.isAutoWhatsappEnabled() && saved.getPhone() != null && !saved.getPhone().isBlank()) {
            sendAutoWhatsappWelcome(saved, cfg.getAutoWhatsappTemplate());
        }

        if (assignedTo != null) {
            expoPushService.notifyCrmNewInboundLead(
                    findAgentUserId(community.getId(), assignedTo).orElse(null),
                    saved.getLeadName(), portal, saved.getId());
        }

        evaluateWorkflowRules(saved, "LEAD_CREATED");
        return toLeadDto(saved);
    }

    private void sendAutoWhatsappWelcome(CposCrmLead lead, String templateName) {
        String tpl = (templateName != null && !templateName.isBlank()) ? templateName : "crm_lead_welcome";
        String statusNote = "Auto-WhatsApp welcome queued (" + tpl + ")";
        if (whatsAppProvider != null) {
            try {
                var resp = whatsAppProvider.sendTemplateMessage(WhatsAppTemplateRequest.builder()
                        .recipientPhone(lead.getPhone())
                        .templateName(tpl)
                        .parameters(Map.of(
                                "title", "Welcome to " + lead.getCommunity().getName(),
                                "body", "Hi " + lead.getLeadName() + ", thanks for your property enquiry!"))
                        .build());
                statusNote = resp != null && resp.isSuccess()
                        ? "Auto-WhatsApp welcome sent (" + tpl + ")"
                        : "Auto-WhatsApp welcome logged (" + tpl + ")";
            } catch (Exception ignored) {}
        }
        activityRepo.save(CposCrmActivity.builder()
                .lead(lead).activityType("WHATSAPP")
                .note(statusNote).createdBy("System").build());
    }

    private List<String> parsePool(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return MAPPER.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private CposCrmInboundConfigDto toCfgDto(CposCrmInboundConfig cfg, long inboundCount) {
        return CposCrmInboundConfigDto.builder()
                .id(cfg.getId())
                .apiKey(cfg.getApiKey())
                .agentPool(parsePool(cfg.getAgentPool()))
                .rrIndex(cfg.getRrIndex())
                .totalInboundLeads(inboundCount)
                .autoWhatsappEnabled(cfg.isAutoWhatsappEnabled())
                .autoWhatsappTemplate(cfg.getAutoWhatsappTemplate())
                .build();
    }

    // ── Tags ──────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<CposCrmTagDto> getTags(AppUser user) {
        return tagRepo.findByCommunityId(user.getCommunity().getId())
                .stream().map(t -> CposCrmTagDto.builder()
                        .id(t.getId()).name(t.getName()).color(t.getColor()).build())
                .collect(Collectors.toList());
    }

    @Transactional
    public CposCrmTagDto createTag(AppUser user, String name, String color) {
        requireCrmAdmin(user);
        Long communityId = user.getCommunity().getId();
        if (tagRepo.existsByCommunityIdAndNameIgnoreCase(communityId, name)) {
            throw new IllegalArgumentException("Tag already exists: " + name);
        }
        Community community = communityRepo.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        CposCrmTag tag = CposCrmTag.builder()
                .community(community)
                .name(name)
                .color(color != null ? color : "#4F6AF5")
                .build();
        CposCrmTag saved = tagRepo.save(tag);
        return CposCrmTagDto.builder().id(saved.getId()).name(saved.getName()).color(saved.getColor()).build();
    }

    @Transactional
    public void deleteTag(AppUser user, Long tagId) {
        requireCrmAdmin(user);
        CposCrmTag tag = tagRepo.findByCommunityIdAndId(user.getCommunity().getId(), tagId)
                .orElseThrow(() -> new ResourceNotFoundException("Tag not found: " + tagId));
        tagRepo.delete(tag);
    }

    @Transactional
    public CposCrmLeadDto addTagToLead(AppUser user, Long leadId, Long tagId) {
        Long communityId = user.getCommunity().getId();
        CposCrmLead lead = leadFor(user, leadId);
        CposCrmTag tag = tagRepo.findByCommunityIdAndId(communityId, tagId)
                .orElseThrow(() -> new ResourceNotFoundException("Tag not found: " + tagId));
        lead.getTags().add(tag);
        return toLeadDto(leadRepo.save(lead));
    }

    @Transactional
    public CposCrmLeadDto removeTagFromLead(AppUser user, Long leadId, Long tagId) {
        Long communityId = user.getCommunity().getId();
        CposCrmLead lead = leadFor(user, leadId);
        lead.getTags().removeIf(t -> t.getId().equals(tagId));
        return toLeadDto(leadRepo.save(lead));
    }

    // ── Lead Deduplication + CSV Import ───────────────────────────────────

    @Transactional(readOnly = true)
    public boolean isDuplicateLead(Long communityId, String phone, String email) {
        if (phone != null && !phone.isBlank() &&
                leadRepo.existsByCommunityIdAndPhoneAndDeletedFalse(communityId, phone)) return true;
        if (email != null && !email.isBlank() &&
                leadRepo.existsByCommunityIdAndEmailAndDeletedFalse(communityId, email)) return true;
        return false;
    }

    @Transactional
    public CrmImportResultDto importLeadsCsv(AppUser user, String csvContent) {
        requireCrmAdmin(user);
        Long communityId = user.getCommunity().getId();
        Community community = communityRepo.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));

        int created = 0, duplicates = 0, errors = 0;
        List<String> errorMessages = new ArrayList<>();

        String[] lines = csvContent.split("\n");
        if (lines.length < 2) {
            return CrmImportResultDto.builder().created(0).duplicates(0).errors(1)
                    .errorMessages(List.of("CSV has no data rows")).build();
        }

        // parse header row
        String[] headers = lines[0].trim().split(",");
        Map<String, Integer> idx = new HashMap<>();
        for (int i = 0; i < headers.length; i++) {
            idx.put(headers[i].trim().toLowerCase().replace(" ", "_").replace("(", "").replace(")", ""), i);
        }

        for (int row = 1; row < lines.length; row++) {
            String line = lines[row].trim();
            if (line.isEmpty()) continue;
            try {
                String[] cols = parseCsvRow(line);
                String leadName = getCol(cols, idx, "lead_name", "name");
                String phone    = getCol(cols, idx, "phone");
                String email    = getCol(cols, idx, "email");

                if (leadName == null || leadName.isBlank()) {
                    errorMessages.add("Row " + row + ": missing lead name");
                    errors++;
                    continue;
                }
                if (isDuplicateLead(communityId, phone, email)) {
                    duplicates++;
                    continue;
                }

                String source = getCol(cols, idx, "source");
                String stage  = getCol(cols, idx, "stage");
                String budget = getCol(cols, idx, "budget_l", "budget");
                int budgetLakhs = 0;
                if (budget != null && !budget.isBlank()) {
                    try { budgetLakhs = (int) Double.parseDouble(budget); } catch (NumberFormatException ignored) {}
                }

                CposCrmLead lead = CposCrmLead.builder()
                        .community(community)
                        .leadName(leadName)
                        .phone(phone)
                        .email(email)
                        .source(source != null ? source.toUpperCase() : "PORTAL")
                        .stage(stage != null && STAGE_ORDER.contains(stage.toUpperCase()) ? stage.toUpperCase() : "NEW")
                        .leadType("APARTMENT")
                        .budgetLakhs(budgetLakhs)
                        .budgetDisplay(budgetLakhs > 0 ? String.format("₹%d L", budgetLakhs) : null)
                        .assignedTo(getCol(cols, idx, "assigned_to"))
                        .build();
                leadRepo.save(lead);
                created++;
            } catch (Exception e) {
                errorMessages.add("Row " + row + ": " + e.getMessage());
                errors++;
            }
        }
        return CrmImportResultDto.builder()
                .created(created).duplicates(duplicates).errors(errors)
                .errorMessages(errorMessages).build();
    }

    private String getCol(String[] cols, Map<String, Integer> idx, String... keys) {
        for (String key : keys) {
            Integer i = idx.get(key);
            if (i != null && i < cols.length) {
                String v = cols[i].trim().replaceAll("^\"|\"$", "");
                if (!v.isBlank()) return v;
            }
        }
        return null;
    }

    private String[] parseCsvRow(String line) {
        List<String> cols = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') { inQuotes = !inQuotes; }
            else if (c == ',' && !inQuotes) { cols.add(cur.toString()); cur.setLength(0); }
            else { cur.append(c); }
        }
        cols.add(cur.toString());
        return cols.toArray(new String[0]);
    }

    // ── Deal Rotting Alerts ───────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<CposCrmLeadDto> getStaleLeads(AppUser user, int staleDays) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(staleDays);
        boolean admin = isCrmAdmin(user);
        String agent = agentNameOf(user);
        return leadRepo.findStaleLeads(user.getCommunity().getId(), cutoff)
                .stream()
                .filter(l -> admin || Objects.equals(l.getAssignedTo(), agent))
                .map(this::toLeadDto).collect(Collectors.toList());
    }

    // ── Sales Targets + Leaderboard ───────────────────────────────────────

    @Transactional
    public CposCrmSalesTargetDto upsertSalesTarget(AppUser user, String agentName,
                                                    int month, int year,
                                                    int targetLeadsClosed, int targetRevenueLakhs) {
        if (!isCrmAdmin(user)) throw new ResourceNotFoundException("Admin only");
        Long communityId = user.getCommunity().getId();
        Community community = communityRepo.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        CposCrmSalesTarget target = salesTargetRepo
                .findByCommunityIdAndAgentNameAndPeriodMonthAndPeriodYear(communityId, agentName, month, year)
                .orElseGet(() -> CposCrmSalesTarget.builder()
                        .community(community).agentName(agentName)
                        .periodMonth(month).periodYear(year).build());
        target.setTargetLeadsClosed(targetLeadsClosed);
        target.setTargetRevenueLakhs(targetRevenueLakhs);
        CposCrmSalesTarget saved = salesTargetRepo.save(target);
        return toTargetDto(communityId, saved);
    }

    @Transactional(readOnly = true)
    public List<CposCrmSalesTargetDto> getSalesTargets(AppUser user, int month, int year) {
        Long communityId = user.getCommunity().getId();
        return salesTargetRepo.findByCommunityIdAndPeriodMonthAndPeriodYear(communityId, month, year)
                .stream().map(t -> toTargetDto(communityId, t)).collect(Collectors.toList());
    }

    private CposCrmSalesTargetDto toTargetDto(Long communityId, CposCrmSalesTarget t) {
        long actualClosed = leadRepo.countClosedByAgentInMonth(communityId, t.getAgentName(),
                t.getPeriodMonth(), t.getPeriodYear());
        Long actualRevRaw = leadRepo.sumRevenueByAgentInMonth(communityId, t.getAgentName(),
                t.getPeriodMonth(), t.getPeriodYear());
        long actualRev = actualRevRaw != null ? actualRevRaw : 0L;
        int closedPct  = t.getTargetLeadsClosed()  > 0 ? (int) Math.min(100, actualClosed * 100L / t.getTargetLeadsClosed())  : 0;
        int revPct     = t.getTargetRevenueLakhs()  > 0 ? (int) Math.min(100, actualRev    * 100L / t.getTargetRevenueLakhs()) : 0;
        return CposCrmSalesTargetDto.builder()
                .id(t.getId()).agentName(t.getAgentName())
                .periodMonth(t.getPeriodMonth()).periodYear(t.getPeriodYear())
                .targetLeadsClosed(t.getTargetLeadsClosed()).targetRevenueLakhs(t.getTargetRevenueLakhs())
                .actualLeadsClosed(actualClosed).actualRevenueLakhs(actualRev)
                .closedPct(closedPct).revenuePct(revPct).build();
    }

    @Transactional(readOnly = true)
    public List<CposCrmAnalyticsDto.LeaderboardEntryDto> getLeaderboard(AppUser user, int month, int year) {
        Long communityId = user.getCommunity().getId();
        List<Object[]> rows = leadRepo.leaderboardForMonth(communityId, month, year);
        List<CposCrmAnalyticsDto.LeaderboardEntryDto> result = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Object[] row = rows.get(i);
            String agent    = (String) row[0];
            long closed     = ((Number) row[1]).longValue();
            long revenue    = row[2] != null ? ((Number) row[2]).longValue() : 0L;
            long total      = leadRepo.countByCommunityIdAndDeletedFalse(communityId);
            result.add(CposCrmAnalyticsDto.LeaderboardEntryDto.builder()
                    .rank(i + 1).agent(agent).closedLeads(closed)
                    .revenueLakhs(revenue).totalLeads(total)
                    .score((int) Math.min(100, closed * 10 + revenue / 10))
                    .build());
        }
        return result;
    }

    // ── Bulk Email Campaign ───────────────────────────────────────────────

    @Transactional
    public CrmEmailCampaignDto sendBulkEmailCampaign(AppUser user, Map<String, Object> body) {
        if (!isCrmAdmin(user)) throw new ResourceNotFoundException("Admin only");
        Long communityId = user.getCommunity().getId();
        Community community = communityRepo.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));

        String subject  = (String) body.getOrDefault("subject", "");
        String bodyHtml = (String) body.getOrDefault("bodyHtml", "");
        String filterStage  = (String) body.get("filterStage");
        String filterSource = (String) body.get("filterSource");

        List<CposCrmLead> leads = leadRepo.findForEmailCampaign(communityId,
                filterStage != null && !filterStage.isBlank() ? filterStage : null,
                filterSource != null && !filterSource.isBlank() ? filterSource : null);

        int sentCount = 0;
        String senderName = user.getFullName() != null ? user.getFullName() : user.getEmail();
        for (CposCrmLead lead : leads) {
            if (lead.getEmail() == null || lead.getEmail().isBlank()) continue;
            try {
                String personalised = bodyHtml.replace("{{name}}", lead.getLeadName())
                        .replace("{{phone}}", lead.getPhone() != null ? lead.getPhone() : "");
                emailService.send(EmailMessage.builder()
                        .to(lead.getEmail())
                        .subject(subject)
                        .htmlBody(personalised)
                        .build());
                sentCount++;
            } catch (Exception ignored) {}
        }

        CposCrmEmailCampaign campaign = CposCrmEmailCampaign.builder()
                .community(community)
                .subject(subject)
                .bodyHtml(bodyHtml)
                .filterStage(filterStage)
                .filterSource(filterSource)
                .sentCount(sentCount)
                .createdBy(senderName)
                .build();
        CposCrmEmailCampaign saved = emailCampaignRepo.save(campaign);
        return CrmEmailCampaignDto.builder()
                .id(saved.getId()).subject(saved.getSubject()).bodyHtml(saved.getBodyHtml())
                .filterStage(saved.getFilterStage()).filterSource(saved.getFilterSource())
                .sentCount(saved.getSentCount()).createdBy(saved.getCreatedBy()).sentAt(saved.getSentAt())
                .build();
    }

    @Transactional(readOnly = true)
    public List<CrmEmailCampaignDto> getEmailCampaigns(AppUser user) {
        return emailCampaignRepo.findByCommunityIdOrderBySentAtDesc(user.getCommunity().getId())
                .stream().map(c -> CrmEmailCampaignDto.builder()
                        .id(c.getId()).subject(c.getSubject()).filterStage(c.getFilterStage())
                        .filterSource(c.getFilterSource()).sentCount(c.getSentCount())
                        .createdBy(c.getCreatedBy()).sentAt(c.getSentAt()).build())
                .collect(Collectors.toList());
    }

    // ── SMS ───────────────────────────────────────────────────────────────

    public void sendLeadSms(AppUser user, Long leadId, String message) {
        CposCrmLead lead = leadFor(user, leadId);
        if (lead.getPhone() == null || lead.getPhone().isBlank())
            throw new IllegalArgumentException("Lead has no phone number");
        smsProvider.send(SmsSendRequest.builder()
                .to(lead.getPhone()).body(message).build());
        CposCrmActivity activity = CposCrmActivity.builder()
                .lead(lead).activityType("NOTE")
                .note("SMS sent: " + message)
                .createdBy(user.getFullName() != null ? user.getFullName() : user.getEmail())
                .build();
        activityRepo.save(activity);
    }

    // ── Approval Workflows ────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<CposCrmLeadDto> getLeadsAwaitingApproval(AppUser user) {
        requireCrmAdmin(user);
        Long communityId = user.getCommunity().getId();
        return leadRepo.findByCommunityIdAndDeletedFalseOrderByCreatedAtDesc(communityId)
                .stream()
                .filter(l -> "PENDING_APPROVAL".equals(l.getApprovalStatus()))
                .map(this::toLeadDto)
                .collect(Collectors.toList());
    }

    @Transactional
    public CposCrmLeadDto requestApproval(AppUser user, Long leadId, String reason) {
        CposCrmLead lead = leadFor(user, leadId);
        if (STAGE_ORDER.indexOf(lead.getStage()) < STAGE_ORDER.indexOf("QUALIFIED")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Lead must be qualified before requesting approval");
        }
        if ("PENDING_APPROVAL".equals(lead.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Approval is already pending");
        }
        if ("APPROVED".equals(lead.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Lead is already approved");
        }
        lead.setApprovalStatus("PENDING_APPROVAL");
        lead.setApprovalReason(reason);
        leadRepo.save(lead);
        CposCrmActivity activity = CposCrmActivity.builder()
                .lead(lead).activityType("NOTE")
                .note("Approval requested: " + reason)
                .createdBy(user.getFullName() != null ? user.getFullName() : user.getEmail())
                .build();
        activityRepo.save(activity);
        // notify admins
        appUserRepo.findByCommunityIdAndIsActiveTrue(user.getCommunity().getId()).stream()
                .filter(CposCrmServiceImpl::isCrmAdmin)
                .forEach(admin -> {
                    try {
                        expoPushService.sendToUser(admin.getId(),
                                "Approval Required",
                                lead.getLeadName() + " needs sign-off before NEGOTIATION",
                                Map.of("type", "CRM_APPROVAL_REQUEST", "leadId", lead.getId()),
                                "default");
                    } catch (Exception ignored) {}
                });
        return toLeadDto(lead);
    }

    @Transactional
    public CposCrmLeadDto approveOrRejectLead(AppUser user, Long leadId, boolean approve, String comment) {
        if (!isCrmAdmin(user)) throw new ResourceNotFoundException("Admin only");
        CposCrmLead lead = leadFor(user, leadId);
        if (!"PENDING_APPROVAL".equals(lead.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Lead has no pending approval request");
        }
        lead.setApprovalStatus(approve ? "APPROVED" : "REJECTED");
        lead.setApprovalComment(comment);
        if (approve) lead.setStage("NEGOTIATION");
        leadRepo.save(lead);
        CposCrmActivity activity = CposCrmActivity.builder()
                .lead(lead).activityType("NOTE")
                .note((approve ? "✓ Approved" : "✗ Rejected") + (comment != null ? ": " + comment : ""))
                .createdBy(user.getFullName() != null ? user.getFullName() : user.getEmail())
                .build();
        activityRepo.save(activity);
        return toLeadDto(lead);
    }

    // ── Email Drip Sequences ──────────────────────────────────────────────

    @Transactional
    public CposCrmDripSequenceDto createDripSequence(AppUser user, CposCrmDripSequenceDto req) {
        if (!isCrmAdmin(user)) throw new ResourceNotFoundException("Admin only");
        Long communityId = user.getCommunity().getId();
        Community community = communityRepo.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        CposCrmDripSequence seq = CposCrmDripSequence.builder()
                .community(community).name(req.getName())
                .triggerStage(req.getTriggerStage()).active(true)
                .build();
        seq = dripSequenceRepo.save(seq);
        if (req.getSteps() != null) {
            CposCrmDripSequence finalSeq = seq;
            List<CposCrmDripStep> steps = req.getSteps().stream().map(s ->
                    CposCrmDripStep.builder()
                            .sequence(finalSeq).delayDays(s.getDelayDays())
                            .subject(s.getSubject()).bodyHtml(s.getBodyHtml())
                            .build()
            ).collect(Collectors.toList());
            dripStepRepo.saveAll(steps);
            seq.setSteps(steps);
        }
        return toDripDto(seq);
    }

    @Transactional(readOnly = true)
    public List<CposCrmDripSequenceDto> getDripSequences(AppUser user) {
        return dripSequenceRepo.findByCommunityIdOrderByNameAsc(user.getCommunity().getId())
                .stream().map(this::toDripDto).collect(Collectors.toList());
    }

    @Transactional
    public void deleteDripSequence(AppUser user, Long seqId) {
        if (!isCrmAdmin(user)) throw new ResourceNotFoundException("Admin only");
        CposCrmDripSequence seq = dripSequenceRepo.findByCommunityIdAndId(user.getCommunity().getId(), seqId)
                .orElseThrow(() -> new ResourceNotFoundException("Sequence not found"));
        dripSequenceRepo.delete(seq);
    }

    private CposCrmDripSequenceDto toDripDto(CposCrmDripSequence seq) {
        List<CposCrmDripSequenceDto.StepDto> steps = seq.getSteps() == null ? List.of() :
                seq.getSteps().stream().map(s -> CposCrmDripSequenceDto.StepDto.builder()
                        .id(s.getId()).delayDays(s.getDelayDays())
                        .subject(s.getSubject()).bodyHtml(s.getBodyHtml()).build())
                .collect(Collectors.toList());
        return CposCrmDripSequenceDto.builder()
                .id(seq.getId()).name(seq.getName())
                .triggerStage(seq.getTriggerStage()).active(seq.isActive())
                .steps(steps).build();
    }

    // ── Custom & Project-Scoped Pipelines ─────────────────────────────────

    @Transactional(readOnly = true)
    public List<CposCrmPipelineDto> getPipelines(AppUser user) {
        if (pipelineRepo == null) return List.of();
        return pipelineRepo.findByCommunityIdOrderByCreatedAtAsc(user.getCommunity().getId())
                .stream().map(this::toPipelineDto).collect(Collectors.toList());
    }

    @Transactional
    public CposCrmPipelineDto createPipeline(AppUser user, CposCrmPipelineDto req) {
        requireCrmAdmin(user);
        Long communityId = user.getCommunity().getId();
        Community community = communityRepo.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        try {
            String stagesJson = MAPPER.writeValueAsString(req.getStages() != null ? req.getStages() : List.of());
            CposCrmPipeline p = CposCrmPipeline.builder()
                    .community(community)
                    .name(req.getName())
                    .projectName(req.getProjectName())
                    .pipelineType(req.getPipelineType() != null ? req.getPipelineType() : "SALE")
                    .stagesJson(stagesJson)
                    .defaultPipeline(req.isDefaultPipeline())
                    .build();
            return toPipelineDto(pipelineRepo.save(p));
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid pipeline stages", e);
        }
    }

    @Transactional
    public void deletePipeline(AppUser user, Long pipelineId) {
        requireCrmAdmin(user);
        CposCrmPipeline p = pipelineRepo.findByIdAndCommunityId(pipelineId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Pipeline not found: " + pipelineId));
        pipelineRepo.delete(p);
    }

    private CposCrmPipelineDto toPipelineDto(CposCrmPipeline p) {
        List<CposCrmPipelineDto.StageDef> stages = List.of();
        try {
            stages = MAPPER.readValue(p.getStagesJson(), new TypeReference<>() {});
        } catch (Exception ignored) {}
        return CposCrmPipelineDto.builder()
                .id(p.getId()).name(p.getName()).projectName(p.getProjectName())
                .pipelineType(p.getPipelineType()).defaultPipeline(p.isDefaultPipeline())
                .stages(stages).build();
    }

    private List<String> parsePipelineStageKeys(String stagesJson) {
        if (stagesJson == null || stagesJson.isBlank()) return List.of();
        try {
            List<CposCrmPipelineDto.StageDef> defs = MAPPER.readValue(stagesJson, new TypeReference<>() {});
            return defs.stream().map(d -> d.getKey().toUpperCase(Locale.ROOT)).collect(Collectors.toList());
        } catch (Exception e) {
            return List.of();
        }
    }

    // ── Property / Unit Inventory Linked to Leads ─────────────────────────

    @Transactional(readOnly = true)
    public List<CposCrmUnitDto> getUnits(AppUser user, String projectName) {
        if (unitRepo == null) return List.of();
        return unitRepo.findByCommunityIdOrderByProjectNameAscTowerAscFloorNumberAscUnitNumberAsc(user.getCommunity().getId())
                .stream()
                .filter(u -> projectName == null || projectName.isBlank() || projectName.equalsIgnoreCase(u.getProjectName()))
                .map(this::toUnitDto)
                .collect(Collectors.toList());
    }

    @Transactional
    public CposCrmUnitDto createUnit(AppUser user, CposCrmUnitDto req) {
        requireCrmAdmin(user);
        Community community = communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        CposCrmUnit unit = CposCrmUnit.builder()
                .community(community)
                .projectName(req.getProjectName() != null ? req.getProjectName() : "Phase 1")
                .tower(req.getTower() != null ? req.getTower() : "Tower A")
                .floorNumber(req.getFloorNumber() != null ? req.getFloorNumber() : 1)
                .unitNumber(req.getUnitNumber())
                .configuration(req.getConfiguration() != null ? req.getConfiguration() : "3BHK")
                .carpetAreaSqft(req.getCarpetAreaSqft() != null ? req.getCarpetAreaSqft() : 1400)
                .basePriceLakhs(req.getBasePriceLakhs() != null ? req.getBasePriceLakhs() : new BigDecimal("100.00"))
                .status("AVAILABLE")
                .build();
        return toUnitDto(unitRepo.save(unit));
    }

    @Transactional
    public CposCrmLeadDto linkUnitToLead(AppUser user, Long leadId, Long unitId) {
        CposCrmLead lead = leadFor(user, leadId);
        CposCrmUnit unit = unitRepo.findByIdAndCommunityId(unitId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Unit not found: " + unitId));
        if ("BOOKED".equals(unit.getStatus()) || "SOLD".equals(unit.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Unit " + unit.getUnitNumber() + " is already " + unit.getStatus());
        }
        if ("SOFT_HOLD".equals(unit.getStatus()) && unit.getHeldByLeadId() != null && !unit.getHeldByLeadId().equals(leadId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Unit " + unit.getUnitNumber() + " is held by another lead");
        }
        unit.setStatus("SOFT_HOLD");
        unit.setHeldByLeadId(leadId);
        unit.setHoldExpiresAt(LocalDateTime.now().plusHours(48));
        unitRepo.save(unit);

        lead.setUnitId(unit.getId());
        lead.setUnitNumber(unit.getUnitNumber());
        if (lead.getProjectName() == null || lead.getProjectName().isBlank()) {
            lead.setProjectName(unit.getProjectName());
        }
        if (lead.getBudgetLakhs() == null || lead.getBudgetLakhs() == 0) {
            lead.setBudgetLakhs(unit.getBasePriceLakhs().intValue());
            lead.setBudgetDisplay("₹" + unit.getBasePriceLakhs().intValue() + " L");
        }
        leadRepo.save(lead);
        activityRepo.save(CposCrmActivity.builder()
                .lead(lead).activityType("NOTE")
                .note("Soft-held unit " + unit.getUnitNumber() + " (" + unit.getProjectName() + ")")
                .createdBy(agentNameOf(user)).build());
        return toLeadDto(lead);
    }

    @Transactional
    public CposCrmUnitDto releaseUnit(AppUser user, Long unitId) {
        CposCrmUnit unit = unitRepo.findByIdAndCommunityId(unitId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Unit not found: " + unitId));
        unit.setStatus("AVAILABLE");
        unit.setHeldByLeadId(null);
        unit.setHoldExpiresAt(null);
        return toUnitDto(unitRepo.save(unit));
    }

    private CposCrmUnitDto toUnitDto(CposCrmUnit u) {
        return CposCrmUnitDto.builder()
                .id(u.getId()).projectName(u.getProjectName()).tower(u.getTower())
                .floorNumber(u.getFloorNumber()).unitNumber(u.getUnitNumber())
                .configuration(u.getConfiguration()).carpetAreaSqft(u.getCarpetAreaSqft())
                .basePriceLakhs(u.getBasePriceLakhs()).status(u.getStatus())
                .heldByLeadId(u.getHeldByLeadId()).holdExpiresAt(u.getHoldExpiresAt()).build();
    }

    // ── Site Visit Scheduling / Calendar ──────────────────────────────────

    @Transactional(readOnly = true)
    public List<CposCrmSiteVisitDto> getSiteVisits(AppUser user, String agentName) {
        if (siteVisitRepo == null) return List.of();
        boolean admin = isCrmAdmin(user);
        String caller = agentNameOf(user);
        return siteVisitRepo.findByCommunityIdOrderByScheduledAtAsc(user.getCommunity().getId())
                .stream()
                .filter(v -> admin || Objects.equals(v.getAgentName(), caller) || Objects.equals(v.getLead().getAssignedTo(), caller))
                .filter(v -> agentName == null || agentName.isBlank() || agentName.equalsIgnoreCase(v.getAgentName()))
                .map(this::toSiteVisitDto)
                .collect(Collectors.toList());
    }

    @Transactional
    public CposCrmSiteVisitDto scheduleSiteVisit(AppUser user, Long leadId, CposCrmSiteVisitDto req) {
        CposCrmLead lead = leadFor(user, leadId);
        if (req.getScheduledAt() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "scheduledAt is required");
        }
        int duration = req.getDurationMin() != null && req.getDurationMin() > 0 ? req.getDurationMin() : 45;
        String agent = req.getAgentName() != null && !req.getAgentName().isBlank()
                ? req.getAgentName() : (lead.getAssignedTo() != null ? lead.getAssignedTo() : agentNameOf(user));
        Long unitId = req.getUnitId() != null ? req.getUnitId() : lead.getUnitId();
        String unitNumber = req.getUnitNumber() != null ? req.getUnitNumber() : lead.getUnitNumber();
        String projectName = req.getProjectName() != null ? req.getProjectName() : lead.getProjectName();

        // Check overlapping scheduled visits for same agent or unit
        LocalDateTime windowStart = req.getScheduledAt().minusMinutes(duration - 1L);
        LocalDateTime windowEnd = req.getScheduledAt().plusMinutes(duration - 1L);
        List<CposCrmSiteVisit> nearby = siteVisitRepo.findByCommunityIdAndStatusAndScheduledAtBetween(
                user.getCommunity().getId(), "SCHEDULED", windowStart, windowEnd);
        for (CposCrmSiteVisit existing : nearby) {
            if (Objects.equals(existing.getAgentName(), agent)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Agent " + agent + " already has a site visit scheduled at " + existing.getScheduledAt());
            }
            if (unitId != null && Objects.equals(unitId, existing.getUnitId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Unit " + unitNumber + " already has a site visit scheduled at " + existing.getScheduledAt());
            }
        }

        CposCrmSiteVisit visit = CposCrmSiteVisit.builder()
                .community(lead.getCommunity())
                .lead(lead)
                .unitId(unitId)
                .unitNumber(unitNumber)
                .projectName(projectName)
                .agentName(agent)
                .scheduledAt(req.getScheduledAt())
                .durationMin(duration)
                .status("SCHEDULED")
                .notes(req.getNotes())
                .build();
        CposCrmSiteVisit saved = siteVisitRepo.save(visit);

        applyEngagementBoost(lead, 12);
        leadRepo.save(lead);
        activityRepo.save(CposCrmActivity.builder()
                .lead(lead).activityType("VISIT")
                .note("Site visit scheduled for " + req.getScheduledAt()
                        + (unitNumber != null ? " (Unit " + unitNumber + ")" : ""))
                .createdBy(agentNameOf(user)).build());
        evaluateWorkflowRules(lead, "SITE_VISIT_SCHEDULED");
        return toSiteVisitDto(saved);
    }

    @Transactional
    public CposCrmSiteVisitDto updateSiteVisitStatus(AppUser user, Long visitId, String status, String feedback) {
        CposCrmSiteVisit visit = siteVisitRepo.findByIdAndCommunityId(visitId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Site visit not found: " + visitId));
        leadFor(user, visit.getLead().getId());
        String norm = status.trim().toUpperCase(Locale.ROOT);
        visit.setStatus(norm);
        if (feedback != null) visit.setFeedback(feedback);
        if ("COMPLETED".equals(norm)) {
            applyEngagementBoost(visit.getLead(), 10);
            leadRepo.save(visit.getLead());
        } else if ("NO_SHOW".equals(norm)) {
            applyEngagementBoost(visit.getLead(), -5);
            leadRepo.save(visit.getLead());
        }
        return toSiteVisitDto(siteVisitRepo.save(visit));
    }

    private CposCrmSiteVisitDto toSiteVisitDto(CposCrmSiteVisit v) {
        return CposCrmSiteVisitDto.builder()
                .id(v.getId()).leadId(v.getLead().getId()).leadName(v.getLead().getLeadName())
                .unitId(v.getUnitId()).unitNumber(v.getUnitNumber()).projectName(v.getProjectName())
                .agentName(v.getAgentName()).scheduledAt(v.getScheduledAt()).durationMin(v.getDurationMin())
                .status(v.getStatus()).notes(v.getNotes()).feedback(v.getFeedback()).build();
    }

    // ── Cost Sheet / Payment Plan Generator ───────────────────────────────

    @Transactional
    public CposCrmCostSheetDto generateCostSheet(AppUser user, Long leadId, Map<String, Object> req) {
        CposCrmLead lead = leadFor(user, leadId);
        BigDecimal base = toDecimal(req.get("basePriceLakhs"),
                lead.getBudgetLakhs() != null && lead.getBudgetLakhs() > 0
                        ? BigDecimal.valueOf(lead.getBudgetLakhs()) : new BigDecimal("100.00"));
        BigDecimal floorRise = toDecimal(req.get("floorRiseLakhs"), new BigDecimal("3.50"));
        BigDecimal parkingAndAmenities = toDecimal(req.get("amenitiesAndParkingLakhs"), new BigDecimal("5.00"));
        BigDecimal gstPct = toDecimal(req.get("gstPct"), new BigDecimal("5.00"));
        BigDecimal stampDutyPct = toDecimal(req.get("stampDutyPct"), new BigDecimal("6.00"));
        BigDecimal registration = toDecimal(req.get("registrationLakhs"), new BigDecimal("1.00"));

        BigDecimal taxable = base.add(floorRise).add(parkingAndAmenities);
        BigDecimal gst = taxable.multiply(gstPct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal stampDuty = taxable.multiply(stampDutyPct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal total = taxable.add(gst).add(stampDuty).add(registration);

        List<CposCrmCostSheetDto.PaymentMilestone> plan = List.of(
                milestone("Booking Token (10%)", new BigDecimal("10"), total),
                milestone("Agreement Execution (15%)", new BigDecimal("15"), total),
                milestone("Plinth & Structural Slabs (45%)", new BigDecimal("45"), total),
                milestone("Brickwork & Finishing (20%)", new BigDecimal("20"), total),
                milestone("Possession & Registration (10%)", new BigDecimal("10"), total)
        );

        applyEngagementBoost(lead, 15);
        leadRepo.save(lead);
        activityRepo.save(CposCrmActivity.builder()
                .lead(lead).activityType("OFFER")
                .note("Generated Cost Sheet: Total ₹" + total + " L (Base ₹" + base + " L)")
                .createdBy(agentNameOf(user)).build());

        return CposCrmCostSheetDto.builder()
                .leadId(lead.getId()).leadName(lead.getLeadName())
                .unitNumber(lead.getUnitNumber()).projectName(lead.getProjectName())
                .basePriceLakhs(base).floorRiseLakhs(floorRise)
                .amenitiesAndParkingLakhs(parkingAndAmenities).taxableValueLakhs(taxable)
                .gstPct(gstPct).gstLakhs(gst)
                .stampDutyPct(stampDutyPct).stampDutyLakhs(stampDuty)
                .registrationLakhs(registration).totalAllInclusiveLakhs(total)
                .paymentPlan(plan).build();
    }

    private static CposCrmCostSheetDto.PaymentMilestone milestone(String label, BigDecimal pct, BigDecimal total) {
        return CposCrmCostSheetDto.PaymentMilestone.builder()
                .milestone(label).percentage(pct)
                .amountLakhs(total.multiply(pct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP))
                .build();
    }

    private static BigDecimal toDecimal(Object val, BigDecimal fallback) {
        if (val == null) return fallback;
        try { return new BigDecimal(String.valueOf(val)); } catch (Exception e) { return fallback; }
    }

    // ── Pre-Launch Interest Registration ──────────────────────────────────

    @Transactional(readOnly = true)
    public List<CposCrmPrelaunchDto> getPrelaunchRegistrations(AppUser user, String projectName) {
        if (prelaunchRepo == null) return List.of();
        return prelaunchRepo.findByCommunityIdOrderByCreatedAtDesc(user.getCommunity().getId())
                .stream()
                .filter(r -> projectName == null || projectName.isBlank() || projectName.equalsIgnoreCase(r.getProjectName()))
                .map(this::toPrelaunchDto).collect(Collectors.toList());
    }

    @Transactional
    public CposCrmPrelaunchDto registerPrelaunch(AppUser user, CposCrmPrelaunchDto req) {
        Community community = communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        CposCrmPrelaunchRegistration reg = CposCrmPrelaunchRegistration.builder()
                .community(community)
                .projectName(req.getProjectName() != null ? req.getProjectName() : "Upcoming Phase")
                .fullName(req.getFullName())
                .phone(req.getPhone())
                .email(req.getEmail())
                .preferredConfig(req.getPreferredConfig())
                .budgetLakhs(req.getBudgetLakhs() != null ? req.getBudgetLakhs() : 0)
                .source(req.getSource() != null ? req.getSource() : "PRE_LAUNCH")
                .notes(req.getNotes())
                .build();
        return toPrelaunchDto(prelaunchRepo.save(reg));
    }

    @Transactional
    public CposCrmLeadDto convertPrelaunchToLead(AppUser user, Long regId) {
        CposCrmPrelaunchRegistration reg = prelaunchRepo.findByIdAndCommunityId(regId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found: " + regId));
        if ("CONVERTED".equals(reg.getStatus()) && reg.getConvertedLeadId() != null) {
            return getLeadById(user, reg.getConvertedLeadId());
        }
        CposCrmLead lead = leadRepo.save(CposCrmLead.builder()
                .community(reg.getCommunity())
                .leadName(reg.getFullName())
                .phone(reg.getPhone())
                .email(reg.getEmail())
                .source("PRE_LAUNCH")
                .stage("NEW")
                .leadType(reg.getPreferredConfig() != null ? reg.getPreferredConfig() : "APARTMENT")
                .budgetLakhs(reg.getBudgetLakhs())
                .budgetDisplay(reg.getBudgetLakhs() > 0 ? "₹" + reg.getBudgetLakhs() + " L" : null)
                .projectName(reg.getProjectName())
                .assignedTo(agentNameOf(user))
                .build());
        reg.setStatus("CONVERTED");
        reg.setConvertedLeadId(lead.getId());
        prelaunchRepo.save(reg);
        return toLeadDto(lead);
    }

    private CposCrmPrelaunchDto toPrelaunchDto(CposCrmPrelaunchRegistration r) {
        return CposCrmPrelaunchDto.builder()
                .id(r.getId()).projectName(r.getProjectName()).fullName(r.getFullName())
                .phone(r.getPhone()).email(r.getEmail()).preferredConfig(r.getPreferredConfig())
                .budgetLakhs(r.getBudgetLakhs()).source(r.getSource()).status(r.getStatus())
                .convertedLeadId(r.getConvertedLeadId()).notes(r.getNotes()).createdAt(r.getCreatedAt()).build();
    }

    // ── Indian Portal Email Parser (99acres / MagicBricks / Housing / IndiaMART) ──

    @Transactional
    public CposCrmLeadDto parsePortalEmailAndCreate(AppUser user, String rawEmailText, String portalHint) {
        requireCrmAdmin(user);
        String text = rawEmailText == null ? "" : rawEmailText;
        String portal = portalHint != null && !portalHint.isBlank() ? portalHint.toUpperCase(Locale.ROOT)
                : text.toLowerCase(Locale.ROOT).contains("magicbricks") ? "MAGICBRICKS"
                : text.toLowerCase(Locale.ROOT).contains("99acres") ? "99ACRES"
                : text.toLowerCase(Locale.ROOT).contains("housing") ? "HOUSING"
                : text.toLowerCase(Locale.ROOT).contains("indiamart") ? "INDIAMART" : "PORTAL";

        String name = extractPattern(text, "(?im)^(?:name|buyer|lead)\\s*[:\\-]\\s*(.+)$", "Portal Prospect");
        String phone = extractPattern(text, "(\\+?91[\\s\\-]?[6-9]\\d{9}|\\b[6-9]\\d{9}\\b)", null);
        String email = extractPattern(text, "([A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,})", null);
        String budgetStr = extractPattern(text, "(?i)(\\d{2,4})\\s*(?:L|Lakhs?|Lac)", null);
        int budgetLakhs = budgetStr != null ? Integer.parseInt(budgetStr) : 0;

        CposCrmInboundConfigDto cfg = getOrCreateInboundConfig(user);
        CposCrmInboundLeadRequest req = new CposCrmInboundLeadRequest();
        req.setName(name);
        req.setPhone(phone);
        req.setEmail(email);
        req.setBudgetLakhs((double) budgetLakhs);
        req.setPortal(portal);
        req.setPropertyType("APARTMENT");
        return createInboundLead(cfg.getApiKey(), req);
    }

    private static String extractPattern(String text, String regex, String fallback) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1).trim() : fallback;
    }

    // ── Visual Workflow Automation Rules ──────────────────────────────────

    @Transactional(readOnly = true)
    public List<CposCrmWorkflowRuleDto> getWorkflowRules(AppUser user) {
        if (workflowRuleRepo == null) return List.of();
        return workflowRuleRepo.findByCommunityIdOrderByCreatedAtDesc(user.getCommunity().getId())
                .stream().map(this::toWorkflowDto).collect(Collectors.toList());
    }

    @Transactional
    public CposCrmWorkflowRuleDto createWorkflowRule(AppUser user, CposCrmWorkflowRuleDto req) {
        requireCrmAdmin(user);
        Community community = communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        try {
            String cfgJson = MAPPER.writeValueAsString(req.getActionConfig() != null ? req.getActionConfig() : Map.of());
            CposCrmWorkflowRule rule = CposCrmWorkflowRule.builder()
                    .community(community)
                    .name(req.getName())
                    .triggerEvent(req.getTriggerEvent())
                    .conditionStage(req.getConditionStage())
                    .conditionMinBudgetLakhs(req.getConditionMinBudgetLakhs())
                    .actionType(req.getActionType())
                    .actionConfigJson(cfgJson)
                    .active(true)
                    .build();
            return toWorkflowDto(workflowRuleRepo.save(rule));
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid workflow rule", e);
        }
    }

    @Transactional
    public CposCrmWorkflowRuleDto toggleWorkflowRule(AppUser user, Long ruleId, boolean active) {
        requireCrmAdmin(user);
        CposCrmWorkflowRule rule = workflowRuleRepo.findByIdAndCommunityId(ruleId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Workflow rule not found: " + ruleId));
        rule.setActive(active);
        return toWorkflowDto(workflowRuleRepo.save(rule));
    }

    @Transactional
    public void deleteWorkflowRule(AppUser user, Long ruleId) {
        requireCrmAdmin(user);
        CposCrmWorkflowRule rule = workflowRuleRepo.findByIdAndCommunityId(ruleId, user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Workflow rule not found: " + ruleId));
        workflowRuleRepo.delete(rule);
    }

    private void evaluateWorkflowRules(CposCrmLead lead, String triggerEvent) {
        if (workflowRuleRepo == null || lead.getCommunity() == null) return;
        List<CposCrmWorkflowRule> rules = workflowRuleRepo
                .findByCommunityIdAndTriggerEventAndActiveTrue(lead.getCommunity().getId(), triggerEvent);
        for (CposCrmWorkflowRule rule : rules) {
            if (rule.getConditionStage() != null && !rule.getConditionStage().isBlank()
                    && !rule.getConditionStage().equalsIgnoreCase(lead.getStage())) continue;
            if (rule.getConditionMinBudgetLakhs() != null
                    && (lead.getBudgetLakhs() == null || lead.getBudgetLakhs() < rule.getConditionMinBudgetLakhs())) continue;

            Map<String, Object> cfg = Map.of();
            try {
                if (rule.getActionConfigJson() != null) {
                    cfg = MAPPER.readValue(rule.getActionConfigJson(), new TypeReference<>() {});
                }
            } catch (Exception ignored) {}

            switch (rule.getActionType()) {
                case "SEND_WHATSAPP" -> {
                    if (lead.getPhone() != null && !lead.getPhone().isBlank()) {
                        sendAutoWhatsappWelcome(lead, String.valueOf(cfg.getOrDefault("template", "crm_workflow_alert")));
                    }
                }
                case "ASSIGN_AGENT" -> {
                    String agent = cfg.get("agentName") != null ? String.valueOf(cfg.get("agentName")) : null;
                    if (agent != null && !agent.isBlank()) {
                        lead.setAssignedTo(agent);
                        leadRepo.save(lead);
                    }
                }
                case "LOG_TASK" -> activityRepo.save(CposCrmActivity.builder()
                        .lead(lead).activityType("NOTE")
                        .note("Workflow [" + rule.getName() + "]: " + cfg.getOrDefault("note", "Follow up triggered"))
                        .createdBy("Workflow").build());
                default -> activityRepo.save(CposCrmActivity.builder()
                        .lead(lead).activityType("NOTE")
                        .note("Workflow executed: " + rule.getName()).createdBy("Workflow").build());
            }
            rule.setExecutionCount(rule.getExecutionCount() + 1);
            workflowRuleRepo.save(rule);
        }
    }

    private CposCrmWorkflowRuleDto toWorkflowDto(CposCrmWorkflowRule r) {
        Map<String, Object> cfg = Map.of();
        try {
            if (r.getActionConfigJson() != null) cfg = MAPPER.readValue(r.getActionConfigJson(), new TypeReference<>() {});
        } catch (Exception ignored) {}
        return CposCrmWorkflowRuleDto.builder()
                .id(r.getId()).name(r.getName()).triggerEvent(r.getTriggerEvent())
                .conditionStage(r.getConditionStage()).conditionMinBudgetLakhs(r.getConditionMinBudgetLakhs())
                .actionType(r.getActionType()).actionConfig(cfg)
                .active(r.isActive()).executionCount(r.getExecutionCount()).build();
    }

    // ── Server-Side Custom Report Query ───────────────────────────────────

    @Transactional(readOnly = true)
    public CposCrmReportQueryDto.ReportResult runCustomReport(AppUser user, CposCrmReportQueryDto q) {
        Long communityId = user.getCommunity().getId();
        boolean admin = isCrmAdmin(user);
        String caller = agentNameOf(user);
        List<CposCrmLead> all = admin
                ? leadRepo.findByCommunityIdAndDeletedFalseOrderByCreatedAtDesc(communityId)
                : leadRepo.findByCommunityIdAndAssignedToAndDeletedFalseOrderByCreatedAtDesc(communityId, caller);

        List<CposCrmLeadDto> matched = all.stream()
                .filter(l -> q.getStages() == null || q.getStages().isEmpty() || q.getStages().contains(l.getStage()))
                .filter(l -> q.getSources() == null || q.getSources().isEmpty() || q.getSources().contains(l.getSource()))
                .filter(l -> q.getTagId() == null || (l.getTags() != null && l.getTags().stream().anyMatch(t -> t.getId().equals(q.getTagId()))))
                .filter(l -> q.getProjectName() == null || q.getProjectName().isBlank() || q.getProjectName().equalsIgnoreCase(l.getProjectName()))
                .filter(l -> q.getMinBudgetLakhs() == null || l.getBudgetLakhs() >= q.getMinBudgetLakhs())
                .filter(l -> q.getMaxBudgetLakhs() == null || l.getBudgetLakhs() <= q.getMaxBudgetLakhs())
                .map(this::toLeadDto)
                .filter(d -> q.getMinScore() == null || d.getAiScore() >= q.getMinScore())
                .collect(Collectors.toList());

        long totalBudget = matched.stream().mapToLong(d -> d.getBudgetLakhs() != null ? d.getBudgetLakhs() : 0).sum();
        double avgScore = matched.isEmpty() ? 0 : matched.stream().mapToInt(CposCrmLeadDto::getAiScore).average().orElse(0);
        return CposCrmReportQueryDto.ReportResult.builder()
                .totalMatched(matched.size()).totalBudgetLakhs(totalBudget).avgScore(avgScore).rows(matched).build();
    }

    // ── Broker Self-Service Portal ────────────────────────────────────────

    @Transactional(readOnly = true)
    public CposCrmBrokerPortalDto getBrokerPortalSummary(AppUser user, Long brokerId) {
        Long communityId = user.getCommunity().getId();
        List<CposBroker> brokers = brokerRepo.findByCommunityIdAndActiveTrueOrderByBrokerNameAsc(communityId);
        CposBroker broker = brokerId != null
                ? brokers.stream().filter(b -> b.getId().equals(brokerId)).findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Broker not found: " + brokerId))
                : brokers.stream().filter(b ->
                        (user.getEmail() != null && user.getEmail().equalsIgnoreCase(b.getEmail()))
                                || (user.getPhone() != null && user.getPhone().equals(b.getPhone())))
                    .findFirst()
                    .orElseGet(() -> brokers.isEmpty() ? null : brokers.get(0));
        if (broker == null) {
            throw new ResourceNotFoundException("No active broker profile found");
        }
        List<CposBrokerCommission> comms = broker.getCommissions() != null ? broker.getCommissions() : List.of();
        BigDecimal pending = comms.stream().filter(c -> "PENDING".equals(c.getStatus())).map(CposBrokerCommission::getCommissionLakhs).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal approved = comms.stream().filter(c -> "APPROVED".equals(c.getStatus())).map(CposBrokerCommission::getCommissionLakhs).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paid = comms.stream().filter(c -> "PAID".equals(c.getStatus())).map(CposBrokerCommission::getCommissionLakhs).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<CposCrmLeadDto> leads = comms.stream().map(c -> toLeadDto(c.getLead())).distinct().collect(Collectors.toList());
        long closed = leads.stream().filter(l -> "CLOSED".equals(l.getStage())).count();

        return CposCrmBrokerPortalDto.builder()
                .broker(toBrokerDto(broker))
                .activeReferrals(leads.size() - closed)
                .closedReferrals(closed)
                .pendingCommissionLakhs(pending)
                .approvedCommissionLakhs(approved)
                .paidCommissionLakhs(paid)
                .leads(leads)
                .commissions(comms.stream().map(this::toCommissionDto).collect(Collectors.toList()))
                .build();
    }

    @Transactional
    public CposBrokerCommissionDto submitBrokerPortalLead(AppUser user, Long brokerId, CposCrmLeadRequest req) {
        Long communityId = user.getCommunity().getId();
        CposBroker broker = brokerRepo.findByIdAndCommunityId(brokerId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Broker not found: " + brokerId));
        Community community = communityRepo.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community not found"));
        CposCrmLead lead = leadRepo.save(CposCrmLead.builder()
                .community(community)
                .leadName(req.getLeadName())
                .email(req.getEmail())
                .phone(req.getPhone())
                .source("BROKER")
                .stage("NEW")
                .leadType(req.getLeadType() != null ? req.getLeadType() : "APARTMENT")
                .budgetLakhs(req.getBudgetLakhs() != null ? req.getBudgetLakhs() : 0)
                .budgetDisplay(req.getBudgetDisplay())
                .projectName(req.getProjectName())
                .assignedTo(req.getAssignedTo())
                .build());
        BigDecimal commLakhs = broker.getCommissionRate()
                .multiply(BigDecimal.valueOf(lead.getBudgetLakhs()))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        CposBrokerCommission bc = CposBrokerCommission.builder()
                .broker(broker).lead(lead)
                .commissionRate(broker.getCommissionRate())
                .commissionLakhs(commLakhs)
                .status("PENDING")
                .build();
        return toCommissionDto(commissionRepo.save(bc));
    }
}
