package com.manacommunity.api.payments;

import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.gateway.ManaPayGatewayService;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.PaymentLifecycleStateMachine;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.payments.config.service.PaymentConfigService;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import com.manacommunity.api.repository.CommunitySettingsRepository;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LedgerGatewaySettlementTest {

    PaymentOrderRepository repo = mock(PaymentOrderRepository.class);
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    UnifiedPaymentOrderService service = new UnifiedPaymentOrderService(
            repo, new PaymentLifecycleStateMachine(), events, mock(DomainEventPublisher.class),
            mock(PaymentConfigService.class), mock(ManaPayGatewayService.class), mock(CommunitySettingsRepository.class));

    PaymentOrder order(PaymentOrderStatus status) {
        return PaymentOrder.builder().id(3L).communityId(1L).payerUserId(10L).referenceId(7L)
                .referenceType(PaymentReferenceType.FOOD_ORDER).gateway(PaymentGateway.CASHFREE)
                .idempotencyKey("u10-k").amount(new BigDecimal("500.00")).refundedAmount(BigDecimal.ZERO)
                .currency("INR").gatewayOrderId("MANA-P3-1").status(status).build();
    }

    @BeforeEach
    void saves() {
        when(repo.save(any(PaymentOrder.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void bindingRecordsTheGatewayUsedAndMovesToPending() {
        PaymentOrder fresh = order(PaymentOrderStatus.INITIATED);
        fresh.setGatewayOrderId(null);
        when(repo.findById(3L)).thenReturn(Optional.of(fresh));
        PaymentOrder bound = service.bindGatewayOrder(3L, PaymentGateway.RAZORPAY, "order_rzp_1");
        assertThat(bound.getGateway()).isEqualTo(PaymentGateway.RAZORPAY);
        assertThat(bound.getGatewayOrderId()).isEqualTo("order_rzp_1");
        assertThat(bound.getStatus()).isEqualTo(PaymentOrderStatus.PENDING);
    }

    @Test
    void aConfirmedPaymentMarksTheLedgerOrderPaidOnceAndReportsTheCapture() {
        PaymentOrder pending = order(PaymentOrderStatus.PENDING);
        when(repo.findByGatewayAndGatewayOrderId(PaymentGateway.CASHFREE, "MANA-P3-1")).thenReturn(Optional.of(pending));
        when(repo.findByIdempotencyKey("u10-k")).thenReturn(Optional.of(pending));

        assertThat(service.settleFromGateway(PaymentGateway.CASHFREE, "MANA-P3-1", "cf_pay_9")).isTrue();
        assertThat(pending.getStatus()).isEqualTo(PaymentOrderStatus.SUCCESS);
        assertThat(pending.getGatewayPaymentId()).isEqualTo("cf_pay_9");
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue()).isInstanceOf(GatewayPaymentCapturedEvent.class);

        // the webhook and the app's own verify both arrive: the second changes nothing and reports nothing
        assertThat(service.settleFromGateway(PaymentGateway.CASHFREE, "MANA-P3-1", "cf_pay_9")).isTrue();
        verify(events).publishEvent(any(GatewayPaymentCapturedEvent.class));
    }

    @Test
    void aGatewayOrderWithNoLedgerOrderIsLeftToTheOldPath() {
        when(repo.findByGatewayAndGatewayOrderId(PaymentGateway.CASHFREE, "MANA-OLD")).thenReturn(Optional.empty());
        assertThat(service.settleFromGateway(PaymentGateway.CASHFREE, "MANA-OLD", "cf_pay_1")).isFalse();
        verify(events, never()).publishEvent(any(Object.class));
    }
}
