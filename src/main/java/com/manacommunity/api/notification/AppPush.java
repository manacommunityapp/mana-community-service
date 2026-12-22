package com.manacommunity.api.notification;

import com.manacommunity.api.service.ExpoPushService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;
import java.util.Set;

/**
 * Sends a push notification to one person, on the app that can open it, once the change that
 * caused it is saved. Nothing is sent if the change is rolled back.
 */
@Component
@RequiredArgsConstructor
public class AppPush {

    /** The apps a token can belong to, as the mobile apps name themselves. */
    public static final Set<String> APPS = Set.of("community", "gate", "partner", "field", "sports", "education", "healthpro", "manage", "workforce");

    public record Message(Long userId, String app, String title, String body, Map<String, Object> data) {}

    private final ApplicationEventPublisher events;

    public void send(Long userId, String app, String title, String body, Map<String, Object> data) {
        if (userId != null) {
            events.publishEvent(new Message(userId, app, title, body, data));
        }
    }

    @Component
    @RequiredArgsConstructor
    static class Sender {
        private final ExpoPushService push;

        @Async
        @TransactionalEventListener(fallbackExecution = true)
        public void on(Message message) {
            push.sendToUserInApp(message.userId(), message.app(), message.title(), message.body(), message.data(), "default");
        }
    }
}
