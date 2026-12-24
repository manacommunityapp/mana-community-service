package com.manacommunity.api.unit.service;

import com.manacommunity.api.market.bazaar.listener.MarketBazaarPaymentListener;
import com.manacommunity.api.market.bazaar.service.MarketBazaarService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.event.TransactionalEventListenerFactory;

import java.math.BigDecimal;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class MarketBazaarPaymentListenerTest {

    @Test
    @DisplayName("A stall payment confirmed with no transaction open still reaches the booking")
    void confirmedOutsideTransaction() {
        MarketBazaarService service = mock(MarketBazaarService.class);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(TransactionalEventListenerFactory.class);
            context.registerBean(MarketBazaarPaymentListener.class, () -> new MarketBazaarPaymentListener(service));
            context.refresh();

            context.publishEvent(new MarketBazaarPaymentListener.CashfreePaymentSucceededEvent(
                    "MARKET_STALL_BOOKING", 30L, 10L, new BigDecimal("1500")));
        }
        verify(service).confirmPaidBooking(30L, 10L, new BigDecimal("1500"));
    }
}
