package com.manacommunity.api.notification.orchestrator;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationResult;
import com.manacommunity.api.notification.orchestrator.engine.NotificationPriorityResolver;
import com.manacommunity.api.notification.orchestrator.engine.NotificationRecipientResolver;
import com.manacommunity.api.notification.orchestrator.engine.NotificationRuleEngine;
import com.manacommunity.api.notification.orchestrator.event.DomainEvent;
import com.manacommunity.api.notification.orchestrator.event.DomainEventType;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Who a community alert goes to, and which society an admin may alert. */
class CommunityAlertScopeTest {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final NotificationRuleEngine rules = new NotificationRuleEngine();
    private final NotificationRecipientResolver resolver = new NotificationRecipientResolver(users);
    private final UnifiedNotificationService service = mock(UnifiedNotificationService.class);
    private final LoggedInUserService loggedIn = mock(LoggedInUserService.class);
    private final UnifiedNotificationController controller =
            new UnifiedNotificationController(service, loggedIn, users);

    @BeforeEach
    void members() {
        when(users.findActiveMemberIds(1L)).thenReturn(List.of(11L, 12L));
        when(users.findActiveMemberIds(2L)).thenReturn(List.of(21L));
    }

    @Test
    void anEmergencyWithNoStatedTargetGoesToTheWholeSociety() {
        assertThat(resolve(broadcast(1L))).containsExactly(11L, 12L);
    }

    @Test
    void aBroadcastWithoutASocietyIsRefusedRatherThanSentToEveryoneOrNobody() {
        assertThatThrownBy(() -> resolve(broadcast(null))).isInstanceOf(InvalidInputException.class);
        verify(users, never()).findAll();
    }

    @Test
    void oneResidentsFailureDoesNotStopTheAlertForTheOthers() {
        UnifiedNotificationServiceImpl impl = new UnifiedNotificationServiceImpl(users, null, null, null, rules,
                resolver, new NotificationPriorityResolver(), null, null, null, null, null, null) {
            @Override
            public UnifiedNotificationResult orchestrate(UnifiedNotificationRequest request) {
                if (request.getRecipientUserId() == 11L) {
                    throw new IllegalStateException("SMS provider down");
                }
                return UnifiedNotificationResult.builder().recipientUserId(12L).overallAccepted(true).build();
            }
        };

        assertThat(impl.handleDomainEvent(broadcast(1L)))
                .extracting(UnifiedNotificationResult::isOverallAccepted).containsExactly(false, true);
    }

    @Test
    void anAdminsAlertAlwaysGoesToTheirOwnSociety() {
        signedInAs("COMMUNITY_ADMIN");
        DomainEvent event = broadcast(2L);
        controller.handleDomainEvent(event, null);
        assertThat(event.getCommunityId()).isEqualTo(1L);
    }

    @Test
    void anAdminCannotMessageSomeoneInAnotherSociety() {
        signedInAs("COMMUNITY_ADMIN");
        DomainEvent byId = DomainEvent.builder().eventType(DomainEventType.BILL_GENERATED).targetId("21").build();
        DomainEvent direct = DomainEvent.builder().eventType(DomainEventType.BILL_GENERATED)
                .directRecipientUserId(21L).build();
        UnifiedNotificationRequest request = UnifiedNotificationRequest.builder().recipientUserId(21L).build();

        assertThatThrownBy(() -> controller.handleDomainEvent(byId, null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.handleDomainEvent(direct, null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.dispatch(request, null)).isInstanceOf(AccessDeniedException.class);
        verify(service, never()).handleDomainEvent(any());
        verify(service, never()).orchestrate(any());
    }

    @Test
    void aSuperAdminMayChooseTheSociety() {
        signedInAs("SUPER_ADMIN");
        DomainEvent event = broadcast(2L);
        controller.handleDomainEvent(event, null);
        assertThat(event.getCommunityId()).isEqualTo(2L);
        verify(service).handleDomainEvent(event);
    }

    private List<Long> resolve(DomainEvent event) {
        return resolver.resolveRecipients(event, rules.findRule(event.getEventType()).orElseThrow());
    }

    private static DomainEvent broadcast(Long communityId) {
        return DomainEvent.builder().eventType(DomainEventType.EMERGENCY_BROADCAST).communityId(communityId)
                .payload(Map.of()).build();
    }

    private void signedInAs(String role) {
        Community own = new Community();
        own.setId(1L);
        when(loggedIn.resolve(any())).thenReturn(AppUser.builder().id(11L).role(role).community(own).build());
    }
}
