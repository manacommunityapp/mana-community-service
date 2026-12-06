package com.manacommunity.api.helpdesk;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.helpdesk.entity.EscalationRule;
import com.manacommunity.api.helpdesk.entity.Ticket;
import com.manacommunity.api.helpdesk.repository.EscalationRuleRepository;
import com.manacommunity.api.helpdesk.repository.HelpdeskCategoryRepository;
import com.manacommunity.api.helpdesk.repository.TicketRepository;
import com.manacommunity.api.helpdesk.service.EscalationMatrix;
import com.manacommunity.api.helpdesk.service.HelpdeskSetupService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HelpdeskLadderTest {

    private static EscalationRule level(int number, int after) {
        return EscalationRule.builder().escalationLevel(number).escalateAfterMinutes(after).escalateToRole("ADMIN").build();
    }

    @Test
    @DisplayName("four levels are reached by elapsed time, not counting time on hold")
    void levelsIgnoreHeldTime() {
        List<EscalationRule> ladder = List.of(level(1, 60), level(2, 120), level(3, 240), level(4, 480));
        LocalDateTime now = LocalDateTime.of(2026, 12, 5, 18, 0);
        Ticket ticket = mock(Ticket.class);
        when(ticket.getCreatedAt()).thenReturn(now.minusMinutes(500));

        assertThat(EscalationMatrix.levelDue(ladder, ticket, now)).isEqualTo(4);
        when(ticket.getHeldMinutes()).thenReturn(300L);
        assertThat(EscalationMatrix.levelDue(ladder, ticket, now)).isEqualTo(2);
    }

    @Test
    @DisplayName("a ladder must climb in time, name a known role and have at most four levels")
    void ladderIsValidated() {
        EscalationRuleRepository rules = mock(EscalationRuleRepository.class);
        HelpdeskSetupService service = new HelpdeskSetupService(mock(HelpdeskCategoryRepository.class), rules,
                mock(TicketRepository.class));
        var one = new HelpdeskSetupService.Level(60, "ADMIN");

        assertThatThrownBy(() -> service.saveLadder(1L, "PLUMBING", List.of(one, one)))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.saveLadder(1L, "ALL", List.of(new HelpdeskSetupService.Level(5, "RESIDENT"))))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.saveLadder(1L, "ALL", java.util.Collections.nCopies(5, one)))
                .isInstanceOf(InvalidInputException.class);
        verifyNoInteractions(rules);
    }
}
