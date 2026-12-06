package com.manacommunity.api.helpdesk.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.helpdesk.entity.EscalationRule;
import com.manacommunity.api.helpdesk.entity.HelpdeskCategory;
import com.manacommunity.api.helpdesk.entity.Ticket;
import com.manacommunity.api.helpdesk.repository.EscalationRuleRepository;
import com.manacommunity.api.helpdesk.repository.HelpdeskCategoryRepository;
import com.manacommunity.api.helpdesk.repository.TicketRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** A society's helpdesk categories, escalation ladder and closure figures. */
@Service
@RequiredArgsConstructor
public class HelpdeskSetupService {

    private static final java.util.Set<String> ROLES = java.util.Set.of("ADMIN", "COMMUNITY_ADMIN", "ESTATE_MANAGER",
            "FACILITY_MANAGER", "HELPDESK_ADMIN", "MANAGER", "SECRETARY", "PRESIDENT", "TREASURER", "STAFF");

    private final HelpdeskCategoryRepository categories;
    private final EscalationRuleRepository rules;
    private final TicketRepository tickets;

    public record CategoryInput(String name, String baseCategory, String department, Boolean active) {
    }

    public record Level(int afterMinutes, String role) {
    }

    public record ClosureRow(String group, long raised, long stillOpen, long closed, Double averageHoursToClose,
                             long breachedSla) {
    }

    public List<HelpdeskCategory> categories(Long communityId, boolean includeRetired) {
        return categories.findByCommunityIdOrderByName(communityId).stream()
                .filter(c -> includeRetired || c.isActive())
                .toList();
    }

    @Transactional
    public HelpdeskCategory save(Long communityId, Long id, CategoryInput input) {
        String name = input.name() == null ? "" : input.name().trim();
        if (name.isEmpty() || name.length() > 80) {
            throw new InvalidInputException("A category name of up to 80 characters is required.");
        }
        Ticket.TicketCategory base;
        try {
            base = Ticket.TicketCategory.valueOf(String.valueOf(input.baseCategory()).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("Unknown built-in category: " + input.baseCategory());
        }
        if (categories.findByCommunityIdAndNameIgnoreCase(communityId, name).filter(c -> !c.getId().equals(id)).isPresent()) {
            throw new InvalidInputException("A category with this name already exists.");
        }
        HelpdeskCategory category = id == null
                ? HelpdeskCategory.builder().communityId(communityId).build()
                : categories.findByIdAndCommunityId(id, communityId)
                        .orElseThrow(() -> new ResourceNotFoundException("Category", id));
        category.setName(name);
        category.setBaseCategory(base);
        String department = input.department() == null || input.department().isBlank() ? null : input.department().trim();
        if (department != null && department.length() > 80) {
            throw new InvalidInputException("A department name has at most 80 characters.");
        }
        category.setDepartment(department);
        category.setActive(input.active() == null || input.active());
        return categories.save(category);
    }

    public List<Level> ladder(Long communityId, String category) {
        return rules.findByCommunityIdAndCategoryAndActiveTrueOrderByEscalationLevelAsc(communityId, ladderKey(category))
                .stream().map(r -> new Level(r.getEscalateAfterMinutes(), r.getEscalateToRole())).toList();
    }

    /** Replaces the ladder of one category (or ALL). An empty list returns the category to the default timings. */
    @Transactional
    public List<Level> saveLadder(Long communityId, String category, List<Level> levels) {
        String key = ladderKey(category);
        if (levels == null || levels.size() > EscalationMatrix.MAX_LEVELS) {
            throw new InvalidInputException("An escalation ladder has at most " + EscalationMatrix.MAX_LEVELS + " levels.");
        }
        int previous = 0;
        for (Level level : levels) {
            if (level.afterMinutes() <= previous) {
                throw new InvalidInputException("Each level must come later than the one before it.");
            }
            if (level.role() == null || !ROLES.contains(level.role())) {
                throw new InvalidInputException("Unknown role: " + level.role());
            }
            previous = level.afterMinutes();
        }
        for (int number = 1; number <= EscalationMatrix.MAX_LEVELS; number++) {
            var existing = rules.findByCommunityIdAndCategoryAndEscalationLevel(communityId, key, number);
            if (number <= levels.size()) {
                Level level = levels.get(number - 1);
                EscalationRule rule = existing.orElseGet(EscalationRule::new);
                rule.setCommunityId(communityId);
                rule.setCategory(key);
                rule.setEscalationLevel(number);
                rule.setEscalateAfterMinutes(level.afterMinutes());
                rule.setEscalateToRole(level.role());
                if (rule.getPauseDuringOffHours() == null) {
                    rule.setPauseDuringOffHours(false);
                }
                rule.setActive(true);
                rules.save(rule);
            } else {
                existing.ifPresent(rules::delete);
            }
        }
        return levels;
    }

    /** Tickets raised in a period, grouped by category, department or tower. */
    @Transactional(readOnly = true)
    public List<ClosureRow> closureReport(Long communityId, String groupBy, LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.minusMonths(3);
        Function<Ticket, String> key = switch (groupBy == null ? "category" : groupBy) {
            case "category" -> t -> t.getSubCategory() != null && t.getDepartment() != null
                    ? t.getSubCategory() : t.getCategory().name();
            case "department" -> t -> t.getDepartment() != null ? t.getDepartment() : "No department";
            case "tower" -> t -> t.getRaisedBy() != null && t.getRaisedBy().getTower() != null
                    ? t.getRaisedBy().getTower() : "No tower";
            default -> throw new InvalidInputException("Group by category, department or tower.");
        };
        Map<String, List<Ticket>> groups = tickets.findByCommunityIdAndCreatedAtBetween(
                        communityId, start.atStartOfDay(), end.plusDays(1).atStartOfDay()).stream()
                .collect(Collectors.groupingBy(key));
        List<ClosureRow> result = new ArrayList<>();
        groups.forEach((group, list) -> {
            long closed = list.stream().filter(t -> t.getResolvedAt() != null && finished(t)).count();
            var average = list.stream().filter(t -> t.getResolvedAt() != null && finished(t) && t.getCreatedAt() != null)
                    .mapToDouble(t -> Duration.between(t.getCreatedAt(), t.getResolvedAt()).toMinutes() / 60.0)
                    .average();
            result.add(new ClosureRow(group, list.size(),
                    list.stream().filter(t -> !finished(t) && t.getStatus() != Ticket.TicketStatus.REJECTED).count(),
                    closed, average.isPresent() ? Math.round(average.getAsDouble() * 10) / 10.0 : null,
                    list.stream().filter(t -> t.getSlaStatus() == Ticket.SlaStatus.BREACHED).count()));
        });
        result.sort(Comparator.comparingLong(ClosureRow::raised).reversed().thenComparing(ClosureRow::group));
        return result;
    }

    private static boolean finished(Ticket t) {
        return t.getStatus() == Ticket.TicketStatus.RESOLVED || t.getStatus() == Ticket.TicketStatus.CLOSED;
    }

    private static String ladderKey(String category) {
        if (category == null || category.isBlank() || EscalationMatrix.ALL.equalsIgnoreCase(category)) {
            return EscalationMatrix.ALL;
        }
        try {
            return Ticket.TicketCategory.valueOf(category.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("Unknown category: " + category);
        }
    }
}
