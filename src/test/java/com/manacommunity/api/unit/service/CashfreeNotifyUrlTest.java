package com.manacommunity.api.unit.service;

import com.manacommunity.api.cfbos.integrations.controller.PaymentWebhookReconciliationController;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.CashfreeOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.security.AuditService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class CashfreeNotifyUrlTest {

    @ParameterizedTest
    @CsvSource({"application-prod.yaml, manacommunityhub.com", "application-dev.yaml, dev.manacommunityhub.com"})
    @DisplayName("Each deployed profile sends notices to its own server, at the public notice endpoint")
    void deployedProfiles(String file, String host) throws Exception {
        StandardEnvironment env = new StandardEnvironment();
        new YamlPropertySourceLoader().load(file, new ClassPathResource(file)).forEach(env.getPropertySources()::addLast);
        URI url = URI.create(env.getProperty("app.cashfree.notify-url"));

        var type = PaymentWebhookReconciliationController.class;
        String action = Arrays.stream(type.getDeclaredMethods()).filter(m -> m.getName().equals("handleCashfree"))
                .findFirst().orElseThrow().getAnnotation(PostMapping.class).value()[0];
        List<String> endpoints = Arrays.stream(type.getAnnotation(RequestMapping.class).value()).map(p -> p + action).toList();

        assertThat(url.getScheme()).isEqualTo("https");
        assertThat(url.getHost()).isEqualTo(host);
        assertThat(endpoints).contains(url.getPath());
    }

    @Test
    @DisplayName("An order carries the configured notice address, and none when it is blank")
    void orderCarriesAddress() {
        RestTemplate http = new RestTemplate();
        MockRestServiceServer cashfree = MockRestServiceServer.bindTo(http).build();
        CashfreeProperties properties = new CashfreeProperties();
        properties.setBaseUrl("http://cashfree.test/pg");
        CashfreeOrderRepository orders = mock(CashfreeOrderRepository.class);
        when(orders.save(any())).thenAnswer(i -> i.getArgument(0));
        CashfreePaymentService service = new CashfreePaymentService(orders, properties, http, mock(AuditService.class),
                null, null, null, null, null, null, null);
        PaymentOrder ledger = PaymentOrder.builder().id(7L).amount(BigDecimal.TEN)
                .referenceType(PaymentReferenceType.AMENITY_BOOKING).referenceId(3L).build();
        AppUser payer = AppUser.builder().id(10L).fullName("Payer").build();

        cashfree.expect(requestTo("http://cashfree.test/pg/orders"))
                .andExpect(jsonPath("$.order_meta.notify_url").value("https://example.test/notices"))
                .andRespond(withSuccess("{\"payment_session_id\":\"s\",\"cf_order_id\":\"1\"}", MediaType.APPLICATION_JSON));
        cashfree.expect(requestTo("http://cashfree.test/pg/orders"))
                .andExpect(jsonPath("$.order_meta.notify_url").doesNotExist())
                .andRespond(withSuccess("{\"payment_session_id\":\"s\",\"cf_order_id\":\"1\"}", MediaType.APPLICATION_JSON));

        properties.setNotifyUrl("https://example.test/notices");
        service.createForLedgerOrder(ledger, payer, null, null);
        properties.setNotifyUrl("");
        service.createForLedgerOrder(ledger, payer, null, null);
        cashfree.verify();
    }
}
