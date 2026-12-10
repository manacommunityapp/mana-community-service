package com.manacommunity.api.notification.orchestrator;

public class NotificationEnums {
    public enum NotificationChannel {
        IN_APP,
        PUSH,
        EMAIL,
        SMS,
        WHATSAPP
    }

    public enum NotificationCategory {
        EMERGENCY_SOS,
        GATE_ACCESS,
        FINANCIAL_BILLING,
        HELPDESK_TICKET,
        COMMUNITY_NOTICE,
        AMENITY_BOOKING,
        CHAT_MESSAGE,
        GENERAL
    }

    public enum NotificationPriority {
        CRITICAL,
        HIGH,
        NORMAL,
        LOW
    }

    public enum DeliveryStrategy {
        ALL_CHANNELS,
        PREFERENCE_BASED,
        FALLBACK_CASCADE
    }

    public enum DeliveryStatus {
        /** Provider accepted the API request (message ID issued), awaiting delivery receipt webhook. */
        ACCEPTED,
        /** Confirmed delivered to the recipient device / endpoint by provider callback. */
        DELIVERED,
        /** Confirmed read/opened by recipient (e.g. Meta WhatsApp read receipt). */
        READ,
        SUPPRESSED_QUIET_HOURS,
        FAILED,
        OPTED_OUT,
        FALLBACK_TRIGGERED,
        /** Buffered locally / on async queue (not yet confirmed delivered). */
        QUEUED
    }
}
