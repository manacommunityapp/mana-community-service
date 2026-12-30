package com.manacommunity.api.unit.payments;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.dto.CreateOrderRequest;
import com.manacommunity.api.payments.dto.PaymentOrderResponse;
import com.manacommunity.api.payments.dto.VerifyPaymentRequest;
import com.manacommunity.api.payments.entity.RazorpayOrder;
import com.manacommunity.api.payments.exception.PaymentGatewayException;
import com.manacommunity.api.payments.exception.PaymentVerificationException;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.repository.RazorpayOrderRepository;
import com.manacommunity.api.payments.service.PaymentAmountResolver;
import com.manacommunity.api.payments.service.RazorpayPaymentService;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.user.model.AppUser;
import com.razorpay.Order;
import com.razorpay.OrderClient;
import com.razorpay.PaymentClient;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Refund;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("RazorpayPaymentService")
class RazorpayPaymentServiceTest {

    @Mock RazorpayOrderRepository orderRepository;
    @Mock RazorpayProperties       properties;
    @Mock RazorpayClient           razorpayClient;
    @Mock AuditService             auditService;
    @Mock org.springframework.context.ApplicationEventPublisher eventPublisher;
    @Mock com.manacommunity.api.platform.outbox.DomainEventPublisher domainEventPublisher;
    @Mock PaymentAmountResolver   amountResolver;
    @Mock OrderClient              ordersApi;
    @Mock PaymentClient            paymentsApi;
    @Mock UnifiedPaymentOrderService unifiedOrders;

    RazorpayPaymentService service;

    AppUser    user;
    Community  community;

    @BeforeEach
    void setUp() {
        service = new RazorpayPaymentService(orderRepository, properties, razorpayClient, auditService, eventPublisher, domainEventPublisher, amountResolver);

        community = new Community();
        community.setId(1L);

        user = new AppUser();
        user.setId(10L);
        user.setCommunity(community);

        lenient().when(properties.getCurrency()).thenReturn("INR");
        lenient().when(properties.hasWebhookSecret()).thenReturn(true);
        lenient().when(properties.getKeyId()).thenReturn("rzp_test_key");
        lenient().when(amountResolver.resolve(any(), any(), any(), any(), any()))
                .thenAnswer(inv -> new PaymentAmountResolver.ResolvedAmount(
                        inv.getArgument(0) != null ? inv.getArgument(0).toString() : "EVENT_REGISTRATION",
                        inv.getArgument(4) != null ? inv.getArgument(4) : new BigDecimal("500.00"),
                        true));
        razorpayClient.orders = ordersApi;
        razorpayClient.payments = paymentsApi;
        org.springframework.test.util.ReflectionTestUtils.setField(service, "unifiedOrders", unifiedOrders);
    }

    // ─── createOrder ─────────────────────────────────────────────────────────

    @Nested
    @DisplayName("createOrder")
    class CreateOrder {

        @Test
        @DisplayName("returns response with keyId on success")
        void success() throws Exception {
            CreateOrderRequest req = new CreateOrderRequest();
            req.setAmount(new BigDecimal("501.00"));
            req.setReferenceType("EVENT_REGISTRATION");
            req.setReferenceId(42L);
            req.setDescription("Ganesh Chaturthi Registration");

            JSONObject rzpOrderJson = new JSONObject();
            rzpOrderJson.put("id", "order_TestAbc123");
            Order rzpOrder = new Order(rzpOrderJson);

            when(ordersApi.create(any(JSONObject.class))).thenReturn(rzpOrder);
            when(orderRepository.save(any(RazorpayOrder.class))).thenAnswer(inv -> {
                RazorpayOrder o = inv.getArgument(0);
                o = RazorpayOrder.builder()
                        .id(1L)
                        .razorpayOrderId(o.getRazorpayOrderId())
                        .amount(o.getAmount())
                        .currency("INR")
                        .status("CREATED")
                        .referenceType(o.getReferenceType())
                        .referenceId(o.getReferenceId())
                        .description(o.getDescription())
                        .user(user)
                        .community(community)
                        .createdAt(LocalDateTime.now())
                        .version(0L)
                        .build();
                return o;
            });

            PaymentOrderResponse response = service.createOrder(req, user, community);

            assertThat(response.getRazorpayOrderId()).isEqualTo("order_TestAbc123");
            assertThat(response.getAmount()).isEqualByComparingTo("501.00");
            assertThat(response.getStatus()).isEqualTo("CREATED");
            assertThat(response.getKeyId()).isEqualTo("rzp_test_key");
            verify(ordersApi).create(argThat(json ->
                    json.optInt("amount") == 50100 // ₹501 → 50100 paise
            ));
        }

