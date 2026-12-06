package com.manacommunity.api.helpdesk.service;

import com.manacommunity.api.helpdesk.entity.EscalationRule;
import com.manacommunity.api.helpdesk.entity.Ticket;
import com.manacommunity.api.helpdesk.repository.EscalationRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/** The society's own escalation ladder, per category or for all categories, with up to four levels. */
@Component
@RequiredArgsConstructor
public class EscalationMatrix {

    public static final int MAX_LEVELS = 4;
    public static final String ALL = "ALL";

    private final EscalationRuleRepository rules;

    /** Levels configured for the ticket's category, else the society-wide ones; empty if neither. */
    public List<EscalationRule> forTicket(Ticket ticket) {
        if (ticket.getCommunity() == null) {
            return List.of();
        }
        Long communityId = ticket.getCommunity().getId();
        List<EscalationRule> own = rules.findByCommunityIdAndCategoryAndActiveTrueOrderByEscalationLevelAsc(
                communityId, ticket.getCategory().name());
        return own.isEmpty()
                ? rules.findByCommunityIdAndCategoryAndActiveTrueOrderByEscalationLevelAsc(communityId, ALL) : own;
    }

    /** The highest level whose time has passed, not counting time spent on hold. */
    public static int levelDue(List<EscalationRule> ladder, Ticket ticket, LocalDateTime now) {
        if (ticket.getCreatedAt() == null) {
            return 0;
        }
        long elapsed = Duration.between(ticket.getCreatedAt(), now).toMinutes()
                - (ticket.getHeldMinutes() == null ? 0 : ticket.getHeldMinutes());
        return ladder.stream()
                .filter(r -> r.getEscalationLevel() <= MAX_LEVELS && elapsed >= r.getEscalateAfterMinutes())
                .mapToInt(EscalationRule::getEscalationLevel)
                .max().orElse(0);
    }
}
