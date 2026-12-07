package com.manacommunity.api.email;

import lombok.Builder;

/**
 * A single, fully-rendered HTML email ready to be dispatched.
 *
 * @param to        recipient address
 * @param toName    recipient display name (may be null)
 * @param subject   email subject line
 * @param htmlBody  rendered HTML body
 * @param from      sender address override (may be null)
 * @param fromName  sender display name override (may be null)
 * @param attachments files to send with it (may be empty)
 */
@Builder
public record EmailMessage(String to, String toName, String subject, String htmlBody, String from, String fromName,
                           java.util.List<Attachment> attachments) {

    /** A file sent with the email. */
    public record Attachment(String filename, String contentType, byte[] content) {
    }

    public EmailMessage {
        attachments = attachments == null ? java.util.List.of() : java.util.List.copyOf(attachments);
    }

    public EmailMessage(String to, String toName, String subject, String htmlBody, String from, String fromName) {
        this(to, toName, subject, htmlBody, from, fromName, null);
    }

    public EmailMessage(String to, String toName, String subject, String htmlBody) {
        this(to, toName, subject, htmlBody, null, null, null);
    }
}
