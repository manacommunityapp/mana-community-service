package com.manacommunity.api.finance.schedule;

import com.manacommunity.api.model.BillingRun;
import com.manacommunity.api.service.IdempotentBillingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MaintenanceBillingScheduleServiceTest {

    private final MaintenanceBillingScheduleRepository schedules = mock(MaintenanceBillingScheduleRepository.class);
    private final IdempotentBillingService billing = mock(IdempotentBillingService.class);
    private final MaintenanceBillingScheduleService service = new MaintenanceBillingScheduleService(schedules, billing);

    @Test
    @DisplayName("a schedule saved after this month's day starts next month, then bills once")
    void startsNextMonthAndBillsOnce() {
        when(schedules.findByCommunityId(1L)).thenReturn(Optional.empty());
        when(schedules.save(any())).thenAnswer(call -> call.getArgument(0));
        MaintenanceBillingSchedule saved = service.save(1L, 2L, new MaintenanceBillingScheduleService.Settings(
                5, null, new BigDecimal("2000"), null, null, null, true, 15, false, null, true),
                LocalDate.of(2026, 12, 20));
        when(schedules.findByEnabledTrue()).thenReturn(List.of(saved));
        BillingRun run = mock(BillingRun.class);
        when(run.getStatus()).thenReturn("COMPLETED");
        when(billing.startOrResumeBillingRun(anyLong(), anyInt(), anyInt(), isNull(), any(), any())).thenReturn(run);

        service.run(LocalDate.of(2026, 12, 21));
        service.run(LocalDate.of(2027, 1, 4));
        service.run(LocalDate.of(2027, 1, 5));
        service.run(LocalDate.of(2027, 1, 6));

        verify(billing, times(1)).startOrResumeBillingRun(anyLong(), anyInt(), anyInt(), isNull(), any(), any());
        assertThat(saved.getLastBilledPeriod()).isEqualTo("2027-01");
    }
}
