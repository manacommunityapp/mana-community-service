package com.manacommunity.api.unit.service;

import com.manacommunity.api.automation.rules.SocietyAutomationSettings;
import com.manacommunity.api.automation.rules.SocietyAutomationSettingsRepository;
import com.manacommunity.api.automation.rules.SocietyRulesService;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.notification.AppPush;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Society rules: dues reminders and visitor-overstay alerts")
class SocietyRulesServiceTest {

    private final SocietyAutomationSettingsRepository settings = mock(SocietyAutomationSettingsRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoiceSettlementService settlements = mock(InvoiceSettlementService.class);
    private final VisitorPassRepository passes = mock(VisitorPassRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final AppPush push = mock(AppPush.class);
    private final SocietyRulesService service = new SocietyRulesService(settings, mock(CommunityRepository.class), invoices, settlements, passes, users, push);
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 24, 10, 0);
    private final java.util.Map<Long, SocietyAutomationSettings> stored = new java.util.HashMap<>();

    @org.junit.jupiter.api.BeforeEach
    void rememberSettings() {
        when(settings.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(stored.get(i.<Long>getArgument(0))));
        when(settings.save(any())).thenAnswer(i -> { SocietyAutomationSettings x = i.getArgument(0); stored.put(x.getCommunityId(), x); return x; });
    }

    @Test
    @DisplayName("An overdue bill is reminded with what is left to pay, then not again until the repeat period")
    void dues() {
        AppUser asha = AppUser.builder().id(7L).build();
        Invoice bill = Invoice.builder().id(3L).invoiceNumber("INV-12").resident(asha)
                .totalAmount(new BigDecimal("4500")).dueDate(LocalDate.of(2026, 12, 10)).status("PARTIAL").build();
        when(invoices.findByCommunityIdAndStatusInAndDueDateLessThanEqual(eq(1L), any(), any())).thenReturn(List.of(bill));
        when(settlements.paidFor(any())).thenReturn(Map.of(3L, new BigDecimal("1000")));

        assertThat(service.runDuesReminders(1L, now)).isEqualTo(1);
        verify(push).send(eq(7L), eq("community"), eq("Maintenance due"), contains("₹3,500"), anyMap());
        assertThat(bill.getLastReminderAt()).isEqualTo(now);

        assertThat(service.runDuesReminders(1L, now.plusDays(3))).isZero();
        assertThat(service.runDuesReminders(1L, now.plusDays(7))).isEqualTo(1);
    }

    @Test
    @DisplayName("A switched-off rule does nothing")
    void disabled() {
        stored.put(1L, SocietyAutomationSettings.builder().communityId(1L).duesReminderEnabled(false).overstayEnabled(false).build());
        assertThat(service.runDuesReminders(1L, now)).isZero();
        assertThat(service.runOverstayAlerts(1L, now)).isZero();
        verifyNoInteractions(push);
    }

    @Test
    @DisplayName("A visitor past the limit is flagged to every guard and the host, once")
    void overstay() {
        AppUser host = AppUser.builder().id(8L).build();
        VisitorPass pass = new VisitorPass();
        pass.setId(11L);
        pass.setVisitorName("Ravi");
        pass.setFlatNumber("B-302");
        pass.setResident(host);
        pass.setCheckedInAt(now.minusHours(4));
        when(passes.findByCommunityIdAndStatusAndCheckedInAtBeforeAndCheckedOutAtIsNullAndOverstayAlertedAtIsNull(1L, VisitorPass.PassStatus.CHECKED_IN, now.minusHours(3)))
                .thenReturn(List.of(pass));
        when(users.findByCommunityIdAndUserRoleName(1L, "GUARD")).thenReturn(List.of(AppUser.builder().id(20L).build(), AppUser.builder().id(21L).build()));
        when(users.findByCommunityIdAndUserRoleName(1L, "SECURITY")).thenReturn(List.of(AppUser.builder().id(20L).build()));

        assertThat(service.runOverstayAlerts(1L, now)).isEqualTo(1);
        verify(push).send(eq(20L), eq("gate"), eq("Visitor still inside"), contains("Ravi for B-302 entered 4 hours ago"), anyMap());
        verify(push).send(eq(21L), eq("gate"), anyString(), anyString(), anyMap());
        verify(push).send(eq(8L), eq("community"), eq("Your visitor is still inside"), anyString(), anyMap());
        assertThat(pass.getOverstayAlertedAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("Only the society admin changes rules, within sensible limits; helpdesk escalation stays on")
    void settingsAreGuarded() {
        AppUser resident = mock(AppUser.class);
        assertThatThrownBy(() -> service.update(resident, 1L, SocietyRulesService.OVERSTAY, new SocietyRulesService.RuleUpdate(false, null, null, null)))
                .isInstanceOf(AccessDeniedException.class);
        AppUser admin = mock(AppUser.class);
        when(admin.hasRole("COMMUNITY_ADMIN")).thenReturn(true);
        assertThatThrownBy(() -> service.update(admin, 1L, SocietyRulesService.OVERSTAY, new SocietyRulesService.RuleUpdate(null, null, null, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.update(admin, 1L, SocietyRulesService.HELPDESK, new SocietyRulesService.RuleUpdate(false, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        var rules = service.update(admin, 1L, SocietyRulesService.OVERSTAY, new SocietyRulesService.RuleUpdate(true, null, null, 2));
        assertThat(rules.get(1).settings()).containsEntry("hours", 2);
        assertThat(stored.get(1L).getOverstayHours()).isEqualTo(2);
    }
}
