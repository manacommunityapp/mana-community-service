package com.manacommunity.api.events.service;

import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.email.EmailProperties;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventScheduledNotification;
import com.manacommunity.api.events.repository.EventScheduledNotificationRepository;
import com.manacommunity.api.model.NotificationCategory;
import com.manacommunity.api.model.NotificationPriority;
import com.manacommunity.api.model.NotificationType;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationChannel;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.service.NotificationManagementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.util.HtmlUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;

import static com.manacommunity.api.events.service.EventScheduledNotificationService.CANCELLED;
import static com.manacommunity.api.events.service.EventScheduledNotificationService.FAILED;
import static com.manacommunity.api.events.service.EventScheduledNotificationService.SCHEDULED;
import static com.manacommunity.api.events.service.EventScheduledNotificationService.SENDING;
import static com.manacommunity.api.events.service.EventScheduledNotificationService.SENT;

/**
 * Sends event notifications when they fall due. A row is claimed (scheduled to sending) before anything goes out, so
 * two servers, or the poll and "Send now", cannot both send it.
 */
@Slf4j
@Component
public class EventNotificationDispatcher {

    /** Organisers pick India wall-clock times, whatever timezone the server runs in. */
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    /** Later than this, a reminder is misleading rather than late. */
    static final Duration MAX_DELAY = Duration.ofHours(1);

    /** A send still unfinished after this was cut off, for example by a restart. */
    private static final Duration STUCK_AFTER = Duration.ofHours(2);
    private static final int BATCH = 50;
    private static final int MAX_TITLE = 200;

    /** Published when a notification should go out now rather than at the next poll. */
    public record DueNow(Long notificationId) {}

    private record Message(String title, String body) {}

    private final EventScheduledNotificationRepository notificationRepo;
    private final EventNotificationRecipients recipients;
    private final UnifiedNotificationService orchestrator;
    private final NotificationManagementService inbox;
    private final EmailProperties emailProperties;
    private final Executor executor;

