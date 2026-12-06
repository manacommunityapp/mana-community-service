package com.manacommunity.api.onboarding.migration.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.onboarding.migration.model.CommunityMigrationMilestone;
import com.manacommunity.api.onboarding.migration.model.CommunityMigrationProject;
import com.manacommunity.api.onboarding.migration.model.CommunityMigrationReconciliation;
import com.manacommunity.api.onboarding.migration.model.MigrationProjectDtos.*;
import com.manacommunity.api.onboarding.migration.repository.CommunityMigrationMilestoneRepository;
import com.manacommunity.api.onboarding.migration.repository.CommunityMigrationProjectRepository;
import com.manacommunity.api.onboarding.migration.repository.CommunityMigrationReconciliationRepository;
import com.manacommunity.api.repository.CommunityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CommunityMigrationProjectService {
    private static final Set<String> SUPPORTED_MODULES = Set.of(
            "RESIDENTS", "FINANCE", "VISITORS", "HELPDESK", "AMENITIES", "MOVE_IN_OUT",
            "STAFF", "VENDORS", "ASSETS_INVENTORY", "NOTICES_COMMUNICATIONS", "DOCUMENTS",
            "PARKING", "TRANSPORT", "PROCUREMENT", "REPORTING");
    private static final List<String[]> DEFAULT_MILESTONES = List.of(
            new String[]{"DISCOVERY", "Client discovery and source inventory"},
            new String[]{"DATA_MAPPING", "Data mapping and cleansing rules"},
            new String[]{"CONFIGURATION", "Community, billing, roles and workflow configuration"},
            new String[]{"DATA_LOAD", "Module data loads and validation"},
            new String[]{"PARALLEL_RUN", "Parallel operations and source-to-target reconciliation"},
            new String[]{"STAFF_TRAINING", "Committee and staff training"},
            new String[]{"CUTOVER", "Approved production cutover"},
            new String[]{"STABILIZATION", "Post-cutover stabilization and sign-off"});

    private final CommunityRepository communityRepository;
    private final CommunityMigrationProjectRepository projectRepository;
    private final CommunityMigrationMilestoneRepository milestoneRepository;
    private final CommunityMigrationReconciliationRepository reconciliationRepository;

    @Transactional
    public ProjectView create(Long communityId, CreateRequest request, Long actorId, Long scopedCommunityId) {
        requireCommunityAccess(communityId, scopedCommunityId);
        Community community = communityRepository.findById(communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Community not found"));

        Set<String> modules = request.modules().stream()
                .map(value -> value.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toCollection(TreeSet::new));
        if (modules.isEmpty() || !SUPPORTED_MODULES.containsAll(modules)) {
            Set<String> unsupported = new TreeSet<>(modules);
            unsupported.removeAll(SUPPORTED_MODULES);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported migration modules: " + unsupported);
        }

        boolean activeExists = projectRepository.findByCommunityIdOrderByCreatedAtDesc(communityId).stream()
                .anyMatch(p -> !Set.of("COMPLETED", "CANCELLED").contains(p.getStatus()));
        if (activeExists) throw new ResponseStatusException(HttpStatus.CONFLICT, "This community already has an active migration project");

        CommunityMigrationProject project = CommunityMigrationProject.builder()
                .community(community)
                .sourceSystem(request.sourceSystem().trim())
                .targetUnitCount(request.targetUnitCount())
                .targetCutoverAt(request.targetCutoverAt())
                .status("PLANNING")
                .modules(modules)
                .notes(trimToNull(request.notes()))
                .createdBy(actorId)
                .build();
        project = projectRepository.save(project);

        List<CommunityMigrationMilestone> milestones = new ArrayList<>();
        for (int i = 0; i < DEFAULT_MILESTONES.size(); i++) {
            String[] seed = DEFAULT_MILESTONES.get(i);
            OffsetDateTime dueAt = request.targetCutoverAt() == null ? null
                    : request.targetCutoverAt().minusDays(seed[0].equals("CUTOVER") ? 0
                        : seed[0].equals("STABILIZATION") ? -7 : Math.max(1, (7 - i) * 3L));
            milestones.add(CommunityMigrationMilestone.builder()
                    .projectId(project.getId()).code(seed[0]).title(seed[1]).sequenceNo(i + 1)
                    .status("PLANNED").dueAt(dueAt).updatedBy(actorId).build());
        }
        milestoneRepository.saveAll(milestones);
        return view(project);
    }

    @Transactional(readOnly = true)
    public List<ProjectView> list(Long communityId, Long scopedCommunityId) {
        requireCommunityAccess(communityId, scopedCommunityId);
        return projectRepository.findByCommunityIdOrderByCreatedAtDesc(communityId).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public ProjectView get(Long projectId, Long scopedCommunityId) { return view(findProject(projectId, scopedCommunityId)); }

    @Transactional
    public ProjectView updateMilestone(Long projectId, String code, UpdateMilestoneRequest request,
                                       Long actorId, Long scopedCommunityId) {
        CommunityMigrationProject project = findProject(projectId, scopedCommunityId);
        if (Set.of("COMPLETED", "CANCELLED").contains(project.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A closed migration project cannot be changed");
        }
        String milestoneCode = code.trim().toUpperCase(Locale.ROOT);
        CommunityMigrationMilestone milestone = milestoneRepository.findByProjectIdAndCode(projectId, milestoneCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Migration milestone not found"));
        String nextStatus = request.status().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("PLANNED", "IN_PROGRESS", "BLOCKED", "COMPLETED").contains(nextStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Milestone status must be PLANNED, IN_PROGRESS, BLOCKED, or COMPLETED");
        }
        if ("CUTOVER".equals(milestoneCode)
                && !"CUTOVER_IN_PROGRESS".equals(project.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Use the cutover endpoint after readiness checks before updating this milestone");
        }
        if ("STABILIZATION".equals(milestoneCode)
                && !Set.of("STABILIZATION", "COMPLETED").contains(project.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stabilization can begin only after the cutover milestone is completed");
        }
        milestone.setStatus(nextStatus);
        milestone.setOwnerName(trimToNull(request.ownerName()));
        milestone.setDueAt(request.dueAt());
        milestone.setNotes(trimToNull(request.notes()));
        milestone.setUpdatedBy(actorId);
        milestone.setCompletedAt("COMPLETED".equals(nextStatus) ? OffsetDateTime.now() : null);
        milestoneRepository.save(milestone);

        if ("CUTOVER".equals(milestoneCode) && "COMPLETED".equals(nextStatus)) project.setStatus("STABILIZATION");
        if ("STABILIZATION".equals(milestoneCode) && "COMPLETED".equals(nextStatus)) {
            if (!"STABILIZATION".equals(project.getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Record cutover completion before stabilization sign-off");
            }
            project.setStatus("COMPLETED");
        }
        projectRepository.save(project);
        return view(project);
    }

    @Transactional
    public ReconciliationView recordReconciliation(Long projectId, ReconciliationRequest request,
                                                    Long actorId, Long scopedCommunityId) {
        CommunityMigrationProject project = findProject(projectId, scopedCommunityId);
        if (Set.of("CUTOVER_IN_PROGRESS", "STABILIZATION", "COMPLETED", "CANCELLED").contains(project.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Reconciliation snapshots are locked after cutover starts");
        }
        String module = request.moduleKey().trim().toUpperCase(Locale.ROOT);
        if (!project.getModules().contains(module)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Module is not included in this migration project");
        if ((request.sourceControlTotal() == null) != (request.targetControlTotal() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Source and target control totals must both be supplied or both be omitted");
        }
        boolean totalsMatch = request.sourceControlTotal() == null
                || request.sourceControlTotal().compareTo(request.targetControlTotal()) == 0;
        boolean matched = request.sourceRows() == request.targetRows() && request.errorRows() == 0
                && request.duplicateRows() == 0 && totalsMatch;
        CommunityMigrationReconciliation snapshot = CommunityMigrationReconciliation.builder()
                .projectId(projectId).moduleKey(module).sourceRows(request.sourceRows()).targetRows(request.targetRows())
                .errorRows(request.errorRows()).duplicateRows(request.duplicateRows())
                .sourceControlTotal(request.sourceControlTotal()).targetControlTotal(request.targetControlTotal())
                .evidenceReference(request.evidenceReference().trim())
                .status(matched ? "MATCHED_PENDING_APPROVAL" : "EXCEPTION").createdBy(actorId).build();
        return reconciliationView(reconciliationRepository.save(snapshot));
    }

    @Transactional
    public ReconciliationView approveReconciliation(Long projectId, Long reconciliationId, Long actorId,
                                                      Long scopedCommunityId) {
        findProject(projectId, scopedCommunityId);
        CommunityMigrationReconciliation snapshot = reconciliationRepository.findById(reconciliationId)
                .filter(r -> r.getProjectId().equals(projectId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reconciliation snapshot not found"));
        if (!"MATCHED_PENDING_APPROVAL".equals(snapshot.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a matched snapshot awaiting sign-off can be approved");
        }
        if (snapshot.getCreatedBy().equals(actorId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A different administrator must approve the reconciliation evidence");
        }
        snapshot.setStatus("RECONCILED");
        snapshot.setApprovedBy(actorId);
        snapshot.setApprovedAt(OffsetDateTime.now());
        return reconciliationView(reconciliationRepository.save(snapshot));
    }

    @Transactional(readOnly = true)
    public ReadinessView readiness(Long projectId, Long scopedCommunityId) {
        CommunityMigrationProject project = findProject(projectId, scopedCommunityId);
        return calculateReadiness(project);
    }

    @Transactional
    public ProjectView startCutover(Long projectId, Long actorId, Long scopedCommunityId) {
        CommunityMigrationProject project = findProject(projectId, scopedCommunityId);
        if (!calculateReadiness(project).ready()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cutover is blocked until all milestones and module reconciliations are complete");
        }
        project.setStatus("CUTOVER_IN_PROGRESS");
        projectRepository.save(project);
        CommunityMigrationMilestone cutover = milestoneRepository.findByProjectIdAndCode(projectId, "CUTOVER")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Cutover milestone is missing"));
        cutover.setStatus("IN_PROGRESS");
        cutover.setUpdatedBy(actorId);
        milestoneRepository.save(cutover);
        return view(project);
    }

    private ReadinessView calculateReadiness(CommunityMigrationProject project) {
        List<String> blockers = new ArrayList<>();
        if ("CUTOVER_IN_PROGRESS".equals(project.getStatus())) return new ReadinessView(true, List.of());
        if (!"PLANNING".equals(project.getStatus())) blockers.add("Project must be in PLANNING state before cutover.");
        Map<String, CommunityMigrationMilestone> milestones = milestoneRepository.findByProjectIdOrderBySequenceNo(project.getId())
                .stream().collect(Collectors.toMap(CommunityMigrationMilestone::getCode, m -> m));
        for (String required : List.of("DISCOVERY", "DATA_MAPPING", "CONFIGURATION", "DATA_LOAD", "PARALLEL_RUN", "STAFF_TRAINING")) {
            CommunityMigrationMilestone milestone = milestones.get(required);
            if (milestone == null || !"COMPLETED".equals(milestone.getStatus())) blockers.add("Complete milestone: " + required);
        }
        for (String module : project.getModules()) {
            CommunityMigrationReconciliation latest = reconciliationRepository
                    .findFirstByProjectIdAndModuleKeyOrderByCreatedAtDesc(project.getId(), module).orElse(null);
            if (latest == null) blockers.add("Record source-to-target reconciliation for: " + module);
            else if (!"RECONCILED".equals(latest.getStatus())) blockers.add("Resolve reconciliation exceptions for: " + module);
        }
        return new ReadinessView(blockers.isEmpty(), blockers);
    }

    private ProjectView view(CommunityMigrationProject project) {
        List<MilestoneView> milestones = milestoneRepository.findByProjectIdOrderBySequenceNo(project.getId()).stream()
                .map(m -> new MilestoneView(m.getCode(), m.getTitle(), m.getSequenceNo(), m.getStatus(),
                        m.getOwnerName(), m.getDueAt(), m.getCompletedAt(), m.getNotes())).toList();
        List<ReconciliationView> reconciliations = reconciliationRepository.findByProjectIdOrderByCreatedAtDesc(project.getId())
                .stream().map(this::reconciliationView).toList();
        return new ProjectView(project.getId(), project.getCommunity().getId(), project.getCommunity().getName(),
                project.getSourceSystem(), project.getTargetUnitCount(), project.getTargetCutoverAt(), project.getStatus(),
                Collections.unmodifiableSet(new TreeSet<>(project.getModules())), project.getNotes(), project.getCreatedAt(),
                milestones, reconciliations, calculateReadiness(project));
    }

    private ReconciliationView reconciliationView(CommunityMigrationReconciliation r) {
        return new ReconciliationView(r.getId(), r.getModuleKey(), r.getSourceRows(), r.getTargetRows(), r.getErrorRows(),
                r.getDuplicateRows(), r.getSourceControlTotal(), r.getTargetControlTotal(), r.getEvidenceReference(),
                r.getStatus(), r.getCreatedBy(), r.getApprovedBy(), r.getApprovedAt(), r.getCreatedAt());
    }

    private CommunityMigrationProject findProject(Long projectId, Long scopedCommunityId) {
        CommunityMigrationProject project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Migration project not found"));
        requireCommunityAccess(project.getCommunity().getId(), scopedCommunityId);
        return project;
    }

    private static void requireCommunityAccess(Long communityId, Long scopedCommunityId) {
        if (scopedCommunityId != null && !scopedCommunityId.equals(communityId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Migration project is outside your community");
        }
    }

    private static String trimToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
