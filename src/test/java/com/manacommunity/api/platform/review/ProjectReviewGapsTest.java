package com.manacommunity.api.platform.review;

import com.manacommunity.api.calendar.entity.CalendarReminder;
import com.manacommunity.api.calendar.repository.CalendarReminderRepository;
import com.manacommunity.api.calendar.service.CalendarReminderScheduler;
import com.manacommunity.api.controller.SmsTemplateAdminController;
import com.manacommunity.api.model.JewelleryPhotoJob;
import com.manacommunity.api.model.JewelleryProduct;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.helpdesk.engine.HelpdeskSlaEngine;
import com.manacommunity.api.helpdesk.entity.Ticket;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationResult;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.notification.orchestrator.engine.NotificationRecipientResolver;
import com.manacommunity.api.notification.orchestrator.engine.NotificationRule;
import com.manacommunity.api.notification.orchestrator.event.DomainEvent;
import com.manacommunity.api.repository.JewelleryPhotoJobRepository;
import com.manacommunity.api.repository.JewelleryProductAssetRepository;
import com.manacommunity.api.service.impl.JewelleryPhotoWorker;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("29 Dec 2026 project review gap remediation tests")
class ProjectReviewGapsTest {

    @Test
    @DisplayName("#07 NotificationRecipientResolver resolves active users for FLAT inside event society and rejects missing communityId")
    void flatTarget_resolvesActiveUsersScopedToSociety() {
        AppUserRepository userRepo = mock(AppUserRepository.class);
        NotificationRecipientResolver resolver = new NotificationRecipientResolver(userRepo);

        AppUser active = new AppUser();
        active.setId(11L);
        active.setIsActive(true);
        AppUser inactive = new AppUser();
        inactive.setId(12L);
        inactive.setIsActive(false);

        when(userRepo.findByCommunityIdAndFlatNoQuery(5L, "A-402")).thenReturn(List.of(active, inactive));

        DomainEvent event = DomainEvent.builder().communityId(5L).targetType("FLAT").targetId("A-402").build();
        NotificationRule rule = mock(NotificationRule.class);
        assertEquals(List.of(11L), resolver.resolveRecipients(event, rule));

        DomainEvent noSociety = DomainEvent.builder().communityId(null).targetType("FLAT").targetId("A-402").build();
        assertThrows(InvalidInputException.class, () -> resolver.resolveRecipients(noSociety, rule));
    }

    @Test
    @DisplayName("#08 CalendarReminderScheduler leaves sent=false when dispatcher missing or unaccepted, marks sent=true only when accepted")
    void calendarReminder_marksSentOnlyWhenDispatched() {
        CalendarReminderRepository repo = mock(CalendarReminderRepository.class);
        CalendarReminder reminder = new CalendarReminder();
        reminder.setId(1L);
        reminder.setUserId(99L);
        reminder.setEventSource("MEETING");
        reminder.setSourceId("42");
        reminder.setRemindMinutesBefore(15);
        reminder.setRemindAt(Instant.now().minusSeconds(30));
        reminder.setSent(false);
        when(repo.findByRemindAtBeforeAndSentFalse(any())).thenReturn(List.of(reminder));

        CalendarReminderScheduler scheduler = new CalendarReminderScheduler(repo);
        scheduler.processReminders();
        assertFalse(reminder.isSent());
        verify(repo, never()).save(any());

        UnifiedNotificationService notifier = mock(UnifiedNotificationService.class);
        ReflectionTestUtils.setField(scheduler, "unifiedNotificationService", notifier);
        when(notifier.orchestrate(any())).thenReturn(UnifiedNotificationResult.builder().overallAccepted(true).build());
        scheduler.processReminders();
        assertTrue(reminder.isSent());
        verify(repo).save(reminder);
    }

    @Test
    @DisplayName("#08 SmsTemplateAdminController mutations require SUPER_ADMIN, COMMUNITY_ADMIN, or Manage Admin")
    void smsTemplateMutations_requireWritePermission() {
        for (Method method : SmsTemplateAdminController.class.getDeclaredMethods()) {
            if (List.of("create", "update", "approve", "activate", "deactivate", "delete").contains(method.getName())) {
                PreAuthorize auth = method.getAnnotation(PreAuthorize.class);
                assertNotNull(auth, "Missing @PreAuthorize on mutation method: " + method.getName());
                assertTrue(auth.value().contains("Manage Admin") || auth.value().contains("SUPER_ADMIN"),
                        "Expected write authority guard on " + method.getName() + ", got: " + auth.value());
            }
        }
    }

    @Test
    @DisplayName("#11 HelpdeskSlaEngine first-response helper matches 30m / 1h / 4h / 24h minute precision")
    void helpdeskSlaEngine_firstResponseMinutes() {
        HelpdeskSlaEngine engine = new HelpdeskSlaEngine();
        LocalDateTime base = LocalDateTime.of(2026, 12, 29, 10, 0);
        assertEquals(base.plusMinutes(30), engine.calculateFirstResponseDueDate(base, Ticket.TicketPriority.CRITICAL));
        assertEquals(base.plusMinutes(60), engine.calculateFirstResponseDueDate(base, Ticket.TicketPriority.HIGH));
        assertEquals(base.plusMinutes(240), engine.calculateFirstResponseDueDate(base, Ticket.TicketPriority.MEDIUM));
        assertEquals(base.plusMinutes(1440), engine.calculateFirstResponseDueDate(base, Ticket.TicketPriority.LOW));
        assertEquals(base.plusHours(2), engine.calculateSlaDueDate(base, Ticket.TicketPriority.CRITICAL, null));
    }

    @Test
    @DisplayName("#38 JewelleryPhotoWorker marks unrendered jobs UNAVAILABLE instead of fake COMPLETED")
    void jewelleryPhotoWorker_reportsUnavailableWithoutRenderer() {
        JewelleryPhotoJobRepository jobRepo = mock(JewelleryPhotoJobRepository.class);
        JewelleryProductAssetRepository assetRepo = mock(JewelleryProductAssetRepository.class);
        JewelleryPhotoWorker worker = new JewelleryPhotoWorker(jobRepo, assetRepo);

        JewelleryPhotoJob job = new JewelleryPhotoJob();
        job.setId(7L);
        job.setSourceObjectKey("uploads/user-selfie.jpg");
        job.setProduct(new JewelleryProduct());
        when(assetRepo.findByProductAndAssetTypeAndApprovalStatus(any(), any(), any())).thenReturn(List.of());

        worker.handleJob(job);
        assertEquals("UNAVAILABLE", job.getStatus());
        assertEquals("COMPOSITE_RENDERER_NOT_CONFIGURED", job.getErrorCode());
        assertNull(job.getOutputObjectKey());
    }
}
