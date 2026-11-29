package com.manacommunity.api.notification.adapter;
import com.manacommunity.api.notification.entity.NotificationOutbox;
public interface ChannelAdapter {
    String send(NotificationOutbox outbox, String title, String body);
}
