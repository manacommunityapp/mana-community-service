package com.manacommunity.api.marketplace;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus;
import com.manacommunity.api.marketplace.entity.MarketOrder.PaymentMethod;
import com.manacommunity.api.marketplace.entity.MarketOrder.PaymentStatus;
import com.manacommunity.api.marketplace.service.MarketOrderStatusPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MarketOrderStatusPolicyTest {

    private static final PaymentMethod COD = PaymentMethod.CASH_ON_HANDOVER;
    private static final PaymentMethod UPI = PaymentMethod.UPI;

    private static void asBuyer(OrderStatus from, OrderStatus to, PaymentMethod m, PaymentStatus p) {
        MarketOrderStatusPolicy.check(false, false, true, from, to, m, p);
    }

    private static void asSeller(OrderStatus from, OrderStatus to, PaymentMethod m, PaymentStatus p) {
        MarketOrderStatusPolicy.check(false, true, false, from, to, m, p);
    }

    @Test
    @DisplayName("a buyer can cancel an order that has not shipped and is not paid online")
    void buyerCancelsEarly() {
        assertThatCode(() -> asBuyer(OrderStatus.PENDING, OrderStatus.CANCELLED, UPI, PaymentStatus.PENDING)).doesNotThrowAnyException();
        assertThatCode(() -> asBuyer(OrderStatus.CONFIRMED, OrderStatus.CANCELLED, COD, PaymentStatus.PENDING)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a buyer cannot cancel a paid online order, nor one that is processing or shipped")
    void buyerCannotCancelLate() {
        assertThatThrownBy(() -> asBuyer(OrderStatus.CONFIRMED, OrderStatus.CANCELLED, UPI, PaymentStatus.PAID))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> asBuyer(OrderStatus.PROCESSING, OrderStatus.CANCELLED, COD, PaymentStatus.PENDING))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("a buyer cannot move an order forward, in particular not to DELIVERED or COMPLETED")
    void buyerCannotProgress() {
        for (OrderStatus target : new OrderStatus[] {OrderStatus.PROCESSING, OrderStatus.DELIVERED, OrderStatus.COMPLETED}) {
            assertThatThrownBy(() -> asBuyer(OrderStatus.CONFIRMED, target, COD, PaymentStatus.PENDING))
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    @DisplayName("a seller moves a cash order forward one step at a time")
    void sellerProgressesCashOrder() {
        assertThatCode(() -> asSeller(OrderStatus.CONFIRMED, OrderStatus.PROCESSING, COD, PaymentStatus.PENDING)).doesNotThrowAnyException();
        assertThatCode(() -> asSeller(OrderStatus.PROCESSING, OrderStatus.SHIPPED, COD, PaymentStatus.PENDING)).doesNotThrowAnyException();
        assertThatCode(() -> asSeller(OrderStatus.DELIVERED, OrderStatus.COMPLETED, COD, PaymentStatus.PENDING)).doesNotThrowAnyException();
        assertThatThrownBy(() -> asSeller(OrderStatus.CONFIRMED, OrderStatus.COMPLETED, COD, PaymentStatus.PENDING))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("a seller cannot mark DELIVERED: that needs the buyer's handover PIN")
    void sellerCannotMarkDelivered() {
        assertThatThrownBy(() -> asSeller(OrderStatus.CONFIRMED, OrderStatus.DELIVERED, COD, PaymentStatus.PENDING))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("PIN");
    }

    @Test
    @DisplayName("an unpaid online order cannot be moved on by the seller, only cancelled")
    void unpaidOnlineOrderStaysPut() {
        assertThatThrownBy(() -> asSeller(OrderStatus.PENDING, OrderStatus.CONFIRMED, UPI, PaymentStatus.PENDING))
                .isInstanceOf(InvalidInputException.class);
        assertThatCode(() -> asSeller(OrderStatus.PENDING, OrderStatus.CANCELLED, UPI, PaymentStatus.PENDING)).doesNotThrowAnyException();
        assertThatCode(() -> asSeller(OrderStatus.CONFIRMED, OrderStatus.PROCESSING, UPI, PaymentStatus.PAID)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("finished orders are frozen for buyers and sellers; admins can set anything")
    void finishedOrdersAndAdmins() {
        assertThatThrownBy(() -> asSeller(OrderStatus.COMPLETED, OrderStatus.CANCELLED, COD, PaymentStatus.PAID))
                .isInstanceOf(InvalidInputException.class);
        assertThatCode(() -> MarketOrderStatusPolicy.check(true, false, false, OrderStatus.CONFIRMED,
                OrderStatus.DELIVERED, UPI, PaymentStatus.PENDING)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("an unknown status is a client error, not a server error")
    void unknownStatus() {
        assertThatThrownBy(() -> MarketOrderStatusPolicy.parse("TELEPORTED")).isInstanceOf(InvalidInputException.class);
    }
}