        @Test
        @DisplayName("throws PaymentGatewayException when Razorpay API fails")
        void gatewayFailure() throws RazorpayException {
            CreateOrderRequest req = new CreateOrderRequest();
            req.setAmount(new BigDecimal("200.00"));
            req.setReferenceType("POOJA");
            req.setReferenceId(7L);

            when(ordersApi.create(any())).thenThrow(new RazorpayException("API timeout"));

            assertThatThrownBy(() -> service.createOrder(req, user, community))
                    .isInstanceOf(PaymentGatewayException.class)
                    .hasMessageContaining("Payment gateway error");
        }
    }

    // ─── verifyPayment ───────────────────────────────────────────────────────

    @Nested
    @DisplayName("verifyPayment")
    class VerifyPayment {

        @Test
        @DisplayName("idempotent — returns current state if order is already PAID")
        void alreadyPaid() {
            RazorpayOrder existing = RazorpayOrder.builder()
                    .id(5L)
                    .razorpayOrderId("order_AlreadyPaid")
                    .status("PAID")
                    .amount(new BigDecimal("300.00"))
                    .currency("INR")
                    .user(user)
                    .community(community)
                    .paidAt(LocalDateTime.now())
                    .createdAt(LocalDateTime.now())
                    .version(0L)
                    .build();

            when(orderRepository.findByRazorpayOrderId("order_AlreadyPaid"))
                    .thenReturn(Optional.of(existing));

            VerifyPaymentRequest req = new VerifyPaymentRequest();
            req.setRazorpayOrderId("order_AlreadyPaid");
            req.setRazorpayPaymentId("pay_Dup");
            req.setRazorpaySignature("sig");

            PaymentOrderResponse response = service.verifyPayment(req, 1L);

            assertThat(response.getStatus()).isEqualTo("PAID");
            verify(orderRepository, never()).save(any());
        }

        @Test
        @DisplayName("rejects verifyPayment from a different community before mutating order")
        void crossCommunityRejected() {
            RazorpayOrder existing = RazorpayOrder.builder()
                    .id(7L)
                    .razorpayOrderId("order_OtherComm")
                    .status("CREATED")
                    .amount(new BigDecimal("100.00"))
                    .currency("INR")
                    .user(user)
                    .community(community)
                    .createdAt(LocalDateTime.now())
                    .version(0L)
                    .build();

            when(orderRepository.findByRazorpayOrderId("order_OtherComm"))
                    .thenReturn(Optional.of(existing));

            VerifyPaymentRequest req = new VerifyPaymentRequest();
            req.setRazorpayOrderId("order_OtherComm");
            req.setRazorpayPaymentId("pay_Other");
            req.setRazorpaySignature("sig");

            assertThatThrownBy(() -> service.verifyPayment(req, 999L))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(orderRepository, never()).save(any());
        }

        @Test
        @DisplayName("throws PaymentVerificationException and marks FAILED on bad signature")
        void badSignature() {
            RazorpayOrder existing = RazorpayOrder.builder()
                    .id(6L)
                    .razorpayOrderId("order_Bad")
                    .status("CREATED")
                    .amount(new BigDecimal("100.00"))
                    .currency("INR")
                    .user(user)
                    .community(community)
                    .createdAt(LocalDateTime.now())
                    .version(0L)
                    .build();

            when(orderRepository.findByRazorpayOrderId("order_Bad"))
                    .thenReturn(Optional.of(existing));
            when(properties.getKeySecret()).thenReturn("wrong_secret");
            when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            VerifyPaymentRequest req = new VerifyPaymentRequest();
            req.setRazorpayOrderId("order_Bad");
            req.setRazorpayPaymentId("pay_Bad");
            req.setRazorpaySignature("tampered_signature");

            assertThatThrownBy(() -> service.verifyPayment(req, 1L))
                    .isInstanceOf(PaymentVerificationException.class);

            verify(orderRepository).save(argThat(o -> "FAILED".equals(o.getStatus())));
        }
    }

