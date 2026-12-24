package com.manacommunity.api.unit.service;

import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.entity.CashfreeOrder;
import com.manacommunity.api.payments.exception.PaymentGatewayException;
import com.manacommunity.api.payments.repository.CashfreeOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.security.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class CashfreeRefundRetryTest {

    private static final String ORDER = "MANA-1766500000000-1001";
    private static final String REFUNDS = "http://cashfree.test/pg/orders/" + ORDER + "/refunds";

    private final RestTemplate http = new RestTemplate();
    private final MockRestServiceServer cashfree = MockRestServiceServer.bindTo(http).build();
    private final CashfreeOrder order = new CashfreeOrder();
    private CashfreePaymentService service;

    @BeforeEach
    void setUp() {
        CashfreeProperties properties = new CashfreeProperties();
        properties.setBaseUrl("http://cashfree.test/pg");
        CashfreeOrderRepository orders = mock(CashfreeOrderRepository.class);
        order.setManaOrderId(ORDER);
        order.setStatus("PAID");
        order.setAmount(new BigDecimal("800"));
        when(orders.findByManaOrderId(ORDER)).thenReturn(Optional.of(order));
        service = new CashfreePaymentService(orders, properties, http, mock(AuditService.class),
                null, null, null, null, null, null, null);
    }

    private void refund(String amount) {
        service.initiateRefund(ORDER, new BigDecimal(amount), "Cancelled");
    }

    private void alreadyThere(String existing) {
        cashfree.expect(requestTo(REFUNDS)).andExpect(method(HttpMethod.POST)).andRespond(withStatus(HttpStatus.CONFLICT));
        cashfree.expect(requestTo(REFUNDS + "/REFUND-" + ORDER)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(existing, MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("A retry after a lost reply uses the same refund id and key")
    void retryUsesSameId() {
        Set<String> keys = new HashSet<>();
        cashfree.expect(requestTo(REFUNDS)).andExpect(jsonPath("$.refund_id").value("REFUND-" + ORDER))
                .andExpect(r -> keys.add(r.getHeaders().getFirst("x-idempotency-key")))
                .andRespond(withException(new IOException("connection reset")));
        cashfree.expect(requestTo(REFUNDS)).andExpect(jsonPath("$.refund_id").value("REFUND-" + ORDER))
                .andExpect(r -> keys.add(r.getHeaders().getFirst("x-idempotency-key")))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> refund("500")).isInstanceOf(PaymentGatewayException.class);
        assertThat(order.getStatus()).isEqualTo("PAID");
        refund("500");

        assertThat(order.getStatus()).isEqualTo("REFUND_PENDING");
        assertThat(keys).hasSize(1).doesNotContainNull();
        assertThat(("REFUND-" + ORDER).length()).isLessThanOrEqualTo(40);
        cashfree.verify();
    }

    @Test
    @DisplayName("A refund Cashfree already has is recorded, not sent again")
    void existingRefundIsRecorded() {
        alreadyThere("{\"refund_amount\":500.0,\"refund_status\":\"PENDING\"}");
        refund("500");
        assertThat(order.getStatus()).isEqualTo("REFUND_PENDING");
        cashfree.verify();
    }

    @Test
    @DisplayName("An existing refund for another amount, or one Cashfree turned down, is reported")
    void differentRefundIsReported() {
        alreadyThere("{\"refund_amount\":300,\"refund_status\":\"SUCCESS\"}");
        assertThatThrownBy(() -> refund("500")).isInstanceOf(PaymentGatewayException.class).hasMessageContaining("300");
        cashfree.reset();
        alreadyThere("{\"refund_amount\":500,\"refund_status\":\"CANCELLED\"}");
        assertThatThrownBy(() -> refund("500")).isInstanceOf(PaymentGatewayException.class).hasMessageContaining("CANCELLED");
        assertThat(order.getStatus()).isEqualTo("PAID");
    }
}
