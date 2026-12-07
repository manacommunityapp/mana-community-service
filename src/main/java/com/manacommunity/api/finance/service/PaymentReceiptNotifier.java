package com.manacommunity.api.finance.service;

import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** Tells a resident the moment a payment against their invoice is booked, so they never have to ask for a receipt. */
@Slf4j
@Component
public class PaymentReceiptNotifier {

    private final UnifiedNotificationService notifications;

    public PaymentReceiptNotifier(@Lazy UnifiedNotificationService notifications) {
        this.notifications = notifications;
    }

    /**
     * @param received what this payment was, or null when only the new total is known
     * @param balance  what the invoice still owes after it
     */
    public void received(Invoice invoice, BigDecimal received, BigDecimal balance) {
        if (invoice.getResident() == null) {
            return;
        }
        boolean settled = balance.signum() <= 0;
        String number = invoice.getInvoiceNumber() != null ? invoice.getInvoiceNumber() : "#" + invoice.getId();
        String body = (received != null ? "We received ₹" + received.stripTrailingZeros().toPlainString() + " against invoice " + number + ". "
                : "A payment was received against invoice " + number + ". ")
                + (settled ? "It is fully paid. Your receipt is ready to download."
                : "₹" + balance.stripTrailingZeros().toPlainString() + " is still due.");
        try {
            notifications.orchestrate(UnifiedNotificationRequest.builder()
                    .recipientUserId(invoice.getResident().getId())
                    .title(settled ? "Payment received: invoice paid" : "Payment received")
                    .body(body)
                    .category(NotificationCategory.FINANCIAL_BILLING)
                    .build());
        } catch (RuntimeException e) {
            // the payment is already booked; a notice that cannot be sent must never undo it
            log.debug("Receipt notice for invoice {} skipped: {}", invoice.getId(), e.getMessage());
        }
    }
}
