package com.manacommunity.api.unit.service;

import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.service.RazorpayPaymentService;
import com.manacommunity.api.payments.service.RefundDispatcher;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Refunds: a started refund is sent to Cashfree or credited to Mana Pay, once")
class RefundDispatcherTest {

    private final PaymentOrderRepository orders = mock(PaymentOrderRepository.class);
    private final CashfreePaymentService cashfree = mock(CashfreePaymentService.class);
    private final RazorpayPaymentService razorpay = mock(RazorpayPaymentService.class);
    private final UnifiedPaymentOrderService unified = mock(UnifiedPaymentOrderService.class);
    private RefundDispatcher dispatcher;
    private PaymentOrder order;

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(bean);
        when(p.getObject()).thenReturn(bean);
        return p;
    }

    @BeforeEach
    void setUp() {
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        dispatcher = new RefundDispatcher(orders, provider(cashfree), provider(razorpay), provider(unified), tx);
        order = PaymentOrder.builder().id(4L).gateway(PaymentGateway.CASHFREE).gatewayOrderId("MANA-ORD-4")
                .status(PaymentOrderStatus.REFUND_PENDING).amount(BigDecimal.valueOf(800))
                .pendingRefundAmount(BigDecimal.valueOf(500)).refundAttempts(0).build();
        when(orders.findById(4L)).thenReturn(Optional.of(order));
        when(orders.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(orders.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    @DisplayName("A Cashfree refund is sent for the started amount and marked sent")
    void sendsCashfree() {
        assertThat(dispatcher.dispatch(4L)).isTrue();
        verify(cashfree).initiateRefund(eq("MANA-ORD-4"), eq(BigDecimal.valueOf(500)), anyString());
        assertThat(order.getRefundRequestedAt()).isNotNull();
        assertThat(order.getRefundAttempts()).isEqualTo(1);

        // Already sent: a second dispatch (retry job, other server) sends nothing.
        assertThat(dispatcher.dispatch(4L)).isFalse();
        verify(cashfree, times(1)).initiateRefund(any(), any(), any());
    }

    @Test
    @DisplayName("A failed send is recorded and left for the retry job")
    void failureRecorded() {
        doThrow(new RuntimeException("Cashfree down")).when(cashfree).initiateRefund(any(), any(), any());
        assertThat(dispatcher.dispatch(4L)).isFalse();
        assertThat(order.getRefundRequestedAt()).isNull();
        assertThat(order.getRefundError()).contains("Cashfree down");
        assertThat(order.getRefundAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("A refund started without a recorded amount waits for the office")
    void unknownAmountIsNotSent() {
        order.setPendingRefundAmount(null);
        for (PaymentGateway gateway : new PaymentGateway[] {PaymentGateway.CASHFREE, PaymentGateway.RAZORPAY, PaymentGateway.MANA_PAY}) {
            order.setGateway(gateway);
            assertThat(dispatcher.dispatch(4L)).as(gateway.name()).isFalse();
        }
        assertThat(order.getRefundAttempts()).isZero();
        assertThat(order.getStatus()).isEqualTo(PaymentOrderStatus.REFUND_PENDING);
        verifyNoInteractions(cashfree, razorpay, unified);
    }

    @Test
    @DisplayName("A Razorpay refund is sent for the started amount and marked sent")
    void sendsRazorpay() {
        order.setGateway(PaymentGateway.RAZORPAY);
        order.setGatewayOrderId("order_Rzp4");
        assertThat(dispatcher.dispatch(4L)).isTrue();
        verify(razorpay).initiateRefund(eq("order_Rzp4"), eq(BigDecimal.valueOf(500)), anyString());
        assertThat(order.getRefundRequestedAt()).isNotNull();
        assertThat(order.getRefundAttempts()).isEqualTo(1);
        verifyNoInteractions(cashfree);

        assertThat(dispatcher.dispatch(4L)).isFalse();
        verify(razorpay, times(1)).initiateRefund(any(), any(), any());
    }

    @Test
    @DisplayName("Mana Pay refunds are credited straight away")
    void manaPayCredited() {
        order.setGateway(PaymentGateway.MANA_PAY);
        when(unified.markRefunded(4L, BigDecimal.valueOf(500))).thenReturn(order);
        assertThat(dispatcher.dispatch(4L)).isTrue();
        verify(unified).markRefunded(4L, BigDecimal.valueOf(500));
        verifyNoInteractions(cashfree);
    }

    @Test
    @DisplayName("Manual payments, finished refunds and orders out of tries are left alone")
    void leftAlone() {
        order.setGateway(PaymentGateway.MANUAL);
        assertThat(dispatcher.dispatch(4L)).isFalse();
        order.setGateway(PaymentGateway.CASHFREE);
        order.setStatus(PaymentOrderStatus.REFUNDED);
        assertThat(dispatcher.dispatch(4L)).isFalse();
        order.setStatus(PaymentOrderStatus.REFUND_PENDING);
        order.setRefundAttempts(10);
        assertThat(dispatcher.dispatch(4L)).isFalse();
        order.setRefundAttempts(0);
        order.setRefundRequestedAt(OffsetDateTime.now());
        assertThat(dispatcher.dispatch(4L)).isFalse();
        verifyNoInteractions(cashfree, unified);
    }

    @Test
    @DisplayName("While provider refunds are off they wait untouched, and Mana Pay refunds still go out")
    void heldUntilSwitchedOn() {
        org.springframework.test.util.ReflectionTestUtils.setField(dispatcher, "gatewayRefundsEnabled", false);
        assertThat(dispatcher.dispatch(4L)).isFalse();
        verify(cashfree, org.mockito.Mockito.never()).initiateRefund(any(), any(), any());
        assertThat(order.getRefundAttempts()).isZero();

        org.springframework.test.util.ReflectionTestUtils.setField(dispatcher, "gatewayRefundsEnabled", true);
        assertThat(dispatcher.dispatch(4L)).isTrue();

        order.setStatus(PaymentOrderStatus.REFUND_PENDING);
        order.setGateway(PaymentGateway.MANA_PAY);
        order.setRefundRequestedAt(null);
        order.setPendingRefundAmount(BigDecimal.valueOf(500));
        when(unified.markRefunded(4L, BigDecimal.valueOf(500))).thenReturn(order);
        org.springframework.test.util.ReflectionTestUtils.setField(dispatcher, "gatewayRefundsEnabled", false);
        assertThat(dispatcher.dispatch(4L)).isTrue();
    }
}
