package com.manacommunity.api.automation.rules;

import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.notification.AppPush;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * The society's built-in rules. Overdue maintenance reminders and visitor-overstay alerts run here and
 * can be switched on/off per society; helpdesk escalation runs in HelpdeskEscalationScheduler and is always on.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SocietyRulesService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    static final Set<String> OPEN_BILLS = Set.of("UNPAID", "OVERDUE", "PARTIAL");
    public static final String DUES = "DUES_REMINDER", OVERSTAY = "VISITOR_OVERSTAY", HELPDESK = "HELPDESK_SLA_ESCALATION";

    private final SocietyAutomationSettingsRepository settingsRepo;
    private final CommunityRepository communities;
    private final InvoiceRepository invoices;
    private final InvoiceSettlementService settlements;
    private final VisitorPassRepository passes;
    private final AppUserRepository users;
    private final AppPush push;

    public record Rule(String id, String name, String description, boolean enabled, boolean editable,
                       Map<String, Integer> settings, LocalDateTime lastRunAt, Integer lastRunCount, String lastRunLabel) {}

    public record RuleUpdate(Boolean enabled, Integer daysAfterDue, Integer repeatEveryDays, Integer hours) {}

    SocietyAutomationSettings settingsFor(Long communityId) {
        return settingsRepo.findById(communityId).orElseGet(() -> SocietyAutomationSettings.builder().communityId(communityId).build());
    }

    @Transactional(readOnly = true)
    public List<Rule> rules(Long communityId) {
        SocietyAutomationSettings s = settingsFor(communityId);
        return List.of(
                new Rule(DUES, "Overdue maintenance reminder",
                        "When a maintenance bill is " + s.getDuesReminderDaysAfter() + " days past its due date, the resident gets a reminder in the app, repeated every "
                                + s.getDuesReminderEveryDays() + " days until it is paid.",
                        s.isDuesReminderEnabled(), true,
                        Map.of("daysAfterDue", s.getDuesReminderDaysAfter(), "repeatEveryDays", s.getDuesReminderEveryDays()),
                        s.getLastDuesRunAt(), s.getLastDuesSent(), "reminders sent"),
                new Rule(OVERSTAY, "Visitor still inside",
                        "When a visitor is still checked in " + s.getOverstayHours() + " hours after entering, the gate and the host resident are told, once per visit.",
                        s.isOverstayEnabled(), true, Map.of("hours", s.getOverstayHours()),
                        s.getLastOverstayRunAt(), s.getLastOverstayAlerts(), "visitors flagged"),
                new Rule(HELPDESK, "Helpdesk escalation",
                        "Open tickets past their time limit are escalated level by level to the assignee, facility managers and then the society admin. Always on.",
                        true, false, Map.of(), null, null, null));
    }

    @Transactional
    public List<Rule> update(AppUser admin, Long communityId, String ruleId, RuleUpdate u) {
        if (!(admin.hasRole("ADMIN") || admin.hasRole("COMMUNITY_ADMIN") || admin.hasRole("SUPER_ADMIN"))) {
            throw new AccessDeniedException("Only the society admin can change society rules.");
        }
        if (u == null) throw new IllegalArgumentException("Nothing to change.");
        SocietyAutomationSettings s = settingsFor(communityId);
        switch (ruleId) {
            case DUES -> {
                if (u.enabled() != null) s.setDuesReminderEnabled(u.enabled());
                if (u.daysAfterDue() != null) s.setDuesReminderDaysAfter(range(u.daysAfterDue(), 0, 60, "Days after due"));
                if (u.repeatEveryDays() != null) s.setDuesReminderEveryDays(range(u.repeatEveryDays(), 1, 30, "Repeat every"));
            }
            case OVERSTAY -> {
                if (u.enabled() != null) s.setOverstayEnabled(u.enabled());
                if (u.hours() != null) s.setOverstayHours(range(u.hours(), 1, 24, "Hours"));
            }
            case HELPDESK -> throw new IllegalArgumentException("Helpdesk escalation is always on.");
            default -> throw new IllegalArgumentException("Unknown rule.");
        }
        s.setUpdatedBy(admin.getId());
        s.setUpdatedAt(LocalDateTime.now());
        settingsRepo.save(s);
        return rules(communityId);
    }

    private static int range(int v, int min, int max, String what) {
        if (v < min || v > max) throw new IllegalArgumentException(what + " must be between " + min + " and " + max + ".");
        return v;
    }

    // ── Rule 1: overdue maintenance reminders (daily) ──

    @Transactional
    public int runDuesReminders(Long communityId, LocalDateTime now) {
        SocietyAutomationSettings s = settingsFor(communityId);
        if (!s.isDuesReminderEnabled()) return 0;
        LocalDate cutoff = now.toLocalDate().minusDays(s.getDuesReminderDaysAfter());
        List<Invoice> overdue = invoices.findByCommunityIdAndStatusInAndDueDateLessThanEqual(communityId, OPEN_BILLS, cutoff);
        Map<Long, BigDecimal> paid = overdue.isEmpty() ? Map.of() : settlements.paidFor(overdue);
        NumberFormat inr = NumberFormat.getNumberInstance(new Locale("en", "IN"));
        inr.setMaximumFractionDigits(2);
        DateTimeFormatter date = DateTimeFormatter.ofPattern("d MMM");
        int sent = 0;
        for (Invoice inv : overdue) {
            if (inv.getResident() == null || inv.getDueDate() == null) continue;
            if (inv.getLastReminderAt() != null && inv.getLastReminderAt().isAfter(now.minusDays(s.getDuesReminderEveryDays()))) continue;
            BigDecimal total = inv.getTotalAmount() == null ? BigDecimal.ZERO : inv.getTotalAmount();
            BigDecimal left = total.subtract(paid.getOrDefault(inv.getId(), BigDecimal.ZERO)).setScale(2, RoundingMode.HALF_UP);
            if (left.signum() <= 0) continue;
            push.send(inv.getResident().getId(), "community", "Maintenance due",
                    "₹" + inr.format(left) + " for " + (inv.getInvoiceNumber() == null ? "your maintenance bill" : inv.getInvoiceNumber())
                            + " was due on " + date.format(inv.getDueDate()) + ". Tap to pay.",
                    Map.of("route", "/finance/maintenance", "invoiceId", String.valueOf(inv.getId())));
            inv.setLastReminderAt(now);
            invoices.save(inv);
            sent++;
        }
        s.setLastDuesRunAt(now);
        s.setLastDuesSent(sent);
        settingsRepo.save(s);
        return sent;
    }

    // ── Rule 2: visitor still inside (every 10 minutes) ──

    @Transactional
    public int runOverstayAlerts(Long communityId, LocalDateTime now) {
        SocietyAutomationSettings s = settingsFor(communityId);
        if (!s.isOverstayEnabled()) return 0;
        List<VisitorPass> late = passes.findByCommunityIdAndStatusAndCheckedInAtBeforeAndCheckedOutAtIsNullAndOverstayAlertedAtIsNull(
                communityId, VisitorPass.PassStatus.CHECKED_IN, now.minusHours(s.getOverstayHours()));
        if (late.isEmpty()) {
            s.setLastOverstayRunAt(now);
            s.setLastOverstayAlerts(0);
            settingsRepo.save(s);
            return 0;
        }
        Set<Long> gate = new LinkedHashSet<>();
        for (String role : List.of("GUARD", "SECURITY", "SECURITY_GUARD")) {
            users.findByCommunityIdAndUserRoleName(communityId, role).forEach(u -> gate.add(u.getId()));
        }
        for (VisitorPass p : late) {
            String who = p.getVisitorName() == null ? "A visitor" : p.getVisitorName();
            String flat = p.getFlatNumber() == null ? "" : " for " + p.getFlatNumber();
            long hours = java.time.Duration.between(p.getCheckedInAt(), now).toHours();
            Map<String, Object> data = Map.of("route", "/guard/tabs/visitors", "passId", String.valueOf(p.getId()));
            for (Long g : gate) {
                push.send(g, "gate", "Visitor still inside", who + flat + " entered " + hours + " hours ago and has not checked out.", data);
            }
            if (p.getResident() != null) {
                push.send(p.getResident().getId(), "community", "Your visitor is still inside",
                        who + " entered " + hours + " hours ago and has not checked out. Let the gate know if they have left.",
                        Map.of("route", "/visitors", "passId", String.valueOf(p.getId())));
            }
            p.setOverstayAlertedAt(now);
            passes.save(p);
        }
        if (gate.isEmpty()) log.warn("Overstay alerts for community {} but no guard accounts to notify", communityId);
        s.setLastOverstayRunAt(now);
        s.setLastOverstayAlerts(late.size());
        settingsRepo.save(s);
        return late.size();
    }

    /** Every society's id, for the schedulers. */
    @Transactional(readOnly = true)
    public List<Long> communityIds() {
        return communities.findAll().stream().map(Community::getId).filter(Objects::nonNull).toList();
    }
}