    // ─── processWebhook ─────────────────────────────────────────────────────

    @Nested
    @DisplayName("processWebhook")
    class ProcessWebhook {

        @Test
        @DisplayName("rejects webhook with invalid signature")
        void invalidSignature() {
            when(properties.getWebhookSecret()).thenReturn("webhook_secret");

            assertThatThrownBy(() ->
                    service.processWebhook("{\"event\":\"payment.captured\"}", "bad_sig"))
                    .isInstanceOf(PaymentVerificationException.class);
        }

        @Test
        @DisplayName("propagates refund.processed webhook back to UnifiedPaymentOrderService")
        void refundProcessedCompletesLedgerOrder() throws Exception {
            String secret = "webhook_secret";
            String payload = "{\"id\":\"evt_rfnd_1\",\"event\":\"refund.processed\",\"payload\":{\"refund\":{\"entity\":{\"payment_id\":\"pay_R1\",\"amount\":50000}}}}";
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : raw) hex.append(String.format("%02x", b));

            RazorpayOrder paid = RazorpayOrder.builder()
                    .id(9L).razorpayOrderId("order_R1").razorpayPaymentId("pay_R1")
                    .amount(new BigDecimal("500.00")).currency("INR").status("REFUND_PENDING")
                    .user(user).community(community).createdAt(LocalDateTime.now()).version(0L).build();
            when(properties.getWebhookSecret()).thenReturn(secret);
            when(orderRepository.existsByWebhookEventId("evt_rfnd_1")).thenReturn(false);
            when(orderRepository.findByRazorpayPaymentId("pay_R1")).thenReturn(Optional.of(paid));
            when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            service.processWebhook(payload, hex.toString());

            verify(orderRepository).save(argThat(o -> "REFUNDED".equals(o.getStatus()) && "evt_rfnd_1".equals(o.getWebhookEventId())));
            verify(unifiedOrders).completeGatewayRefund(PaymentGateway.RAZORPAY, "order_R1", new BigDecimal("500.00"));
        }
    }

    @Nested
    @DisplayName("initiateRefund")
    class InitiateRefund {

        @Test
        @DisplayName("dispatches paise amount to razorpayClient.payments.refund and marks REFUND_PENDING")
        void initiatesRefundOnPaidOrder() throws Exception {
            RazorpayOrder paid = RazorpayOrder.builder()
                    .id(11L).razorpayOrderId("order_Pay11").razorpayPaymentId("pay_11")
                    .amount(new BigDecimal("800.00")).currency("INR").status("PAID")
                    .user(user).community(community).createdAt(LocalDateTime.now()).version(0L).build();
            when(orderRepository.findByRazorpayOrderId("order_Pay11")).thenReturn(Optional.of(paid));
            when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(paymentsApi.refund(eq("pay_11"), any(JSONObject.class))).thenReturn(new Refund(new JSONObject()));

            PaymentOrderResponse resp = service.initiateRefund("order_Pay11", new BigDecimal("500.00"), "Booking cancelled");

            assertThat(resp.getStatus()).isEqualTo("REFUND_PENDING");
            verify(paymentsApi).refund(eq("pay_11"), argThat(req -> req.getLong("amount") == 50000L));
        }

        @Test
        @DisplayName("rejects non-PAID order or refund exceeding paid amount")
        void rejectsInvalidRefund() {
            RazorpayOrder created = RazorpayOrder.builder()
                    .id(12L).razorpayOrderId("order_New12").status("CREATED")
                    .amount(new BigDecimal("200.00")).currency("INR")
                    .user(user).community(community).createdAt(LocalDateTime.now()).version(0L).build();
            when(orderRepository.findByRazorpayOrderId("order_New12")).thenReturn(Optional.of(created));
            assertThatThrownBy(() -> service.initiateRefund("order_New12", new BigDecimal("100.00"), "nope"))
                    .isInstanceOf(PaymentGatewayException.class);

            created.setStatus("PAID");
            created.setRazorpayPaymentId("pay_12");
            assertThatThrownBy(() -> service.initiateRefund("order_New12", new BigDecimal("250.00"), "too much"))
                    .isInstanceOf(PaymentGatewayException.class);
        }
    }
}
