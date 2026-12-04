package com.manacommunity.api.education.service;

/** Post-commit domain event to dispatch external parent notifications asynchronously. */
public record EducationNotificationDeliveryEvent(
        Long notificationId,
        long institutionId,
        long communityId,
        long studentId,
        long recipientUserId,
        String title,
        String body,
        String referenceType,
        Long referenceId
) {}
