package com.manacommunity.api.projects.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.projects.entity.CommunityProject;
import com.manacommunity.api.projects.entity.CommunityProjectExpense;
import com.manacommunity.api.projects.entity.CommunityProjectMilestone;
import com.manacommunity.api.projects.repository.CommunityProjectExpenseRepository;
import com.manacommunity.api.projects.repository.CommunityProjectMilestoneRepository;
import com.manacommunity.api.projects.repository.CommunityProjectRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * A society's projects. Every member can follow them; only the society office can add or change them.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class CommunityProjectService {

    static final List<String> STAGES = List.of("PROPOSAL", "VOTING", "APPROVED", "PLANNING", "PROCUREMENT",
            "IN_PROGRESS", "QUALITY_CHECK", "COMPLETED");
    private static final Set<String> CATEGORIES =
            Set.of("INFRASTRUCTURE", "SECURITY", "AMENITIES", "UTILITIES", "ENVIRONMENT", "RENOVATION");
    private static final Set<String> PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    private static final Set<String> FUNDING = Set.of("SINKING_FUND", "MAINTENANCE_FUND", "SPECIAL_LEVY", "CORPUS");
    private static final Set<String> EXPENSE_KINDS =
            Set.of("MATERIAL", "LABOUR", "PROFESSIONAL_FEES", "EQUIPMENT", "MISC");
    private static final Set<String> PAYMENT_MODES = Set.of("NEFT", "RTGS", "CHEQUE", "UPI");
    private static final BigDecimal MOST_MONEY = new BigDecimal("10000000000");

    private final CommunityProjectRepository projects;
    private final CommunityProjectMilestoneRepository milestones;
    private final CommunityProjectExpenseRepository expenses;

    public record Milestone(String id, String title, String description, LocalDate dueDate, LocalDate completedDate,
                            String status, int progressPercent, String assignedTo) {
    }

    public record Expense(String id, String description, BigDecimal amount, LocalDate date, String category,
                          String invoiceNumber, String vendorName, String approvedBy, String paymentMode,
                          String paymentRef) {
    }

    public record Budget(BigDecimal approvedBudget, BigDecimal spent, BigDecimal committed, BigDecimal remaining,
                         int utilizationPercent, int contingencyPercent, String fundingSource, String approvedBy,
                         LocalDate approvedDate) {
    }

    public record Project(String id, String title, String description, String category, String status, String priority,
                          String governanceProposalId, String governanceResolutionId, String projectManager,
                          LocalDate startDate, LocalDate targetCompletionDate, LocalDate actualCompletionDate,
                          Budget budget, List<Milestone> milestones, List<Expense> expenses, List<Object> documents,
                          int completionPercent, LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record Metrics(int totalProjects, int activeProjects, int completedProjects, BigDecimal totalApprovedBudget,
                          BigDecimal totalSpent, int avgCompletionPercent, int overBudgetProjects,
                          int delayedMilestones) {
    }

    public record NewProject(String title, String description, String category, String priority,
                             BigDecimal estimatedBudget, String fundingSource, String targetCompletionDate,
                             String governanceProposalId, String resolutionId) {
    }

    public record NewMilestone(String title, String description, String dueDate, String assignedTo) {
    }

    public record NewExpense(String description, BigDecimal amount, String date, String category, String invoiceNumber,
                             String vendorName, String approvedBy, String paymentMode, String paymentRef) {
    }

    @Transactional(readOnly = true)
    public List<Project> list(AppUser user) {
        return views(projects.findByCommunityIdOrderByCreatedAtDesc(FinanceOffice.communityOf(user)));
    }

    @Transactional(readOnly = true)
    public Project get(AppUser user, Long id) {
        return views(List.of(require(id, FinanceOffice.communityOf(user)))).get(0);
    }

    @Transactional(readOnly = true)
    public Metrics metrics(AppUser user) {
        List<Project> all = list(user);
        BigDecimal budget = all.stream().map(p -> p.budget().approvedBudget()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal spent = all.stream().map(p -> p.budget().spent()).reduce(BigDecimal.ZERO, BigDecimal::add);
        Set<String> notStarted = Set.of("PROPOSAL", "VOTING");
        return new Metrics(all.size(),
                (int) all.stream().filter(p -> !notStarted.contains(p.status()) && !"COMPLETED".equals(p.status())).count(),
                (int) all.stream().filter(p -> "COMPLETED".equals(p.status())).count(),
                budget, spent,
                (int) Math.round(all.stream().mapToInt(Project::completionPercent).average().orElse(0)),
                (int) all.stream().filter(p -> p.budget().spent().compareTo(p.budget().approvedBudget()) > 0).count(),
                (int) all.stream().flatMap(p -> p.milestones().stream()).filter(m -> "DELAYED".equals(m.status())).count());
    }

    /** A new project starts as a proposal, or as approved when it comes from a passed resolution. */
    public Project create(AppUser office, NewProject in) {
        Long communityId = FinanceOffice.require(office);
        String resolution = trimmed(in.resolutionId(), 60);
        if ("manual".equalsIgnoreCase(resolution)) resolution = null;
        LocalDateTime now = LocalDateTime.now();
        CommunityProject saved = projects.save(CommunityProject.builder()
                .communityId(communityId)
                .title(required(in.title(), "Title", 160))
                .description(trimmed(in.description(), 2000))
                .category(oneOf(in.category(), CATEGORIES, "category"))
                .priority(oneOf(in.priority(), PRIORITIES, "priority"))
                .status(resolution == null ? "PROPOSAL" : "APPROVED")
                .governanceProposalId(trimmed(in.governanceProposalId(), 60))
                .governanceResolutionId(resolution)
                .projectManager(office.getName())
                .targetDate(date(in.targetCompletionDate(), "target date"))
                .approvedBudget(money(in.estimatedBudget(), "Budget"))
                .fundingSource(oneOf(in.fundingSource(), FUNDING, "funding source"))
                .approvedBy(resolution == null ? null : office.getName())
                .approvedDate(resolution == null ? null : LocalDate.now())
                .createdBy(office.getId()).createdAt(now).updatedAt(now)
                .build());
        return views(List.of(saved)).get(0);
    }

    /** Moves a project to its next stage. */
    public Project advance(AppUser office, Long id) {
        CommunityProject project = require(id, FinanceOffice.require(office));
        int at = STAGES.indexOf(project.getStatus());
        if (at < 0 || at == STAGES.size() - 1) {
            throw new InvalidInputException("This project is already complete.");
        }
        String next = STAGES.get(at + 1);
        project.setStatus(next);
        if ("APPROVED".equals(next)) {
            project.setApprovedBy(office.getName());
            project.setApprovedDate(LocalDate.now());
        }
        if ("IN_PROGRESS".equals(next) && project.getStartDate() == null) project.setStartDate(LocalDate.now());
        if ("COMPLETED".equals(next)) project.setCompletedDate(LocalDate.now());
        return touched(project);
    }

    public Project addMilestone(AppUser office, Long projectId, NewMilestone in) {
        CommunityProject project = require(projectId, FinanceOffice.require(office));
        milestones.save(CommunityProjectMilestone.builder()
                .projectId(project.getId())
                .title(required(in.title(), "Milestone title", 160))
                .description(trimmed(in.description(), 1000))
                .dueDate(date(in.dueDate(), "due date"))
                .assignedTo(trimmed(in.assignedTo(), 160))
                .build());
        return touched(project);
    }

    public Project setProgress(AppUser office, Long projectId, Long milestoneId, Integer percent) {
        CommunityProject project = require(projectId, FinanceOffice.require(office));
        if (percent == null || percent < 0 || percent > 100) {
            throw new InvalidInputException("Progress must be between 0 and 100.");
        }
        CommunityProjectMilestone milestone = milestones.findById(milestoneId)
                .filter(m -> m.getProjectId().equals(project.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Milestone", milestoneId));
        milestone.setProgressPercent(percent);
        milestone.setCompletedDate(percent == 100 ? LocalDate.now() : null);
        milestones.save(milestone);
        return touched(project);
    }

    public Project addExpense(AppUser office, Long projectId, NewExpense in) {
        CommunityProject project = require(projectId, FinanceOffice.require(office));
        expenses.save(CommunityProjectExpense.builder()
                .projectId(project.getId())
                .description(required(in.description(), "Description", 300))
                .amount(money(in.amount(), "Amount"))
                .expenseDate(date(in.date(), "date"))
                .category(oneOf(in.category(), EXPENSE_KINDS, "expense category"))
                .paymentMode(oneOf(in.paymentMode(), PAYMENT_MODES, "payment mode"))
                .paymentRef(trimmed(in.paymentRef(), 80))
                .invoiceNumber(trimmed(in.invoiceNumber(), 60))
                .vendorName(trimmed(in.vendorName(), 160))
                // Who approved it is whoever is signed in, not a name typed into the request.
                .approvedBy(office.getName())
                .createdBy(office.getId()).createdAt(LocalDateTime.now())
                .build());
        return touched(project);
    }

    private Project touched(CommunityProject project) {
        project.setUpdatedAt(LocalDateTime.now());
        return views(List.of(projects.save(project))).get(0);
    }

    private CommunityProject require(Long id, Long communityId) {
        return projects.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Project", id));
    }

    private List<Project> views(List<CommunityProject> list) {
        if (list.isEmpty()) return List.of();
        List<Long> ids = list.stream().map(CommunityProject::getId).toList();
        Map<Long, List<CommunityProjectMilestone>> steps = milestones.findByProjectIdInOrderByDueDateAscIdAsc(ids)
                .stream().collect(Collectors.groupingBy(CommunityProjectMilestone::getProjectId));
        Map<Long, List<CommunityProjectExpense>> spends = expenses.findByProjectIdInOrderByExpenseDateDescIdDesc(ids)
                .stream().collect(Collectors.groupingBy(CommunityProjectExpense::getProjectId));
        return list.stream()
                .map(p -> view(p, steps.getOrDefault(p.getId(), List.of()), spends.getOrDefault(p.getId(), List.of())))
                .toList();
    }

    private static Project view(CommunityProject p, List<CommunityProjectMilestone> steps,
                                List<CommunityProjectExpense> spends) {
        BigDecimal spent = spends.stream().map(CommunityProjectExpense::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal budget = p.getApprovedBudget();
        int used = budget.signum() == 0 ? 0
                : spent.multiply(BigDecimal.valueOf(100)).divide(budget, 0, RoundingMode.HALF_UP).intValue();
        int done = "COMPLETED".equals(p.getStatus()) ? 100
                : (int) Math.round(steps.stream().mapToInt(CommunityProjectMilestone::getProgressPercent).average().orElse(0));
        LocalDate today = LocalDate.now();
        return new Project(String.valueOf(p.getId()), p.getTitle(), p.getDescription(), p.getCategory(), p.getStatus(),
                p.getPriority(), p.getGovernanceProposalId(), p.getGovernanceResolutionId(), p.getProjectManager(),
                p.getStartDate(), p.getTargetDate(), p.getCompletedDate(),
                new Budget(budget, spent, BigDecimal.ZERO, budget.subtract(spent), used, 0, p.getFundingSource(),
                        p.getApprovedBy(), p.getApprovedDate()),
                steps.stream().map(m -> new Milestone(String.valueOf(m.getId()), m.getTitle(), m.getDescription(),
                        m.getDueDate(), m.getCompletedDate(),
                        m.getProgressPercent() == 100 ? "COMPLETED"
                                : m.getDueDate().isBefore(today) ? "DELAYED"
                                : m.getProgressPercent() > 0 ? "IN_PROGRESS" : "PENDING",
                        m.getProgressPercent(), m.getAssignedTo())).toList(),
                spends.stream().map(e -> new Expense(String.valueOf(e.getId()), e.getDescription(), e.getAmount(),
                        e.getExpenseDate(), e.getCategory(), e.getInvoiceNumber(), e.getVendorName(),
                        e.getApprovedBy(), e.getPaymentMode(), e.getPaymentRef())).toList(),
                List.of(), done, p.getCreatedAt(), p.getUpdatedAt());
    }

    private static String required(String value, String what, int max) {
        String v = trimmed(value, max);
        if (v == null) throw new InvalidInputException(what + " is required.");
        return v;
    }

    private static String trimmed(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String v = value.trim();
        if (v.length() > max) throw new InvalidInputException("Text longer than " + max + " characters: " + v.substring(0, 20) + "…");
        return v;
    }

    private static String oneOf(String value, Set<String> allowed, String what) {
        String v = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(v)) throw new InvalidInputException("Choose a " + what + ": " + String.join(", ", new TreeSet<>(allowed)));
        return v;
    }

    private static LocalDate date(String value, String what) {
        try {
            return LocalDate.parse(value == null ? "" : value.trim());
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("Give the " + what + " as yyyy-mm-dd.");
        }
    }

    private static BigDecimal money(BigDecimal value, String what) {
        if (value == null || value.signum() <= 0 || value.compareTo(MOST_MONEY) >= 0 || value.stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException(what + " must be above zero, in rupees and paise.");
        }
        return value;
    }
}
