package com.manacommunity.api.payments.service;

import com.manacommunity.api.payments.config.service.PaymentConfigService;
import com.manacommunity.api.payments.dto.CreatePaymentOrderRequest;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.gateway.ManaPayGatewayService;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import com.manacommunity.api.repository.CommunitySettingsRepository;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AbandonedPaymentExpiryTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-10T02:30:00Z");

    private final PaymentOrderRepository repo = mock(PaymentOrderRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final UnifiedPaymentOrderService payments = new UnifiedPaymentOrderService(
            repo, new PaymentLifecycleStateMachine(), events, mock(DomainEventPublisher.class),
            mock(PaymentConfigService.class), mock(ManaPayGatewayService.class), mock(CommunitySettingsRepository.class));
    private final AbandonedPaymentExpiry expiry = new AbandonedPaymentExpiry(repo, payments);

    @BeforeEach
    void saves() {
        when(repo.save(any(PaymentOrder.class))).thenAnswer(i -> i.getArgument(0));
    }

    private PaymentOrder order(PaymentOrderStatus status) {
        PaymentOrder order = PaymentOrder.builder().id(3L).communityId(1L).payerUserId(10L).referenceId(7L)
                .referenceType(PaymentReferenceType.FOOD_ORDER).gateway(PaymentGateway.CASHFREE)
                .idempotencyKey("u10-k").amount(new BigDecimal("500.00")).refundedAmount(BigDecimal.ZERO)
                .currency("INR").gatewayOrderId("MANA-P3-1").status(status).build();
        when(repo.findByIdempotencyKey("u10-k")).thenReturn(Optional.of(order));
        when(repo.findByGatewayAndGatewayOrderId(PaymentGateway.CASHFREE, "MANA-P3-1")).thenReturn(Optional.of(order));
        return order;
    }

    @Test
    void anOrderLeftForAWeekExpires() {
        PaymentOrder abandoned = order(PaymentOrderStatus.PENDING);
        when(repo.findAbandoned(eq(NOW.minusDays(7)), any(Pageable.class))).thenReturn(List.of(abandoned));

        assertThat(expiry.expire(NOW)).isEqualTo(1);
        assertThat(abandoned.getStatus()).isEqualTo(PaymentOrderStatus.EXPIRED);
    }

    @Test
    void zeroDaysSwitchesExpiryOff() {
        ReflectionTestUtils.setField(expiry, "days", 0L);

        assertThat(expiry.expire(NOW)).isZero();
        verifyNoInteractions(repo);
    }

    @Test
    void moneyThatArrivesLateIsStillBooked() {
        PaymentOrder expired = order(PaymentOrderStatus.EXPIRED);

        assertThat(payments.settleFromGateway(PaymentGateway.CASHFREE, "MANA-P3-1", "cf_pay_9")).isTrue();

        assertThat(expired.getStatus()).isEqualTo(PaymentOrderStatus.SUCCESS);
        verify(events).publishEvent(any(GatewayPaymentCapturedEvent.class));
    }

    @Test
    void aPayerWhoTriesAgainGetsAFreshOrder() {
        order(PaymentOrderStatus.EXPIRED);
        CreatePaymentOrderRequest again = CreatePaymentOrderRequest.builder()
                .communityId(1L).idempotencyKey("u10-k").gateway(PaymentGateway.CASHFREE)
                .referenceType(PaymentReferenceType.FOOD_ORDER).referenceId(7L).payerUserId(10L)
                .amount(new BigDecimal("500.00")).build();

        PaymentOrder reopened = payments.createOrder(again);

        assertThat(reopened.getStatus()).isEqualTo(PaymentOrderStatus.INITIATED);
        // Cleared so that checkout raises a new order at the gateway.
        assertThat(reopened.getGatewayOrderId()).isNull();
    }
}
