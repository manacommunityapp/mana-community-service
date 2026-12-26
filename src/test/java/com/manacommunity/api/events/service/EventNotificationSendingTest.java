package com.manacommunity.api.events.service;

import com.manacommunity.api.email.EmailProperties;
import com.manacommunity.api.events.dto.ScheduleNotificationRequest;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventScheduledNotification;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.events.repository.EventScheduledNotificationRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.InvalidStateTransitionException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationResult;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationChannel;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** An event notification says "sent" only after it was sent, to the right people, at about the right time. */
class EventNotificationSendingTest {

    private final EventScheduledNotificationRepository repo = mock(EventScheduledNotificationRepository.class);
    private final EventCommunityRepository eventRepo = mock(EventCommunityRepository.class);
    private final EventNotificationRecipients recipients = mock(EventNotificationRecipients.class);
    private final UnifiedNotificationService orchestrator = mock(UnifiedNotificationService.class);
    private final NotificationManagementService inbox = mock(NotificationManagementService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final EmailProperties email = new EmailProperties();

    private final EventScheduledNotificationService service =
            new EventScheduledNotificationService(repo, eventRepo, recipients, events);
    private final EventNotificationDispatcher dispatcher =
            new EventNotificationDispatcher(repo, recipients, orchestrator, inbox, email, Runnable::run);

    private final LocalDateTime now = LocalDateTime.now(EventNotificationDispatcher.IST);
    private final Community society = new Community();
    private EventCommunity event;
    private AppUser admin;

    @BeforeEach
    void setUp() {
        society.setId(1L);
        event = EventCommunity.builder().id(7L).title("Diwali Mela").startDate(LocalDate.now().plusDays(10))
                .community(society).build();
        admin = AppUser.builder().id(5L).role("COMMUNITY_ADMIN").community(society).build();
        email.setEnabled(true);
        when(eventRepo.findByIdAndCommunity_Id(7L, 1L)).thenReturn(Optional.of(event));
        when(repo.save(any())).thenAnswer(call -> call.getArgument(0));
        when(repo.transition(any(), any(), any(), any())).thenReturn(1);
        when(recipients.resolve(any(), any(), anyBoolean(), any())).thenReturn(List.of(11L, 12L));
        when(orchestrator.orchestrate(any())).thenReturn(accepted(true));
    }

    // ── Asking for one ──

    @Test
    void sendNowIsQueuedForSendingAndNotYetSent() {
        var response = service.schedule(7L, request().sendNow(true).build(), admin);

        assertThat(response.getStatus()).isEqualTo("scheduled");
        assertThat(response.getSentAt()).isNull();
        assertThat(response.getRecipients()).isEqualTo(2);
        verify(events).publishEvent(any(EventNotificationDispatcher.DueNow.class));
    }

    @Test
    void aFutureOneWaitsForItsTime() {
        service.schedule(7L, request().scheduledAt(now.plusDays(1).toString()).build(), admin);
        verifyNoInteractions(events);
    }

    @Test
    void aMissingUnreadableOrPastTimeIsRefusedInsteadOfSentStraightAway() {
        for (String time : new String[] {null, "", "tomorrow", now.minusHours(3).toString()}) {
            assertThatThrownBy(() -> service.schedule(7L, request().scheduledAt(time).build(), admin))
                    .isInstanceOf(InvalidInputException.class);
        }
        verify(repo, never()).save(any());
    }

    @Test
    void anotherSocietysEventIsNotFound() {
        assertThatThrownBy(() -> service.schedule(8L, request().sendNow(true).build(), admin))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.resend(8L, 1L, admin)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.cancelAll(8L, admin)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void choosingPeopleButNamingNobodyIsRefused() {
        when(recipients.resolve(any(), any(), eq(false), any())).thenReturn(List.of());
        assertThatThrownBy(() -> service.schedule(7L, request().sendNow(true).sendToAll(false).build(), admin))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void anUnknownChannelIsRefused() {
        assertThatThrownBy(() -> service.schedule(7L,
                request().sendNow(true).channels(List.of("email", "fax")).build(), admin))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void chosenPeopleAreRemembered() {
        service.schedule(7L, request().sendNow(true).sendToAll(false).recipientIds(List.of(11L, 12L)).build(), admin);
        ArgumentCaptor<EventScheduledNotification> saved = ArgumentCaptor.forClass(EventScheduledNotification.class);
        verify(repo).save(saved.capture());
        assertThat(EventScheduledNotificationService.parseIds(saved.getValue().getRecipientIdsJson()))
                .containsExactly(11L, 12L);
    }

    @Test
    void resendQueuesItAgainButNotWhileItIsStillWaiting() {
        EventScheduledNotification sent = notification().status("sent").build();
        when(repo.findById(1L)).thenReturn(Optional.of(sent));

        assertThat(service.resend(7L, 1L, admin).getStatus()).isEqualTo("scheduled");
        verify(events).publishEvent(new EventNotificationDispatcher.DueNow(1L));
        assertThatThrownBy(() -> service.resend(7L, 1L, admin)).isInstanceOf(InvalidStateTransitionException.class);
    }

    // ── Sending it ──

    @Test
    void itIsMarkedSentWithTheNumberActuallyReached() {
        when(orchestrator.orchestrate(any())).thenReturn(accepted(true), accepted(false));
        dispatch(notification().build());
        verifyFinished("sent", 1);
    }

    @Test
    void itFailsWhenNobodyIsRegisteredOrNothingGetsThrough() {
        when(orchestrator.orchestrate(any())).thenThrow(new IllegalStateException("provider down"));
        dispatch(notification().build());
        when(recipients.resolve(any(), any(), anyBoolean(), any())).thenReturn(List.of());
        dispatch(notification().build());
        verify(repo, times(2)).finish(eq(1L), eq("failed"), any(), any(), eq(0), any());
    }

    @Test
    void emailThatTheServerWouldDropIsNotCountedAsSent() {
        email.setOtpOnlyMode(true);
        dispatch(notification().build());
        verifyFinished("failed", 0);
        verifyNoInteractions(orchestrator);
    }

    @Test
    void oneAlreadyTakenByAnotherServerIsLeftAlone() {
        when(repo.transition(any(), any(), any(), any())).thenReturn(0);
        dispatch(notification().build());
        verifyNoInteractions(orchestrator);
    }

    @Test
    void anOldBacklogIsNotSent() {
        dispatch(notification().scheduledAt(now.minusDays(30)).build());
        verifyFinished("failed", 0);
        verifyNoInteractions(orchestrator);
    }

    @Test
    void aRepeatingOneIsScheduledAgainUntilTheEventIsOver() {
        LocalDateTime due = now.minusMinutes(1);
        dispatch(notification().scheduledAt(due).repeatMode("daily").build());
        verify(repo).finish(eq(1L), eq("scheduled"), eq(due.plusDays(1)), any(), eq(2), any());

        event.setStartDate(due.toLocalDate());
        dispatch(notification().scheduledAt(due).repeatMode("daily").build());
        verifyFinished("sent", 2);
    }

    @Test
    void aCancelledEventsReminderIsDroppedButAnUpdateStillGoesOut() {
        event.setStatus(EventCommunity.EventStatus.CANCELLED);
        dispatch(notification().build());
        verifyNoInteractions(orchestrator);
        verify(repo).finish(eq(1L), eq("cancelled"), any(), any(), anyInt(), any());

        dispatch(notification().type("update").build());
        verifyFinished("sent", 2);
    }

    @Test
    void theInboxGetsACopyAndTheEmailIsEscapedWithItsOwnSubject() {
        when(recipients.resolve(any(), any(), anyBoolean(), any())).thenReturn(List.of(11L));
        dispatch(notification().type("custom").channels("email,inApp")
                .customMessage("Subject: Stage change\n\nHall <B>\nSee you").build());

        ArgumentCaptor<UnifiedNotificationRequest> sent = ArgumentCaptor.forClass(UnifiedNotificationRequest.class);
        verify(orchestrator, times(2)).orchestrate(sent.capture());
        UnifiedNotificationRequest mail = sent.getAllValues().get(0);
        assertThat(mail.getExplicitChannels()).containsExactly(NotificationChannel.EMAIL);
        assertThat(mail.getTitle()).isEqualTo("Stage change");
        assertThat(mail.getBody()).isEqualTo("Hall &lt;B&gt;<br>See you");
        verify(inbox).createNotification(eq(11L), any(), any(), eq("Stage change"), eq("Hall <B>\nSee you"),
                any(), any(), any(), any(), any(), eq(1L));
    }

    private void dispatch(EventScheduledNotification n) {
        when(repo.findWithEvent(1L)).thenReturn(Optional.of(n));
        dispatcher.dispatch(1L);
    }

    private void verifyFinished(String status, int reached) {
        verify(repo).finish(eq(1L), eq(status), any(), any(), eq(reached), any());
    }

    private EventScheduledNotification.EventScheduledNotificationBuilder notification() {
        return EventScheduledNotification.builder().id(1L).event(event).channels("email")
                .scheduledAt(now.minusMinutes(1));
    }

    private static ScheduleNotificationRequest.ScheduleNotificationRequestBuilder request() {
        return ScheduleNotificationRequest.builder().type("reminder").channels(List.of("email")).sendToAll(true);
    }

    private static UnifiedNotificationResult accepted(boolean accepted) {
        return UnifiedNotificationResult.builder().overallAccepted(accepted).build();
    }
}
