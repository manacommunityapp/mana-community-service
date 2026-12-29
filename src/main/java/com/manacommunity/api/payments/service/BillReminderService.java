package com.manacommunity.api.payments.service;

import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.payments.entity.BillReminder;
import com.manacommunity.api.payments.repository.BillReminderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class BillReminderService {
    private final BillReminderRepository repo;
    private final com.manacommunity.api.notification.resident.ResidentNotifier notifier;

    public List<BillReminder> listByUser(Long communityId, Long userId) {
        return repo.findByCommunityIdAndUserId(communityId, userId);
    }

    public List<BillReminder> listAll(Long communityId) {
        return repo.findByCommunityId(communityId);
    }

    @Transactional
    public BillReminder create(BillReminder reminder) {
        return repo.save(reminder);
    }

    @Transactional
    public BillReminder markPaid(Long communityId, Long id, Long actorUserId, boolean isAdmin) {
        BillReminder r = repo.findById(id)
            .filter(x -> x.getCommunityId().equals(communityId))
            .orElseThrow(() -> new IllegalArgumentException("Reminder not found"));
        if (!isAdmin && !Objects.equals(r.getUserId(), actorUserId)) {
            throw new AccessDeniedException("Cannot modify another user's bill reminder");
        }
        r.setPaid(true);
        r.setPaidAt(Instant.now());
        return repo.save(r);
    }

    /**
     * Sends reminders that have reached their lead time. Not transactional: each reminder is saved on
     * its own, and one is marked sent only after the resident actually received it.
     */
    @Scheduled(cron = "0 0 9 * * *")
    public void sendDueReminders() {
        LocalDate today = LocalDate.now();
        List<BillReminder> candidates = repo.findByPaidFalseAndReminderSentFalseAndDueDateLessThanEqual(today.plusDays(30));
        for (BillReminder r : candidates) {
            int leadDays = r.getReminderDays() != null ? r.getReminderDays() : 3;
            if (r.getDueDate().isAfter(today.plusDays(leadDays))) {
                continue;
            }
            String body = r.getBillerName() + " (" + r.getBillType() + ")"
                    + (r.getAmount() != null ? " of Rs." + r.getAmount() : "")
                    + (r.getDueDate().isBefore(today) ? " was due on " : " is due on ") + r.getDueDate() + ".";
            if (notifier.notify(new ResidentNoticeRequested(
                    r.getUserId(), r.getCommunityId(), "Bill reminder", body, "/finance/bills"))) {
                r.setReminderSent(true);
                r.setReminderSentAt(Instant.now());
                repo.save(r);
            }
        }
    }
}
