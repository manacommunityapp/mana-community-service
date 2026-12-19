package com.manacommunity.api.marketplace.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus;
import com.manacommunity.api.marketplace.entity.MarketOrder.PaymentMethod;
import com.manacommunity.api.marketplace.entity.MarketOrder.PaymentStatus;
import org.springframework.security.access.AccessDeniedException;

/**
 * Who may move a marketplace order to which status. Status changes release stock and the seller's
 * escrow, so they cannot be open to anyone who is a party to the order.
 *
 * <ul>
 *   <li><b>Admins</b> may set any status (support and dispute handling).</li>
 *   <li><b>The buyer</b> may only cancel, while nothing has shipped and nothing has been paid online
 *       (a paid order needs a refund, which goes through support).</li>
 *   <li><b>The seller</b> moves the order forward one step at a time and may cancel unpaid orders.
 *       An online order cannot progress until it is paid. DELIVERED is not available here: it is set
 *       only when the seller enters the buyer's handover PIN, so escrow is never released on the
 *       seller's word alone.</li>
 * </ul>
 */
public final class MarketOrderStatusPolicy {

    private MarketOrderStatusPolicy() {
    }

    public static OrderStatus parse(String status) {
        try {
            return OrderStatus.valueOf(status == null ? "" : status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("Unknown order status: " + status);
        }
    }

    public static void check(boolean admin, boolean seller, boolean buyer,
                             OrderStatus current, OrderStatus target,
                             PaymentMethod method, PaymentStatus payment) {
        if (admin) {
            return;
        }
        if (current == target) {
            throw new InvalidInputException("Order is already " + current);
        }
        if (current == OrderStatus.COMPLETED || current == OrderStatus.CANCELLED || current == OrderStatus.REFUNDED) {
            throw new InvalidInputException("A " + current + " order can no longer change");
        }

        boolean cod = method == PaymentMethod.CASH_ON_HANDOVER;
        boolean paid = payment == PaymentStatus.PAID;
        boolean cancellable = current == OrderStatus.PENDING || current == OrderStatus.CONFIRMED
                || (seller && current == OrderStatus.PROCESSING);

        if (target == OrderStatus.CANCELLED) {
            if (!(seller || buyer)) {
                throw new AccessDeniedException("Only the buyer, the seller or an admin can cancel this order");
            }
            if (!cancellable) {
                throw new InvalidInputException("This order can no longer be cancelled");
            }
            if (paid && !cod) {
                throw new InvalidInputException("This order is already paid; ask support for a refund");
            }
            return;
        }

        if (!seller) {
            throw new AccessDeniedException("Only the seller can move this order forward");
        }
        if (!cod && !paid) {
            throw new InvalidInputException("Waiting for the buyer's payment before this order can move on");
        }
        if (target == OrderStatus.DELIVERED) {
            throw new InvalidInputException("Delivery is confirmed by entering the buyer's handover PIN");
        }

        boolean allowed = switch (current) {
            case PENDING -> target == OrderStatus.CONFIRMED;
            case CONFIRMED -> target == OrderStatus.PROCESSING || target == OrderStatus.SHIPPED;
            case PROCESSING -> target == OrderStatus.SHIPPED;
            case DELIVERED -> target == OrderStatus.COMPLETED;
            default -> false;
        };
        if (!allowed) {
            throw new InvalidInputException("An order cannot go from " + current + " to " + target);
        }
    }
}
