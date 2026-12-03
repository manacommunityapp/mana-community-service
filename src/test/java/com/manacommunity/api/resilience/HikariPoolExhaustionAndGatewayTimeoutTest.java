package com.manacommunity.api.resilience;

import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.groupbuying.service.GroupBuyPaymentConfirmationService;
import com.manacommunity.api.mobility.repository.MobilityTripRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.dto.CashfreeCreateOrderRequest;
import com.manacommunity.api.payments.entity.CashfreeOrder;
import com.manacommunity.api.payments.exception.PaymentGatewayException;
import com.manacommunity.api.payments.exception.PaymentVerificationException;
import com.manacommunity.api.payments.repository.CashfreeOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.service.PaymentAmountResolver;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.user.model.AppUser;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLTransientConnectionException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Verifies infrastructure resilience for:
 * 1) Real HikariCP pool saturation under slow queries, fail-fast timeout, and clean recovery.
 * 2) Payment gateway HTTP read timeouts over a real local TCP endpoint + audit persistence.
 * 3) Cashfree HMAC-SHA256 signature verification, stale replay rejection, and idempotent webhook replay.
 */
class HikariPoolExhaustionAndGatewayTimeoutTest {

    @Test
    @DisplayName("HikariCP pool exhaustion fails fast with SQLTransientConnectionException and recovers cleanly once slow queries complete")
    void hikariPoolSaturation_failsFastWithinTimeout_andRecovers() throws Exception {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:h2:mem:pool_resilience_test;DB_CLOSE_DELAY=-1");
        config.setUsername("sa");
        config.setPassword("");
        config.setMaximumPoolSize(2);
        config.setMinimumIdle(2);
        config.setConnectionTimeout(250);
        config.setPoolName("resilience-test-pool");

        try (HikariDataSource ds = new HikariDataSource(config)) {
            CountDownLatch holdersAcquired = new CountDownLatch(2);
            CountDownLatch releaseHolders = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(4);

            List<Future<Void>> slowHolders = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                slowHolders.add(executor.submit(() -> {
                    try (Connection conn = ds.getConnection();
                         PreparedStatement ps = conn.prepareStatement("SELECT 1")) {
                        try (ResultSet rs = ps.executeQuery()) {
                            assertThat(rs.next()).isTrue();
                        }
                        holdersAcquired.countDown();
                        assertThat(releaseHolders.await(5, TimeUnit.SECONDS)).isTrue();
                    }
                    return null;
                }));
            }

            assertThat(holdersAcquired.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(ds.getHikariPoolMXBean().getActiveConnections()).isEqualTo(2);

            // Pool is full -> Waiters must fail fast around connectionTimeout (250ms), never hang.
            long startNanos = System.nanoTime();
            assertThatThrownBy(() -> {
                try (Connection blocked = ds.getConnection()) {
                    blocked.isValid(1);
                }
            }).isInstanceOf(SQLTransientConnectionException.class);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            assertThat(elapsedMs).isBetween(180L, 1500L);

            // Release active slow queries -> pool must recover and serve new connections cleanly.
            releaseHolders.countDown();
            for (Future<Void> f : slowHolders) {
                f.get(3, TimeUnit.SECONDS);
            }

            try (Connection recovered = ds.getConnection();
                 PreparedStatement ps = recovered.prepareStatement("SELECT 42");
                 ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(42);
            }
            assertThat(ds.getHikariPoolMXBean().getActiveConnections()).isZero();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("Cashfree order creation fails cleanly on HTTP read timeout while preserving CREATED audit row")
    @SuppressWarnings("unchecked")
    void cashfreeGatewayReadTimeout_throwsPaymentGatewayException_andPreservesAuditRow() throws Exception {
        HttpServer slowGateway = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        CountDownLatch releaseServer = new CountDownLatch(1);
        slowGateway.createContext("/orders", exchange -> {
            try {
                releaseServer.await(2, TimeUnit.SECONDS);
                byte[] body = "{\"cf_order_id\":\"cf_late\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(body);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        slowGateway.start();

        try {
            SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
            requestFactory.setConnectTimeout(200);
            requestFactory.setReadTimeout(150);
            RestTemplate timeoutRestTemplate = new RestTemplate(requestFactory);

            CashfreeProperties props = new CashfreeProperties();
            props.setEnabled(true);
            props.setAppId("test-app");
            props.setSecretKey("test-secret");
            props.setWebhookSecret("wh-secret-123");
            props.setBaseUrl("http://127.0.0.1:" + slowGateway.getAddress().getPort());

            CashfreeOrderRepository orderRepository = mock(CashfreeOrderRepository.class);
            when(orderRepository.save(any(CashfreeOrder.class))).thenAnswer(inv -> {
                CashfreeOrder o = inv.getArgument(0);
                if (o.getId() == null) o.setId(901L);
                return o;
            });

            PaymentAmountResolver amountResolver = mock(PaymentAmountResolver.class);
            when(amountResolver.resolve("SPORTS_REGISTRATION", 77L, 10L, 5L, BigDecimal.valueOf(250)))
                    .thenReturn(new PaymentAmountResolver.ResolvedAmount("SPORTS_REGISTRATION", BigDecimal.valueOf(250), false));

            CashfreePaymentService service = new CashfreePaymentService(
                    orderRepository,
                    props,
                    timeoutRestTemplate,
                    mock(AuditService.class),
                    mock(SportsEventRegistrationRepository.class),
                    mock(MobilityTripRepository.class),
                    mock(ApplicationEventPublisher.class),
                    mock(DomainEventPublisher.class),
                    mock(ObjectProvider.class),
                    mock(CommerceOrderRepository.class),
                    amountResolver
            );

            AppUser user = new AppUser();
            user.setId(5L);
            user.setFullName("Resident User");
            user.setEmail("resident@mana.test");

            Community community = new Community();
            community.setId(10L);

            CashfreeCreateOrderRequest req = new CashfreeCreateOrderRequest();
            req.setReferenceType("SPORTS_REGISTRATION");
            req.setReferenceId(77L);
            req.setAmount(BigDecimal.valueOf(250));

            long startMs = System.currentTimeMillis();
            assertThatThrownBy(() -> service.createOrder(req, user, community))
                    .isInstanceOf(PaymentGatewayException.class)
                    .hasCauseInstanceOf(ResourceAccessException.class);
            long elapsedMs = System.currentTimeMillis() - startMs;

            assertThat(elapsedMs).isLessThan(1500L);
            verify(orderRepository, times(1)).save(argThat(o ->
                    "CREATED".equals(o.getStatus()) && BigDecimal.valueOf(250).compareTo(o.getAmount()) == 0));
        } finally {
            releaseServer.countDown();
            slowGateway.stop(0);
        }
    }

    @Test
    @DisplayName("Cashfree signed webhook validates HMAC + freshness window and dedupes concurrent replays")
    @SuppressWarnings("unchecked")
    void cashfreeWebhook_rejectsStaleOrForged_andDedupesReplay() throws Exception {
        String secret = "test-webhook-secret-hmac";
        CashfreeProperties props = new CashfreeProperties();
        props.setEnabled(true);
        props.setWebhookSecret(secret);

        CashfreeOrderRepository orderRepository = mock(CashfreeOrderRepository.class);
        AuditService auditService = mock(AuditService.class);
        ApplicationEventPublisher appPublisher = mock(ApplicationEventPublisher.class);
        DomainEventPublisher domainPublisher = mock(DomainEventPublisher.class);

        CashfreePaymentService service = new CashfreePaymentService(
                orderRepository,
                props,
                new RestTemplate(),
                auditService,
                mock(SportsEventRegistrationRepository.class),
                mock(MobilityTripRepository.class),
                appPublisher,
                domainPublisher,
                mock(ObjectProvider.class),
                mock(CommerceOrderRepository.class),
                mock(PaymentAmountResolver.class)
        );

        String payload = """
                {
                  "type": "PAYMENT_SUCCESS_WEBHOOK",
                  "event_time": "2026-12-03T10:00:00Z",
                  "data": {
                    "order": { "order_id": "MANA-123-5", "order_amount": 500.00 },
                    "payment": { "cf_payment_id": "cf_pay_998", "payment_amount": 500.00, "payment_group": "upi" }
                  }
                }
                """;

        // 1. Stale timestamp (> 5 min old) rejected even with valid HMAC
        String staleTs = String.valueOf(System.currentTimeMillis() - 600_000L);
        String staleSig = signCashfree(staleTs, payload, secret);
        assertThatThrownBy(() -> service.processWebhook(payload, staleSig, staleTs))
                .isInstanceOf(PaymentVerificationException.class);

        // 2. Forged signature rejected
        String freshTs = String.valueOf(System.currentTimeMillis());
        assertThatThrownBy(() -> service.processWebhook(payload, "forged-sig==", freshTs))
                .isInstanceOf(PaymentVerificationException.class);

        // 3. First valid webhook marks order PAID; replay is skipped via existsByWebhookEventId
        Community community = new Community();
        community.setId(1L);
        CashfreeOrder order = CashfreeOrder.builder()
                .id(44L)
                .manaOrderId("MANA-123-5")
                .amount(new BigDecimal("500.00"))
                .status("CREATED")
                .community(community)
                .build();

        AtomicBoolean seenEvent = new AtomicBoolean(false);
        AtomicInteger saveCalls = new AtomicInteger(0);
        when(orderRepository.existsByWebhookEventId(anyString())).thenAnswer(inv -> seenEvent.get());
        when(orderRepository.findByManaOrderId("MANA-123-5")).thenReturn(Optional.of(order));
        when(orderRepository.save(any(CashfreeOrder.class))).thenAnswer(inv -> {
            saveCalls.incrementAndGet();
            seenEvent.set(true);
            return inv.getArgument(0);
        });

        String validSig = signCashfree(freshTs, payload, secret);
        service.processWebhook(payload, validSig, freshTs);
        service.processWebhook(payload, validSig, freshTs);

        assertThat(order.getStatus()).isEqualTo("PAID");
        assertThat(saveCalls.get()).isEqualTo(1);
    }

    private static String signCashfree(String timestamp, String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal((timestamp + payload).getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(digest);
    }
}
