package com.manacommunity.api.hrm.service;

import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository;
import com.manacommunity.api.model.NotificationCategory;
import com.manacommunity.api.model.NotificationPriority;
import com.manacommunity.api.model.NotificationType;
import com.manacommunity.api.notification.AppPush;
import com.manacommunity.api.service.NotificationManagementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Tells employees and their approvers about HR changes: a bell entry in the in-app inbox and a push.
 *
 * <p>Nothing is sent until the HR change has been saved, and a failure to notify never undoes the change:
 * {@link #notify} only publishes an event, which {@link Delivery} handles after the transaction commits.
 *
 * <p>Pushes carry a {@code type} the mobile apps map to a fixed screen; the server never sends a route.
 * The inbox entry shows in every app's notification bell.
 */
@Slf4j
@Component
public class HrNotifier {

    /** What happened. The mobile apps open the matching HR screen for each kind. */
    public enum Kind {
        HR_LEAVE_REQUEST, HR_LEAVE_DECISION,
        HR_SHIFT_ASSIGNED, HR_SWAP_REQUEST, HR_SWAP_APPROVAL, HR_SWAP_DECISION,
        HR_PAYSLIP, HR_EXPENSE_SUBMITTED, HR_EXPENSE_DECISION, HR_TRAVEL_DECISION,
        HR_MISSED_CHECK_IN, HR_DOCUMENT_EXPIRY, HR_DOCUMENT_EXPIRY_REVIEW
    }

    /** Screen the inbox entry links to, matching the mobile push router. */
    static final Map<Kind, String> ROUTES = Map.ofEntries(
            Map.entry(Kind.HR_LEAVE_REQUEST, "/hrm/approvals"),
            Map.entry(Kind.HR_LEAVE_DECISION, "/hrm/leaves"),
            Map.entry(Kind.HR_SHIFT_ASSIGNED, "/hrm/shifts"),
            Map.entry(Kind.HR_SWAP_REQUEST, "/hrm/shifts"),
            Map.entry(Kind.HR_SWAP_APPROVAL, "/hrm"),
            Map.entry(Kind.HR_SWAP_DECISION, "/hrm/shifts"),
            Map.entry(Kind.HR_PAYSLIP, "/hrm/payslips"),
            Map.entry(Kind.HR_EXPENSE_SUBMITTED, "/hrm"),
            Map.entry(Kind.HR_EXPENSE_DECISION, "/hrm/expenses"),
            Map.entry(Kind.HR_TRAVEL_DECISION, "/hrm/expenses"),
            Map.entry(Kind.HR_MISSED_CHECK_IN, "/hrm/punch"),
            Map.entry(Kind.HR_DOCUMENT_EXPIRY, "/hrm/profile"),
            Map.entry(Kind.HR_DOCUMENT_EXPIRY_REVIEW, "/hrm/compliance-alerts"));

    /**
     * Kinds whose screen the Field app also has (punch, leaves, payslips, shifts, profile). Everything else,
     * including all approver notices, goes to the Workforce app only.
     */
    static final Set<Kind> FIELD_KINDS = Set.of(Kind.HR_LEAVE_DECISION, Kind.HR_SHIFT_ASSIGNED, Kind.HR_SWAP_REQUEST,
            Kind.HR_SWAP_DECISION, Kind.HR_PAYSLIP, Kind.HR_MISSED_CHECK_IN, Kind.HR_DOCUMENT_EXPIRY);

    /** Apps a notice is pushed to: Workforce always, Field too when it has the screen. */
    static List<String> appsFor(Kind kind) {
        return FIELD_KINDS.contains(kind) ? List.of("workforce", "field") : List.of("workforce");
    }

    public record Notice(Long userId, Long communityId, Long organizationId, Kind kind,
                         String title, String body, Long referenceId) {}

    private final ApplicationEventPublisher events;
    private final HrEmployeeRepository employeeRepository;
    private final HrEmployeeRoleRepository roleRepository;

    @Autowired
    public HrNotifier(ApplicationEventPublisher events, HrEmployeeRepository employeeRepository,
                      HrEmployeeRoleRepository roleRepository) {
        this.events = events;
        this.employeeRepository = employeeRepository;
        this.roleRepository = roleRepository;
    }

    /** Notify one employee (through the Mana account linked to their HR record). */
    public void notify(HrEmployee employee, Kind kind, String title, String body, Long referenceId) {
        if (employee == null || employee.getManaUserId() == null) {
            return;
        }
        Long communityId = employee.getOrganization() != null ? employee.getOrganization().getCommunityId() : null;
        Long orgId = employee.getOrganization() != null ? employee.getOrganization().getId() : null;
        events.publishEvent(new Notice(employee.getManaUserId(), communityId, orgId, kind, title, body, referenceId));
    }

    public void notifyAll(Collection<HrEmployee> employees, Kind kind, String title, String body, Long referenceId) {
        Set<Long> seen = new LinkedHashSet<>();
        for (HrEmployee e : employees) {
            if (e != null && e.getManaUserId() != null && seen.add(e.getManaUserId())) {
                notify(e, kind, title, body, referenceId);
            }
        }
    }

    /**
     * Who decides on this employee's requests: their reporting manager when they have one who still works here, otherwise the
     * organisation's HR admins and HR managers. Never the employee themself, nor anyone in {@code exclude}.
     */
    public List<HrEmployee> approversFor(HrEmployee employee, boolean hrOnly, Collection<Long> excludeUserIds) {
        Long orgId = employee.getOrganization() != null ? employee.getOrganization().getId() : null;
        if (orgId == null) {
            return List.of();
        }
        Set<Long> exclude = new LinkedHashSet<>(excludeUserIds == null ? List.of() : excludeUserIds);
        exclude.add(employee.getManaUserId());
        if (!hrOnly && employee.getReportingManagerId() != null) {
            List<HrEmployee> manager = employeeRepository.findByIdAndOrganizationId(employee.getReportingManagerId(), orgId)
                    .filter(m -> m.getEmploymentStatus().isWorking() && m.getManaUserId() != null && !exclude.contains(m.getManaUserId()))
                    .map(List::of).orElse(List.of());
            if (!manager.isEmpty()) {
                return manager;
            }
        }
        return hrStaff(orgId, exclude);
    }

    /** HR admins and HR managers who still work in the organisation, minus the excluded Mana users. */
    public List<HrEmployee> hrStaff(Long orgId, Collection<Long> excludeUserIds) {
        Set<Long> exclude = new LinkedHashSet<>(excludeUserIds == null ? List.of() : excludeUserIds);
        return roleRepository.findByOrganizationIdAndIsActiveTrue(orgId).stream()
                .filter(r -> r.getRole() == HrmRole.HR_ADMIN || r.getRole() == HrmRole.HR_MANAGER)
                .map(HrEmployeeRole::getEmployee)
                .filter(Objects::nonNull)
                .filter(e -> e.getEmploymentStatus().isWorking() && e.getManaUserId() != null && !exclude.contains(e.getManaUserId()))
                .distinct()
                .toList();
    }

    /** Writes the inbox entry and sends the push once the HR change is committed. */
    @Slf4j
    @Component
    static class Delivery {
        @Autowired(required = false)
        private NotificationManagementService inbox;
        @Autowired(required = false)
        private AppPush push;

        @Async
        @TransactionalEventListener(fallbackExecution = true)
        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void on(Notice n) {
            String route = ROUTES.get(n.kind());
            if (inbox != null) {
                try {
                    inbox.createNotification(n.userId(), NotificationType.GENERAL, NotificationCategory.GENERAL,
                            n.title(), n.body(), route, null, n.referenceId(), NotificationPriority.NORMAL,
                            "{\"kind\":\"" + n.kind().name() + "\",\"organizationId\":" + n.organizationId() + "}",
                            n.communityId());
                } catch (RuntimeException ex) {
                    log.warn("HR inbox entry {} for user {} failed: {}", n.kind(), n.userId(), ex.getMessage());
                }
            }
            if (push != null) {
                Map<String, Object> data = new java.util.HashMap<>();
                data.put("type", n.kind().name());
                if (n.referenceId() != null) data.put("referenceId", n.referenceId());
                if (n.organizationId() != null) data.put("organizationId", n.organizationId());
                for (String app : appsFor(n.kind())) {
                    push.send(n.userId(), app, n.title(), n.body(), data);
                }
            }
        }
    }
}
