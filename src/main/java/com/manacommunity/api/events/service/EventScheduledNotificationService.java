package com.manacommunity.api.events.service;

import com.manacommunity.api.events.dto.NotificationStatsResponse;
import com.manacommunity.api.events.dto.ScheduleNotificationRequest;
import com.manacommunity.api.events.dto.ScheduledNotificationResponse;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventScheduledNotification;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.events.repository.EventScheduledNotificationRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.InvalidStateTransitionException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationChannel;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventScheduledNotificationService {

    static final String SCHEDULED = "scheduled";
    static final String SENDING = "sending";
    static final String SENT = "sent";
    static final String PAUSED = "paused";
    static final String FAILED = "failed";
    static final String CANCELLED = "cancelled";

    /** How far back a chosen time may be before it is a mistake rather than a slow click. */
    private static final int PAST_TOLERANCE_MINUTES = 5;

    private final EventScheduledNotificationRepository notificationRepo;
    private final EventCommunityRepository eventRepo;
    private final EventNotificationRecipients recipients;
    private final ApplicationEventPublisher events;

    /** Saves the notification for {@link EventNotificationDispatcher} to send, straight away when it is due now. */
    @Transactional
    public ScheduledNotificationResponse schedule(Long eventId, ScheduleNotificationRequest req, AppUser user) {
        EventCommunity event = requireManagedEvent(eventId, user);
        LocalDateTime now = LocalDateTime.now(EventNotificationDispatcher.IST);
        LocalDateTime schedTime = req.isSendNow() ? now : requireTime(req.getScheduledAt(), now);

        EventScheduledNotification notif = EventScheduledNotification.builder()
                .event(event)
                .type(req.getType() != null ? req.getType().toLowerCase() : "reminder")
                .channels(req.getChannels() != null ? channelNames(req.getChannels()) : "email")
                .sendNow(req.isSendNow())
                .scheduledAt(schedTime)
                .repeatMode(req.getRepeat() != null ? req.getRepeat().toLowerCase() : "none")
                .customRepeatDays(req.getCustomRepeatDays())
                .sendToAll(req.isSendToAll())
                .recipientIdsJson(req.isSendToAll() ? null : idsAsJson(req.getRecipientIds()))
                .customMessage(req.getCustomMessage())
                .status(SCHEDULED)
                .recipientsCount(countRecipients(event, req.isSendToAll(), req.getRecipientIds()))
                .community(event.getCommunity())
                .createdBy(user)
                .build();

        EventScheduledNotification saved = notificationRepo.save(notif);
        log.info("Scheduled notification created: id={}, eventId={}, at={}", saved.getId(), eventId, schedTime);
        if (!schedTime.isAfter(now)) {
            events.publishEvent(new EventNotificationDispatcher.DueNow(saved.getId()));
        }
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public Page<ScheduledNotificationResponse> list(Long eventId, String status, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, size));
        Page<EventScheduledNotification> pageResult;
        if (status != null && !status.isBlank()) {
            pageResult = notificationRepo.findByEventIdAndStatusOrderByCreatedAtDesc(eventId, status.toLowerCase(), pageable);
        } else {
            pageResult = notificationRepo.findByEventIdOrderByCreatedAtDesc(eventId, pageable);
        }
        return pageResult.map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public ScheduledNotificationResponse getById(Long eventId, Long notificationId) {
        EventScheduledNotification notif = notificationRepo.findById(notificationId)
                .filter(n -> n.getEvent().getId().equals(eventId))
                .orElseThrow(() -> new ResourceNotFoundException("Scheduled Notification", notificationId));
        return toResponse(notif);
    }

    @Transactional
    public ScheduledNotificationResponse update(Long eventId, Long notificationId, ScheduleNotificationRequest req,
                                                AppUser user) {
        EventScheduledNotification notif = requireManaged(eventId, notificationId, user);
        requireStatus(notif, "edited", SCHEDULED, PAUSED);

        if (req.getType() != null) notif.setType(req.getType().toLowerCase());
        if (req.getChannels() != null) notif.setChannels(channelNames(req.getChannels()));
        if (req.getScheduledAt() != null) {
            notif.setScheduledAt(requireTime(req.getScheduledAt(), LocalDateTime.now(EventNotificationDispatcher.IST)));
        }
        if (req.getRepeat() != null) notif.setRepeatMode(req.getRepeat().toLowerCase());
        if (req.getCustomRepeatDays() != null) notif.setCustomRepeatDays(req.getCustomRepeatDays());
        if (req.getCustomMessage() != null) notif.setCustomMessage(req.getCustomMessage());
        List<Long> ids = req.getRecipientIds() != null ? req.getRecipientIds() : parseIds(notif.getRecipientIdsJson());
        notif.setSendToAll(req.isSendToAll());
        notif.setRecipientIdsJson(req.isSendToAll() ? null : idsAsJson(ids));
        notif.setRecipientsCount(countRecipients(notif.getEvent(), req.isSendToAll(), ids));

        return toResponse(notificationRepo.save(notif));
    }

    @Transactional
    public ScheduledNotificationResponse pause(Long eventId, Long notificationId, AppUser user) {
        return move(requireManaged(eventId, notificationId, user), PAUSED, SCHEDULED);
    }

    @Transactional
    public ScheduledNotificationResponse resume(Long eventId, Long notificationId, AppUser user) {
        EventScheduledNotification notif = requireManaged(eventId, notificationId, user);
        if (!canResume(notif)) {
            throw new InvalidInputException("The scheduled time has passed. Choose a new time first.");
        }
        return move(notif, SCHEDULED, PAUSED);
    }

    /** Sends it again. Like a new one, it counts as sent only once the dispatcher has sent it. */
    @Transactional
    public ScheduledNotificationResponse resend(Long eventId, Long notificationId, AppUser user) {
        EventScheduledNotification notif = requireManaged(eventId, notificationId, user);
        requireStatus(notif, "resent", SENT, FAILED);
        notif.setScheduledAt(LocalDateTime.now(EventNotificationDispatcher.IST));
        notif.setStatus(SCHEDULED);
        events.publishEvent(new EventNotificationDispatcher.DueNow(notificationId));
        return toResponse(notificationRepo.save(notif));
    }

    @Transactional
    public void cancel(Long eventId, Long notificationId, AppUser user) {
        move(requireManaged(eventId, notificationId, user), CANCELLED, SCHEDULED, PAUSED);
    }

    @Transactional
    public int pauseAll(Long eventId, AppUser user) {
        return moveAll(eventId, user, n -> true, PAUSED, SCHEDULED);
    }

    @Transactional
    public int resumeAll(Long eventId, AppUser user) {
        return moveAll(eventId, user, EventScheduledNotificationService::canResume, SCHEDULED, PAUSED);
    }

    @Transactional
    public int cancelAll(Long eventId, AppUser user) {
        return moveAll(eventId, user, n -> true, CANCELLED, SCHEDULED, PAUSED);
    }

    /** The event, if the user may send to its attendees: their own society's, or any for a super admin. */
    private EventCommunity requireManagedEvent(Long eventId, AppUser user) {
        Optional<EventCommunity> event = user.hasRole("SUPER_ADMIN") ? eventRepo.findById(eventId)
                : user.getCommunity() == null ? Optional.empty()
                : eventRepo.findByIdAndCommunity_Id(eventId, user.getCommunity().getId());
        return event.orElseThrow(() -> new ResourceNotFoundException("Event", eventId));
    }

    private EventScheduledNotification requireManaged(Long eventId, Long notificationId, AppUser user) {
        requireManagedEvent(eventId, user);
        return notificationRepo.findById(notificationId)
                .filter(n -> n.getEvent().getId().equals(eventId))
                .orElseThrow(() -> new ResourceNotFoundException("Scheduled Notification", notificationId));
    }

    private static void requireStatus(EventScheduledNotification notif, String action, String... allowed) {
        if (!List.of(allowed).contains(notif.getStatus())) {
            throw new InvalidStateTransitionException("notification", notif.getStatus(), action);
        }
    }

    private ScheduledNotificationResponse move(EventScheduledNotification notif, String to, String... from) {
        // Decided in the database, because the dispatcher may be claiming the same row.
        if (notificationRepo.transition(notif.getId(), List.of(from), to, LocalDateTime.now()) == 0) {
            throw new InvalidStateTransitionException("notification", notif.getStatus(), to);
        }
        return toResponse(notificationRepo.findWithEvent(notif.getId()).orElseThrow());
    }

    private int moveAll(Long eventId, AppUser user, Predicate<EventScheduledNotification> which, String to,
                        String... from) {
        requireManagedEvent(eventId, user);
        return notificationRepo.findAllByEventId(eventId).stream()
                .filter(which)
                .mapToInt(n -> notificationRepo.transition(n.getId(), List.of(from), to, LocalDateTime.now()))
                .sum();
    }

    private static boolean canResume(EventScheduledNotification n) {
        boolean once = n.getRepeatMode() == null || "none".equalsIgnoreCase(n.getRepeatMode());
        return !once || (n.getScheduledAt() != null
                && n.getScheduledAt().isAfter(LocalDateTime.now(EventNotificationDispatcher.IST)));
    }

    @Transactional(readOnly = true)
    public NotificationStatsResponse getStats(Long eventId) {
        List<EventScheduledNotification> all = notificationRepo.findAllByEventId(eventId);
        long scheduled = 0, sent = 0, paused = 0, failed = 0, totalRecipients = 0;
        Map<String, Long> breakdown = new HashMap<>();
        breakdown.put("email", 0L);
        breakdown.put("sms", 0L);
        breakdown.put("whatsapp", 0L);
        breakdown.put("push", 0L);
        breakdown.put("inApp", 0L);

        for (EventScheduledNotification n : all) {
            String s = n.getStatus() != null ? n.getStatus().toLowerCase() : "scheduled";
            switch (s) {
                case "scheduled": scheduled++; break;
                case "sent": sent++; break;
                case "paused": paused++; break;
                case "failed": failed++; break;
            }
            totalRecipients += n.getRecipientsCount();

            if (n.getChannels() != null) {
                for (String ch : n.getChannels().split(",")) {
                    String trim = ch.trim();
                    if (!trim.isEmpty()) {
                        breakdown.put(trim, breakdown.getOrDefault(trim, 0L) + 1);
                    }
                }
            }
        }

        return NotificationStatsResponse.builder()
                .total(all.size())
                .scheduled(scheduled)
                .sent(sent)
                .paused(paused)
                .failed(failed)
                .totalRecipients(totalRecipients)
                .channelBreakdown(breakdown)
                .build();
    }

    private int countRecipients(EventCommunity event, boolean sendToAll, List<Long> ids) {
        Long communityId = event.getCommunity() != null ? event.getCommunity().getId() : null;
        int count = recipients.resolve(event.getId(), communityId, sendToAll, ids).size();
        if (!sendToAll && count == 0) {
            throw new InvalidInputException("Choose who to notify, or send to all registered attendees.");
        }
        return count;
    }

    /** Never falls back to "now": a time we cannot use must not turn into a message to every attendee. */
    private static LocalDateTime requireTime(String value, LocalDateTime now) {
        LocalDateTime time = parseDateTime(value);
        if (time == null) {
            throw new InvalidInputException("Choose a valid date and time.");
        }
        if (time.isBefore(now.minusMinutes(PAST_TOLERANCE_MINUTES))) {
            throw new InvalidInputException("That time has already passed.");
        }
        return time;
    }

    private static LocalDateTime parseDateTime(String dt) {
        if (dt == null || dt.isBlank()) return null;
        try {
            // Also accepts "2026-08-01T10:00" and, converted to India time, "2026-08-01T04:30:00Z".
            TemporalAccessor parsed = DateTimeFormatter.ISO_DATE_TIME
                    .parseBest(dt.trim(), ZonedDateTime::from, LocalDateTime::from);
            return parsed instanceof ZonedDateTime zoned
                    ? zoned.withZoneSameInstant(EventNotificationDispatcher.IST).toLocalDateTime()
                    : (LocalDateTime) parsed;
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String channelNames(List<String> channels) {
        String names = channels.stream().map(String::trim).collect(Collectors.joining(","));
        if (parseChannels(names).size() != new HashSet<>(channels).size() || channels.isEmpty()) {
            throw new InvalidInputException("Choose from email, sms, whatsapp, push and inApp.");
        }
        return names;
    }

    /** The channels in a stored list such as "email,inApp"; names it does not know are left out. */
    static List<NotificationChannel> parseChannels(String channels) {
        if (channels == null) return List.of();
        return Arrays.stream(channels.split(","))
                .map(name -> switch (name.trim().toLowerCase(Locale.ROOT)) {
                    case "email" -> NotificationChannel.EMAIL;
                    case "sms" -> NotificationChannel.SMS;
                    case "whatsapp" -> NotificationChannel.WHATSAPP;
                    case "push" -> NotificationChannel.PUSH;
                    case "inapp", "in_app" -> NotificationChannel.IN_APP;
                    default -> null;
                })
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private static String idsAsJson(List<Long> ids) {
        return ids == null || ids.isEmpty() ? null : ids.stream().filter(Objects::nonNull).distinct().toList().toString();
    }

    /** Reads back {@link #idsAsJson}. */
    static List<Long> parseIds(String json) {
        if (json == null) return List.of();
        return Arrays.stream(json.split("\\D+")).filter(id -> !id.isEmpty()).map(Long::valueOf).toList();
    }

    private ScheduledNotificationResponse toResponse(EventScheduledNotification n) {
        List<String> chList = n.getChannels() != null && !n.getChannels().isBlank()
                ? Arrays.asList(n.getChannels().split(","))
                : List.of("email");

        String typeLabel = "Reminder";
        if ("update".equalsIgnoreCase(n.getType())) typeLabel = "Event Update";
        else if ("custom".equalsIgnoreCase(n.getType())) typeLabel = "Custom Announcement";

        String repeatLabel = "One-time";
        if ("daily".equalsIgnoreCase(n.getRepeatMode())) repeatLabel = "Every day";
        else if ("weekly".equalsIgnoreCase(n.getRepeatMode())) repeatLabel = "Every week";
        else if ("custom".equalsIgnoreCase(n.getRepeatMode())) repeatLabel = "Every " + (n.getCustomRepeatDays() != null ? n.getCustomRepeatDays() : 2) + " days";

        String createdByName = "Admin";
        if (n.getCreatedBy() != null) {
            createdByName = n.getCreatedBy().getFullName() != null ? n.getCreatedBy().getFullName() : "Admin";
        }

        return ScheduledNotificationResponse.builder()
                .id(n.getId())
                .eventId(n.getEvent() != null ? n.getEvent().getId() : null)
                .eventTitle(n.getEvent() != null ? n.getEvent().getTitle() : "")
                .type(n.getType())
                .typeLabel(typeLabel)
                .channels(chList)
                .scheduledAt(n.getScheduledAt() != null ? n.getScheduledAt().toString() : "")
                .repeat(n.getRepeatMode())
                .repeatLabel(repeatLabel)
                .customRepeatDays(n.getCustomRepeatDays())
                .recipients(n.getRecipientsCount())
                .status(n.getStatus())
                .message(n.getCustomMessage())
                .sentAt(n.getSentAt() != null ? n.getSentAt().toString() : null)
                .createdAt(n.getCreatedAt() != null ? n.getCreatedAt().toString() : "")
                .createdBy(createdByName)
                .build();
    }
}
