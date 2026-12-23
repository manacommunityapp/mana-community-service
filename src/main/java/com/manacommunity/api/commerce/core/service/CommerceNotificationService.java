package com.manacommunity.api.commerce.core.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.service.ExpoPushService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * Sends push notifications for commerce order lifecycle events.
 * All methods are @Async and swallow exceptions — push failures must never
 * block or roll back the primary order operation.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CommerceNotificationService {

    private static final String CHANNEL = "default";

    private final ExpoPushService pushService;

    /** In-app inbox entry, so a notice is still there if the push was missed. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.service.NotificationManagementService inAppNotifications;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM");

    @Async
    public void notifyOrderConfirmed(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "Order Confirmed ✅",
                    "Your order " + order.getOrderNumber() + " has been confirmed.",
                    Map.of("type", "COMMERCE_ORDER", "orderNumber", order.getOrderNumber(), "status", "CONFIRMED"),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for order confirmed {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    @Async
    public void notifyPaymentReceived(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "Payment Received 💳",
                    "Payment for order " + order.getOrderNumber() + " has been received.",
                    Map.of("type", "COMMERCE_ORDER", "orderNumber", order.getOrderNumber(), "status", "PAYMENT_AUTHORIZED"),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for payment received {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    @Async
    public void notifyOrderProcessing(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "Order Being Prepared 🛒",
                    "The vendor is preparing your order " + order.getOrderNumber() + ".",
                    Map.of("type", "COMMERCE_ORDER", "orderNumber", order.getOrderNumber(), "status", "PROCESSING"),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for order processing {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    @Async
    public void notifyOrderReady(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "Order Ready for Pickup 📦",
                    "Your order " + order.getOrderNumber() + " is ready. Please collect it.",
                    Map.of("type", "COMMERCE_ORDER", "orderNumber", order.getOrderNumber(), "status", "READY_FOR_PICKUP"),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for order ready {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    @Async
    public void notifyOrderOutForDelivery(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            String eta = order.getEstimatedDeliveryDate() != null
                    ? " · ETA: " + order.getEstimatedDeliveryDate() : "";
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "Out for Delivery 🚚",
                    "Your order " + order.getOrderNumber() + " is on the way!" + eta,
                    Map.of("type", "COMMERCE_ORDER", "orderNumber", order.getOrderNumber(), "status", "OUT_FOR_DELIVERY"),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for order out for delivery {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    @Async
    public void notifyOrderDelivered(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "Order Delivered 🎉",
                    "Your order " + order.getOrderNumber() + " has been delivered. Please verify with OTP.",
                    Map.of("type", "COMMERCE_ORDER", "orderNumber", order.getOrderNumber(), "status", "DELIVERED"),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for order delivered {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    @Async
    public void notifyOrderCompleted(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "Order Completed ⭐",
                    "Order " + order.getOrderNumber() + " is complete. Rate your experience!",
                    Map.of("type", "COMMERCE_ORDER", "orderNumber", order.getOrderNumber(), "status", "COMPLETED"),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for order completed {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    @Async
    public void notifyOrderCancelled(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "Order Cancelled ❌",
                    "Your order " + order.getOrderNumber() + " has been cancelled.",
                    Map.of("type", "COMMERCE_ORDER", "orderNumber", order.getOrderNumber(), "status", "CANCELLED"),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for order cancelled {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    /** Notify the vendor/seller when a new order arrives. */
    @Async
    public void notifyVendorNewOrder(CommerceOrder order) {
        if (order.getSeller() == null) return;
        try {
            pushService.sendToUser(
                    order.getSeller().getId(),
                    "New Order Received 🛍️",
                    "Order " + order.getOrderNumber() + " from "
                            + (order.getBuyer() != null ? order.getBuyer().getFullName() : "a customer"),
                    Map.of("type", "COMMERCE_VENDOR_ORDER", "orderNumber", order.getOrderNumber()),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for vendor new order {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    /** Morning dispatch alert with live 6-digit doorstep handover PIN. */
    @Async
    public void notifyMorningOutForDeliveryWithPin(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            String otp = order.getHandoverOtp() != null ? order.getHandoverOtp() : "";
            String body = "Your morning basket is out for delivery! Handover PIN: " + otp;
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "🌅 Fresh Morning Basket On The Way! 🚚",
                    body,
                    Map.of(
                            "type", "DAILY_BASKET_DELIVERY",
                            "orderNumber", order.getOrderNumber(),
                            "handoverOtp", otp,
                            "url", "/daily-basket"
                    ),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for morning delivery alert {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    /** Handover verification confirmation: items delivered & escrow settled. */
    @Async
    public void notifyMorningHandoverVerified(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        try {
            pushService.sendToUser(
                    order.getBuyer().getId(),
                    "🎉 Morning Basket Delivered!",
                    "Order " + order.getOrderNumber() + " delivered at your doorstep. Enjoy your fresh breakfast!",
                    Map.of(
                            "type", "DAILY_BASKET_DELIVERY",
                            "orderNumber", order.getOrderNumber(),
                            "status", "DELIVERED",
                            "url", "/daily-basket"
                    ),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for handover verified notification {}: {}", order.getOrderNumber(), e.getMessage());
        }
    }

    /** Nightly 8:00 PM cutoff reminder for next morning's delivery. */
    @Async
    public void notifyNightlyBasketCutoffReminder(Long userId, String deliverySlot) {
        try {
            String slotText = deliverySlot != null ? " (" + deliverySlot + ")" : "";
            pushService.sendToUser(
                    userId,
                    "⏰ 8 PM Daily Basket Reminder",
                    "Your morning fresh delivery is scheduled for tomorrow" + slotText + ". Pause or customize before 10 PM tonight!",
                    Map.of(
                            "type", "DAILY_BASKET_REMINDER",
                            "url", "/daily-basket"
                    ),
                    CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for nightly cutoff reminder to user {}: {}", userId, e.getMessage());
        }
    }

    // ── Money notices: an unpaid or skipped delivery must never be silent ────────

    /** Tomorrow's daily basket was created but the wallet could not cover it. */
    @Async
    public void notifyDailyBasketUnpaid(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        String day = order.getEstimatedDeliveryDate() != null ? order.getEstimatedDeliveryDate().format(DAY) : "tomorrow";
        moneyNotice(order.getBuyer().getId(), communityOf(order),
                "Daily basket not paid",
                "Your wallet could not cover " + rupees(order.getTotalAmount()) + " for your " + day
                        + " basket. Pay before 6 AM or it won't be delivered.",
                "/daily-basket",
                Map.of("type", "DAILY_BASKET_UNPAID", "orderNumber", order.getOrderNumber(),
                        "orderId", String.valueOf(order.getId())));
    }

    /** The basket stayed unpaid at dispatch time, so it was cancelled. */
    @Async
    public void notifyDailyBasketNotDelivered(CommerceOrder order) {
        if (order.getBuyer() == null) return;
        moneyNotice(order.getBuyer().getId(), communityOf(order),
                "Daily basket not delivered",
                "Today's basket (" + rupees(order.getTotalAmount()) + ") was not paid, so it was cancelled. "
                        + "You have not been charged.",
                "/daily-basket",
                Map.of("type", "DAILY_BASKET_CANCELLED_UNPAID", "orderNumber", order.getOrderNumber()));
    }

    /** 8 PM: tomorrow's basket costs more than the wallet holds. */
    @Async
    public void notifyDailyBasketLowBalance(Long userId, Long communityId, BigDecimal due, BigDecimal balance) {
        moneyNotice(userId, communityId,
                "Low balance for tomorrow's basket",
                "Tomorrow's basket costs " + rupees(due) + " and your wallet has " + rupees(balance)
                        + ". You can pay for it in the app after 10 PM, or pause it now.",
                "/daily-basket",
                Map.of("type", "DAILY_BASKET_LOW_BALANCE"));
    }

    /** A Mana Fresh subscription delivery was skipped. reason: LOW_BALANCE or OUT_OF_STOCK. */
    @Async
    public void notifyFreshSubscriptionSkipped(Long userId, Long communityId, Long subscriptionId,
                                               LocalDate date, String reason, BigDecimal amount) {
        String day = date != null ? date.format(DAY) : "today";
        String body = "LOW_BALANCE".equals(reason)
                ? "Your Mana Fresh delivery for " + day + " was skipped: your Mana Pay wallet had less than "
                        + rupees(amount) + ". Add money to the wallet, or pause the subscription."
                : "Your Mana Fresh delivery for " + day + " was skipped: items were out of stock. You have not been charged.";
        moneyNotice(userId, communityId, "Mana Fresh delivery skipped", body, "/fresh",
                Map.of("type", "FRESH_SUBSCRIPTION_SKIPPED", "subscriptionId", String.valueOf(subscriptionId),
                        "reason", reason));
    }

    private void moneyNotice(Long userId, Long communityId, String title, String body, String url,
                             Map<String, Object> data) {
        if (userId == null) return;
        Map<String, Object> payload = new HashMap<>(data);
        payload.put("url", url);
        try {
            pushService.sendToUser(userId, title, body, payload, CHANNEL);
        } catch (Exception e) {
            log.warn("Push failed for {} to user {}: {}", data.get("type"), userId, e.getMessage());
        }
        if (inAppNotifications != null) {
            try {
                inAppNotifications.createNotification(userId,
                        com.manacommunity.api.model.NotificationType.GENERAL,
                        com.manacommunity.api.model.NotificationCategory.GENERAL,
                        title, body, url, null, null,
                        com.manacommunity.api.model.NotificationPriority.HIGH, null, communityId);
            } catch (Exception e) {
                log.warn("In-app notice failed for {} to user {}: {}", data.get("type"), userId, e.getMessage());
            }
        }
    }

    private static Long communityOf(CommerceOrder order) {
        return order.getCommunity() != null ? order.getCommunity().getId() : null;
    }

    private static String rupees(BigDecimal amount) {
        BigDecimal v = amount != null ? amount : BigDecimal.ZERO;
        return "\u20B9" + v.setScale(v.stripTrailingZeros().scale() > 0 ? 2 : 0, RoundingMode.HALF_UP).toPlainString();
    }
}
