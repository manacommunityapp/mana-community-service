package com.manacommunity.api.payments.service;

import com.manacommunity.api.notification.resident.ResidentNotifier;
import com.manacommunity.api.payments.entity.BillReminder;
import com.manacommunity.api.payments.repository.BillReminderRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BillReminderDeliveryTest {

    @Mock BillReminderRepository repo;
    @Mock ResidentNotifier notifier;
    @InjectMocks BillReminderService service;

    private BillReminder reminder(int dueInDays) {
        BillReminder r = new BillReminder();
        r.setUserId(9L);
        r.setCommunityId(1L);
        r.setBillerName("BESCOM");
        r.setBillType("Electricity");
        r.setDueDate(LocalDate.now().plusDays(dueInDays));
        r.setReminderDays(3);
        when(repo.findByPaidFalseAndReminderSentFalseAndDueDateLessThanEqual(any())).thenReturn(List.of(r));
        return r;
    }

    @Test
    @DisplayName("a delivered reminder is marked sent")
    void marksSentAfterDelivery() {
        BillReminder r = reminder(2);
        when(notifier.notify(any())).thenReturn(true);

        service.sendDueReminders();

        assertThat(r.getReminderSent()).isTrue();
        verify(repo).save(r);
    }

    @Test
    @DisplayName("an undelivered reminder stays pending for the next run")
    void keepsPendingWhenDeliveryFails() {
        BillReminder r = reminder(2);
        when(notifier.notify(any())).thenReturn(false);

        service.sendDueReminders();

        assertThat(r.getReminderSent()).isFalse();
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("a reminder outside its lead time is left alone")
    void respectsLeadTime() {
        reminder(20);

        service.sendDueReminders();

        verifyNoInteractions(notifier);
    }
}
