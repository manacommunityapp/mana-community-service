package com.manacommunity.api.unit.service;

import com.manacommunity.api.commerce.core.service.CommerceCoreServiceImpl;
import com.manacommunity.api.fulfillment.service.FulfillmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Order tracking timeline is written after the order commits")
class OrderTimelineTest {

    private final FulfillmentService fulfillment = mock(FulfillmentService.class);

    private void record(String type) throws Exception {
        Method m = CommerceCoreServiceImpl.class.getDeclaredMethod("recordAfterCommit", FulfillmentService.class, String.class,
                Long.class, String.class, Long.class, String.class, String.class);
        m.setAccessible(true);
        m.invoke(null, fulfillment, "CO-1", 5L, type, 9L, "SELLER", null);
    }

    @AfterEach
    void clear() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    @DisplayName("Inside a transaction nothing is written until it commits")
    void afterCommit() throws Exception {
        TransactionSynchronizationManager.initSynchronization();
        record("PREPARING");
        verify(fulfillment, never()).recordEvent(any(), any(), any(), any(), any(), any(), any());
        for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) s.afterCommit();
        verify(fulfillment).recordEvent("CO-1", "COMMERCE", 5L, "PREPARING", 9L, "SELLER", null);
    }

    @Test
    @DisplayName("A failure to write the timeline never reaches the order")
    void failureSwallowed() {
        when(fulfillment.recordEvent(any(), any(), any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("db down"));
        assertThatCode(() -> record("DELIVERED")).doesNotThrowAnyException();
    }
}