    public EventNotificationDispatcher(EventScheduledNotificationRepository notificationRepo,
                                       EventNotificationRecipients recipients,
                                       UnifiedNotificationService orchestrator,
                                       NotificationManagementService inbox,
                                       EmailProperties emailProperties,
                                       @Qualifier("notificationExecutor") Executor executor) {
        this.notificationRepo = notificationRepo;
        this.recipients = recipients;
        this.orchestrator = orchestrator;
        this.inbox = inbox;
        this.emailProperties = emailProperties;
        this.executor = executor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(DueNow due) {
        submit(due.notificationId());
    }

    @Scheduled(fixedDelayString = "${app.events.notification-poll-ms:60000}", initialDelay = 60_000)
    public void sendDue() {
        LocalDateTime now = LocalDateTime.now();
        int stuck = notificationRepo.failStuck(now.minus(STUCK_AFTER), now);
        if (stuck > 0) {
            log.error("{} event notification(s) were interrupted while sending and are marked failed", stuck);
        }
        notificationRepo.findDueIds(LocalDateTime.now(IST), PageRequest.of(0, BATCH)).forEach(this::submit);
    }

    private void submit(Long id) {
        try {
            executor.execute(() -> dispatch(id));
        } catch (RuntimeException e) {
            log.warn("Event notification {} not started, the next poll retries it: {}", id, e.getMessage());
        }
    }

    void dispatch(Long id) {
        if (notificationRepo.transition(id, List.of(SCHEDULED), SENDING, LocalDateTime.now()) == 0) {
            return; // paused, cancelled, or already taken
        }
        try {
            EventScheduledNotification n = notificationRepo.findWithEvent(id).orElseThrow();
            Long communityId = n.getEvent().getCommunity() != null ? n.getEvent().getCommunity().getId() : null;
            TenantContext context = TenantContext.builder()
                    .organizationId(TenantContext.DEFAULT_ORG_ID).communityId(communityId).build();
            TenantContext.runWith(context, () -> process(n, communityId));
        } catch (Exception e) {
            log.error("Event notification {} failed", id, e);
            notificationRepo.transition(id, List.of(SENDING), FAILED, LocalDateTime.now());
        }
    }

    private void process(EventScheduledNotification n, Long communityId) {
        LocalDateTime now = LocalDateTime.now(IST);
        boolean repeats = repeatDays(n) > 0;
        if (n.getEvent().getStatus() == EventCommunity.EventStatus.CANCELLED
                && (repeats || "reminder".equalsIgnoreCase(n.getType()))) {
            finish(n, CANCELLED, n.getScheduledAt(), n.getSentAt(), n.getRecipientsCount());
            return;
        }

        LocalDateTime next = nextOccurrence(n, now);
        if (n.getScheduledAt().isBefore(now.minus(MAX_DELAY))) {
            log.warn("Event notification {} was due at {} and is too late to send", n.getId(), n.getScheduledAt());
            finish(n, next != null ? SCHEDULED : FAILED, next != null ? next : n.getScheduledAt(),
                    n.getSentAt(), n.getRecipientsCount());
            return;
        }

        List<Long> userIds = recipients.resolve(n.getEvent().getId(), communityId, n.isSendToAll(),
                EventScheduledNotificationService.parseIds(n.getRecipientIdsJson()));
        List<NotificationChannel> channels = EventScheduledNotificationService.parseChannels(n.getChannels());
        Message message = messageFor(n);
        int reached = 0;
        for (Long userId : userIds) {
            boolean accepted = false;
            for (NotificationChannel channel : channels) {
                accepted |= send(n, communityId, userId, channel, message);
            }
            if (accepted) {
                reached++;
            }
        }
        log.info("Event notification {} handed over for {} of {} recipients", n.getId(), reached, userIds.size());

        String status = next != null ? SCHEDULED : reached > 0 ? SENT : FAILED;
        finish(n, status, next != null ? next : n.getScheduledAt(), reached > 0 ? now : n.getSentAt(), reached);
    }

    private void finish(EventScheduledNotification n, String status, LocalDateTime scheduledAt,
                        LocalDateTime sentAt, int reached) {
        notificationRepo.finish(n.getId(), status, scheduledAt, sentAt, reached, LocalDateTime.now());
    }

    /** One channel per call: a failed SMS rolls back its own transaction and must not take the others with it. */
    private boolean send(EventScheduledNotification n, Long communityId, Long userId,
                         NotificationChannel channel, Message message) {
        if (channel == NotificationChannel.EMAIL
                && (!emailProperties.isEnabled() || emailProperties.isOtpOnlyMode())) {
            return false; // the mail service would drop it without an error
        }
        String body = channel == NotificationChannel.EMAIL
                ? HtmlUtils.htmlEscape(message.body()).replace("\n", "<br>") : message.body();
        try {
            boolean accepted = orchestrator.orchestrate(UnifiedNotificationRequest.builder()
                    .recipientUserId(userId)
                    .category(NotificationEnums.NotificationCategory.COMMUNITY_NOTICE)
                    .explicitChannels(List.of(channel))
                    .title(message.title())
                    .body(body)
                    .data(Map.of("type", "EVENT_UPDATED", "eventId", n.getEvent().getId()))
                    .actionUrl("/events")
                    .build()).isOverallAccepted();
            if (accepted && channel == NotificationChannel.IN_APP) {
                // The orchestrator only reaches people who are online; this puts it in the inbox for everyone else.
                inbox.createNotification(userId, NotificationType.EVENT_UPDATED, NotificationCategory.EVENTS,
                        message.title(), message.body(), "/events", null, null,
                        NotificationPriority.NORMAL, null, communityId);
            }
            return accepted;
        } catch (Exception e) {
            log.warn("Event notification {} to user {} by {} failed: {}", n.getId(), userId, channel, e.getMessage());
            return false;
        }
    }

    /** The first repeat after now, or null when it does not repeat or the event will be over by then. */
    static LocalDateTime nextOccurrence(EventScheduledNotification n, LocalDateTime now) {
        int days = repeatDays(n);
        if (days == 0) {
            return null;
        }
        LocalDateTime next = n.getScheduledAt().plusDays(days);
        while (!next.isAfter(now)) {
            next = next.plusDays(days);
        }
        LocalDate lastDay = n.getEvent().getEndDate() != null ? n.getEvent().getEndDate() : n.getEvent().getStartDate();
        return lastDay == null || next.toLocalDate().isAfter(lastDay) ? null : next;
    }

    private static int repeatDays(EventScheduledNotification n) {
        String mode = n.getRepeatMode() == null ? "" : n.getRepeatMode().toLowerCase(Locale.ROOT);
        return switch (mode) {
            case "daily" -> 1;
            case "weekly" -> 7;
            case "custom" -> n.getCustomRepeatDays() != null ? Math.max(1, n.getCustomRepeatDays()) : 2;
            default -> 0;
        };
    }

    private static Message messageFor(EventScheduledNotification n) {
        EventCommunity event = n.getEvent();
        boolean update = "update".equalsIgnoreCase(n.getType());
        String title = (update ? "Update: " : "custom".equalsIgnoreCase(n.getType()) ? "" : "Reminder: ")
                + event.getTitle();
        String body = n.getCustomMessage() == null ? "" : n.getCustomMessage().strip();

        // The agenda and sponsor screens put their subject on the first line.
        if (body.startsWith("Subject:")) {
            int end = body.indexOf('\n');
            String subject = body.substring("Subject:".length(), end < 0 ? body.length() : end).strip();
            title = subject.isEmpty() ? title : subject;
            body = end < 0 ? "" : body.substring(end).strip();
        }
        if (body.isEmpty()) {
            body = (update ? "There is an update to " : "") + event.getTitle() + (update ? ", " : " is ") + when(event);
        }
        return new Message(title.length() > MAX_TITLE ? title.substring(0, MAX_TITLE) : title, body);
    }

    private static String when(EventCommunity event) {
        String text = "on " + event.getStartDate().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH));
        if (event.getStartTime() != null) {
            text += " at " + event.getStartTime().format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH));
        }
        if (event.getVenue() != null && !event.getVenue().isBlank()) {
            text += ", " + event.getVenue().strip();
        }
        return text + ".";
    }
}
