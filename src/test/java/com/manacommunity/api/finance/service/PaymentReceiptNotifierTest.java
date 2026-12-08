package com.manacommunity.api.finance.service;

import com.manacommunity.api.email.EmailMessage;
import com.manacommunity.api.email.EmailService;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentReceiptNotifierTest {

    UnifiedNotificationService notifications = mock(UnifiedNotificationService.class);
    EmailService emails = mock(EmailService.class);
    ErpPdfGeneratorService pdfs = mock(ErpPdfGeneratorService.class);
    PaymentReceiptNotifier notifier = new PaymentReceiptNotifier(notifications);
    AppUser resident = mock(AppUser.class);
    Invoice invoice = new Invoice();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(notifier, "emails", emails);
        ReflectionTestUtils.setField(notifier, "pdfs", pdfs);
        when(resident.getId()).thenReturn(20L);
        when(resident.getFullName()).thenReturn("Asha <Rao>");
        when(resident.getFlatNo()).thenReturn("A-1");
        when(resident.getEmail()).thenReturn("asha@example.test");
        invoice.setId(7L);
        invoice.setInvoiceNumber("INV-7");
        invoice.setResident(resident);
        when(pdfs.generateReceiptPdf(anyString(), anyString(), any(), anyString(), anyString(), anyString(), any()))
                .thenReturn(new byte[]{1, 2, 3});
    }

    @Test
    void theResidentGetsTheReceiptAsAPdfAttachment() {
        notifier.received(invoice, new BigDecimal("400"), new BigDecimal("600"), new BigDecimal("400"), "UPI");
        ArgumentCaptor<EmailMessage> sent = ArgumentCaptor.forClass(EmailMessage.class);
        verify(emails).send(sent.capture());
        EmailMessage mail = sent.getValue();
        assertThat(mail.to()).isEqualTo("asha@example.test");
        assertThat(mail.subject()).contains("INV-7");
        assertThat(mail.htmlBody()).contains("400").contains("600 is still due").contains("Asha &lt;Rao&gt;");
        assertThat(mail.attachments()).hasSize(1);
        assertThat(mail.attachments().get(0).filename()).isEqualTo("receipt-7.pdf");
        assertThat(mail.attachments().get(0).content()).containsExactly(1, 2, 3);
        verify(pdfs).generateReceiptPdf(eq("RCP-7"), eq("INV-7"), any(), eq("Asha <Rao>"), eq("A-1"), eq("UPI"), eq(new BigDecimal("400")));
    }

    @Test
    void whenOnlyTheTotalIsKnownTheReceiptShowsWhatHasBeenPaidSoFar() {
        notifier.received(invoice, null, BigDecimal.ZERO, new BigDecimal("1000"), null);
        verify(pdfs).generateReceiptPdf(anyString(), anyString(), any(), anyString(), anyString(), eq("ONLINE"), eq(new BigDecimal("1000")));
    }

    @Test
    void noEmailAddressMeansNoEmailButTheInAppNoticeStillGoes_andFailuresAreHarmless() {
        when(resident.getEmail()).thenReturn(" ");
        notifier.received(invoice, new BigDecimal("400"), new BigDecimal("600"), new BigDecimal("400"), "UPI");
        verify(emails, never()).send(any());
        verify(notifications).orchestrate(any());

        when(resident.getEmail()).thenReturn("asha@example.test");
        org.mockito.Mockito.doThrow(new IllegalStateException("smtp down")).when(emails).send(any());
        notifier.received(invoice, new BigDecimal("400"), new BigDecimal("600"), new BigDecimal("400"), "UPI");
    }
}
