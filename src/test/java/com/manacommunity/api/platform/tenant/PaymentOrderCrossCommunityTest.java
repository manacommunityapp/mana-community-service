package com.manacommunity.api.platform.tenant;

import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import org.junit.jupiter.api.Test;
import com.manacommunity.api.ManaCommunityServiceApplication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that payment order queries for community B return nothing when only
 * community A has orders, ensuring financial data does not leak across tenants.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
// Named explicitly: otherwise Spring picks up the narrow configuration nested in DomainModulesCrossCommunityTest.
@ContextConfiguration(classes = ManaCommunityServiceApplication.class)
class PaymentOrderCrossCommunityTest extends CrossCommunityTestBase {

    @Autowired
    private PaymentOrderRepository paymentOrderRepository;

    @Autowired
    private TestEntityManager em;

    @Test
    void communityB_cannotSee_communityA_paymentOrders() {
        // Arrange: persist a PaymentOrder for community A
        PaymentOrder order = PaymentOrder.builder()
                .communityId(COMMUNITY_A)
                .idempotencyKey("test-key-" + System.nanoTime())
                .gateway(PaymentGateway.MANUAL)
                .amount(BigDecimal.valueOf(500))
                .currency("INR")
                .status(PaymentOrderStatus.SUCCESS)
                .refundedAmount(BigDecimal.ZERO)
                .payerUserId(42L)
                .referenceType(PaymentReferenceType.MAINTENANCE_BILL)
                .referenceId(7L)
                .webhookReceivedAt(OffsetDateTime.now())
                .build();
        em.persist(order);
        em.flush();

        assertThat(paymentOrderRepository.findByCommunityId(COMMUNITY_A, PageRequest.of(0, 10))).hasSize(1);

        setTenantContext(COMMUNITY_B);

        // Act: query orders for community B
        Page<PaymentOrder> results = paymentOrderRepository.findByCommunityId(
                COMMUNITY_B, PageRequest.of(0, 10));

        // Assert: community B sees none of community A's orders
        assertThat(results.getContent()).isEmpty();
    }

    @Override
    protected void assertCommunityBCannotSeeA() {
        Page<PaymentOrder> results = paymentOrderRepository.findByCommunityId(
                COMMUNITY_B, PageRequest.of(0, 10));
        assertThat(results.getContent()).isEmpty();
    }
}
