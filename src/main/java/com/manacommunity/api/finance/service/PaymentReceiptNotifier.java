package com.manacommunity.api.finance.service;

import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.user.model.AppUser;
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

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @Lazy
    private com.manacommunity.api.email.EmailService emails;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ErpPdfGeneratorService pdfs;

    public PaymentReceiptNotifier(@Lazy UnifiedNotificationService notifications) {
        this.notifications = notifications;
    }

    /** As above, and emails the resident a receipt PDF for this payment. */
    public void received(Invoice invoice, BigDecimal received, BigDecimal balance, BigDecimal totalPaid, String mode) {
        received(invoice, received, balance);
        emailReceipt(invoice, received != null ? received : totalPaid, balance, mode);
    }

    private void emailReceipt(Invoice invoice, BigDecimal amount, BigDecimal balance, String mode) {
        AppUser resident = invoice.getResident();
        if (emails == null || pdfs == null || resident == null || resident.getEmail() == null || resident.getEmail().isBlank()
                || amount == null || amount.signum() <= 0) {
            return;
        }
        try {
            String number = invoice.getInvoiceNumber() != null ? invoice.getInvoiceNumber() : "#" + invoice.getId();
            byte[] pdf = pdfs.generateReceiptPdf("RCP-" + invoice.getId(), invoice.getInvoiceNumber(), java.time.LocalDateTime.now(),
                    resident.getFullName(), resident.getFlatNo(), mode == null ? "ONLINE" : mode, amount);
            String body = "<p>Hello " + escape(resident.getFullName()) + ",</p><p>We received <b>&#8377;" + amount.stripTrailingZeros().toPlainString()
                    + "</b> against invoice " + escape(number) + ". "
                    + (balance.signum() <= 0 ? "The invoice is now fully paid." : "&#8377;" + balance.stripTrailingZeros().toPlainString() + " is still due.")
                    + "</p><p>Your receipt is attached.</p>";
            emails.send(new com.manacommunity.api.email.EmailMessage(resident.getEmail(), resident.getFullName(),
                    "Payment receipt for invoice " + number, body, null, null,
                    java.util.List.of(new com.manacommunity.api.email.EmailMessage.Attachment("receipt-" + invoice.getId() + ".pdf", "application/pdf", pdf))));
        } catch (RuntimeException e) {
            log.debug("Receipt email for invoice {} skipped: {}", invoice.getId(), e.getMessage());
        }
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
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
