package com.manacommunity.api.transactioncore.listener;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.booking.entity.enums.PaymentStatus;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.service.CommerceInventoryService;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.food.entity.FoodGroceryOrder;
import com.manacommunity.api.food.entity.FoodOrder;
import com.manacommunity.api.food.repository.FoodGroceryOrderRepository;
import com.manacommunity.api.food.repository.FoodOrderRepository;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import com.manacommunity.api.transactioncore.event.GatewayPaymentFailedEvent;
import com.manacommunity.api.trip.repository.TripBookingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Updates the originating module entity's paymentStatus when a gateway payment is confirmed.
 *
 * <p>Runs AFTER_COMMIT alongside {@link PaymentLedgerPostingListener}. A failure here
 * is logged but must never roll back the payment confirmation — the payment_order record
 * is already committed as SUCCESS before this fires.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ModulePaymentConfirmationListener {

    private final PaymentOrderRepository              paymentOrderRepository;
    private final EventBookingRegistrationRepository  eventRegistrationRepo;
    private final ResourceBookingRepository           resourceBookingRepo;
    private final HealthAppointmentRepository         healthAppointmentRepo;
    private final FoodOrderRepository                 foodOrderRepo;
    private final FoodGroceryOrderRepository          foodGroceryOrderRepo;
    private final CommerceOrderRepository             commerceOrderRepo;
    private final CommerceInventoryService            commerceInventoryService;
    private final TripBookingRepository               tripBookingRepo;
    private final com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository homeServiceBookingRepo;
    private final com.manacommunity.api.sports.repository.SportsEventRegistrationRepository sportsRegistrationRepo;
    private final com.manacommunity.api.finance.service.InvoiceSettlementService invoiceSettlements;
    private final com.manacommunity.api.payments.service.PayablePricing pricing;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.health.service.HealthAppointmentRefund healthRefunds;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.marketplace.repository.MarketOrderRepository marketOrderRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.socialcircle.repository.KittyPartyVendorBookingRepository kittyVendorBookingRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.socialcircle.repository.KittyPartyExpenseShareRepository kittyExpenseShareRepo;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.service.impl.VehicleCareLifecycle vehicleCare;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.cfbos.wallet.service.ManaPayTopupService manaPayTopups;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPaymentCaptured(GatewayPaymentCapturedEvent event) {
        try {
            PaymentOrder order = paymentOrderRepository.findById(event.getInternalOrderId())
                    .filter(event::refersTo)
                    .orElse(null);
            if (order == null || order.getStatus() != PaymentOrderStatus.SUCCESS) {
                log.debug("[ModuleConfirm] Event {} is not for a successful ledger order", event.getInternalOrderId());
                return;
            }
            if (!mayConfirm(order)) {
                log.warn("[ModuleConfirm] Payment order {} does not cover {} {}; record left unpaid",
                        order.getId(), order.getReferenceType(), order.getReferenceId());
                return;
            }

            switch (order.getReferenceType()) {
                case EVENT_REGISTRATION, POOJA_BOOKING ->
                    eventRegistrationRepo.findById(order.getReferenceId()).ifPresent(reg -> {
                        reg.setPaymentStatus("PAID");
                        eventRegistrationRepo.save(reg);
                        log.info("[ModuleConfirm] Event registration {} marked PAID", order.getReferenceId());
                    });

                case AMENITY_BOOKING ->
                    resourceBookingRepo.findById(order.getReferenceId()).ifPresent(booking -> {
                        booking.setPaymentStatus(PaymentStatus.PAID);
                        resourceBookingRepo.save(booking);
                        log.info("[ModuleConfirm] Resource booking {} marked PAID", order.getReferenceId());
                    });

                case HEALTH_BOOKING ->
                    healthAppointmentRepo.findById(order.getReferenceId()).ifPresent(appt -> {
                        appt.setPaymentReferenceId(event.getGatewayPaymentId());
                        appt.setPaymentOrderId(order.getId());
                        appt.setPaymentStatus(PaymentStatus.PAID);
                        if (appt.getStatus() == com.manacommunity.api.health.enums.HealthEnums.AppointmentStatus.CANCELLED) {
                            // paid after it was cancelled: give the money straight back
                            if (healthRefunds != null) healthRefunds.startIfPaid(appt);
                            else log.warn("[ModuleConfirm] Health appointment {} was paid after cancelling; refund it by hand", appt.getId());
                        }
                        healthAppointmentRepo.save(appt);
                        log.info("[ModuleConfirm] Health appointment {} marked PAID", order.getReferenceId());
                    });

                case FOOD_ORDER ->
                    foodOrderRepo.findById(order.getReferenceId()).ifPresent(fo -> {
                        fo.setPaymentStatus(FoodOrder.PaymentStatus.PAID);
                        foodOrderRepo.save(fo);
                        log.info("[ModuleConfirm] Food order {} marked PAID", order.getReferenceId());
                    });

                case FOOD_GROCERY_ORDER ->
                    foodGroceryOrderRepo.findById(order.getReferenceId()).ifPresent(go -> {
                        go.setPaymentStatus(FoodGroceryOrder.PaymentStatus.PAID);
                        foodGroceryOrderRepo.save(go);
                        log.info("[ModuleConfirm] Food grocery order {} marked PAID", order.getReferenceId());
                    });

                case MARKETPLACE_ORDER ->
                    commerceOrderRepo.findById(order.getReferenceId()).ifPresent(co -> {
                        co.setPaymentStatus("PAID");
                        // Same as the commerce verify path: a paid online order waiting for its
                        // payment is confirmed, so the seller (Mana Fresh, BOQ suppliers…) acts on it.
                        if (co.getStatus() == com.manacommunity.api.commerce.core.model.CommerceOrderStatus.PENDING) {
                            co.setStatus(com.manacommunity.api.commerce.core.model.CommerceOrderStatus.CONFIRMED);
                        }
                        commerceOrderRepo.save(co);
                        log.info("[ModuleConfirm] Commerce order {} marked PAID", order.getReferenceId());
                    });

                case MARKET_LISTING_ORDER -> {
                    if (marketOrderRepo != null) {
                        marketOrderRepo.findById(order.getReferenceId()).ifPresent(mo -> {
                            if (mo.getPaymentStatus() != com.manacommunity.api.marketplace.entity.MarketOrder.PaymentStatus.PAID) {
                                mo.setPaymentStatus(com.manacommunity.api.marketplace.entity.MarketOrder.PaymentStatus.PAID);
                                // An online order waits as PENDING for its payment; paid, the seller can act on it.
                                if (mo.getStatus() == com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus.PENDING) {
                                    mo.setStatus(com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus.CONFIRMED);
                                }
                                marketOrderRepo.save(mo);
                            }
                            log.info("[ModuleConfirm] Market order {} marked PAID", order.getReferenceId());
                        });
                    }
                }

                case TRIP_SETTLEMENT ->
                    pricing.tripBooking(order.getPayerUserId(), order.getReferenceId()).ifPresent(tb -> {
                        tb.setPaymentOrderId(order.getId());
                        tb.setPaymentStatus("PAID");
                        tripBookingRepo.save(tb);
                        log.info("[ModuleConfirm] Trip booking {} marked PAID, payment order {} linked",
                                order.getReferenceId(), order.getId());
                    });

                case HOME_SERVICE, VENDOR_BOOKING ->
                    homeServiceBookingRepo.findById(String.valueOf(order.getReferenceId())).ifPresent(hsb -> {
                        hsb.setStatus(com.manacommunity.api.homeservice.model.enums.HomeServiceBookingStatus.CONFIRMED);
                        homeServiceBookingRepo.save(hsb);
                        log.info("[ModuleConfirm] Home service booking {} confirmed upon payment", order.getReferenceId());
                    });

                case SPORTS_REGISTRATION ->
                    sportsRegistrationRepo.findById(order.getReferenceId()).ifPresent(sr -> {
                        sr.setStatus(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED);
                        sportsRegistrationRepo.save(sr);
                        log.info("[ModuleConfirm] Sports registration {} confirmed upon payment", order.getReferenceId());
                    });

                case MAINTENANCE_BILL ->
                    // PAID only once the ledger covers the total; anything less is a part payment.
                    invoiceSettlements.refresh(order.getReferenceId());

                case KITTY_VENDOR_BOOKING -> {
                    if (kittyVendorBookingRepo != null) {
                        kittyVendorBookingRepo.findById(order.getReferenceId()).ifPresent(booking -> {
                            booking.setPaymentStatus("PAID");
                            booking.setStatus("CONFIRMED");
                            booking.setPaymentOrderId(order.getId());
                            kittyVendorBookingRepo.save(booking);
                            log.info("[ModuleConfirm] Kitty vendor booking {} confirmed via order {}",
                                    order.getReferenceId(), order.getId());
                        });
                    }
                }

                case KITTY_EXPENSE_SHARE -> {
                    if (kittyExpenseShareRepo != null) {
                        kittyExpenseShareRepo.findById(order.getReferenceId()).ifPresent(share -> {
                            share.setSettlementStatus("SETTLED");
                            share.setSettledAt(java.time.LocalDateTime.now());
                            share.setPaymentOrderId(order.getId());
                            share.setPaymentMode(order.getGateway().name());
                            share.setSettlementRef(event.getGatewayPaymentId() != null
                                    ? event.getGatewayPaymentId() : order.getReceiptNumber());
                            kittyExpenseShareRepo.save(share);
                            log.info("[ModuleConfirm] Kitty expense share {} settled via order {}",
                                    order.getReferenceId(), order.getId());
                        });
                    }
                }

                case VEHICLE_CARE_BOOKING -> {
                    if (vehicleCare != null) vehicleCare.bookingPaid(order.getReferenceId(), order.getId(), event.getGatewayPaymentId());
                }
                case VEHICLE_CARE_PLAN -> {
                    if (vehicleCare != null) vehicleCare.planPaid(order.getReferenceId(), event.getGatewayPaymentId());
                }
                case MANA_PAY_TOPUP -> {
                    if (manaPayTopups != null) manaPayTopups.credit(order.getReferenceId(), order.getId(), event.getGatewayPaymentId());
                }
                case BBPS_BILL ->
                    log.info("[ModuleConfirm] BBPS bill {} payment captured — bbps_bill_fetch updated via BbpsController callback",
                            order.getReferenceId());

                default ->
                    log.debug("[ModuleConfirm] No module update needed for referenceType={}", order.getReferenceType());
            }
        } catch (Exception e) {
            // Module status update failure must NOT roll back the payment record.
            log.error("[ModuleConfirm] Failed to update module entity for payment order {}: {}",
                    event.getInternalOrderId(), e.getMessage(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPaymentFailed(GatewayPaymentFailedEvent event) {
        if (event.getReferenceType() == null) return;
        try {
            PaymentOrder failed = paymentOrderRepository.findById(event.getInternalOrderId()).orElse(null);
            // A failed attempt must not undo a record that other payments already cover.
            if (failed == null || (pricing.supports(failed.getReferenceType()) && pricing.covered(failed))) {
                return;
            }
            switch (event.getReferenceType()) {
                case EVENT_REGISTRATION, POOJA_BOOKING ->
                    eventRegistrationRepo.findById(event.getReferenceId()).ifPresent(reg -> {
                        reg.setPaymentStatus("PAYMENT_FAILED");
                        eventRegistrationRepo.save(reg);
                        log.info("[ModuleConfirm] Event registration {} marked PAYMENT_FAILED",
                                event.getReferenceId());
                    });

                case AMENITY_BOOKING ->
                    resourceBookingRepo.findById(event.getReferenceId()).ifPresent(booking -> {
                        booking.setPaymentStatus(PaymentStatus.FAILED);
                        resourceBookingRepo.save(booking);
                        log.info("[ModuleConfirm] Resource booking {} marked FAILED", event.getReferenceId());
                    });

                case HEALTH_BOOKING ->
                    healthAppointmentRepo.findById(event.getReferenceId()).ifPresent(appt -> {
                        appt.setPaymentStatus(PaymentStatus.FAILED);
                        healthAppointmentRepo.save(appt);
                        log.info("[ModuleConfirm] Health appointment {} marked FAILED", event.getReferenceId());
                    });

                case FOOD_ORDER ->
                    foodOrderRepo.findById(event.getReferenceId()).ifPresent(fo -> {
                        fo.setPaymentStatus(FoodOrder.PaymentStatus.FAILED);
                        foodOrderRepo.save(fo);
                        log.info("[ModuleConfirm] Food order {} marked FAILED", event.getReferenceId());
                    });

                case FOOD_GROCERY_ORDER ->
                    foodGroceryOrderRepo.findById(event.getReferenceId()).ifPresent(go -> {
                        go.setPaymentStatus(FoodGroceryOrder.PaymentStatus.FAILED);
                        foodGroceryOrderRepo.save(go);
                        log.info("[ModuleConfirm] Food grocery order {} marked FAILED",
                                event.getReferenceId());
                    });

                case MARKETPLACE_ORDER ->
                    commerceOrderRepo.findById(event.getReferenceId()).ifPresent(co -> {
                        co.setPaymentStatus("PAYMENT_FAILED");
                        commerceOrderRepo.save(co);
                        try {
                            commerceInventoryService.releaseStock(co);
                            log.info("[ModuleConfirm] Inventory released for failed commerce order {}",
                                    event.getReferenceId());
                        } catch (Exception ex) {
                            log.error("[ModuleConfirm] Inventory release failed for commerce order {}: {}",
                                    event.getReferenceId(), ex.getMessage());
                        }
                    });

                case MARKET_LISTING_ORDER -> {
                    // Stock stays committed: a failed attempt can be retried, and cancelling the order releases it.
                    // A late failure never undoes a payment that already succeeded on another attempt.
                    if (marketOrderRepo != null) {
                        marketOrderRepo.findById(event.getReferenceId()).ifPresent(mo -> {
                            if (mo.getPaymentStatus() == com.manacommunity.api.marketplace.entity.MarketOrder.PaymentStatus.PENDING) {
                                mo.setPaymentStatus(com.manacommunity.api.marketplace.entity.MarketOrder.PaymentStatus.FAILED);
                                marketOrderRepo.save(mo);
                                log.info("[ModuleConfirm] Market order {} marked FAILED", event.getReferenceId());
                            }
                        });
                    }
                }

                case TRIP_SETTLEMENT ->
                    pricing.tripBooking(failed.getPayerUserId(), event.getReferenceId()).ifPresent(tb -> {
                        tb.setPaymentStatus("PAYMENT_FAILED");
                        tripBookingRepo.save(tb);
                        log.info("[ModuleConfirm] Trip booking {} marked PAYMENT_FAILED", event.getReferenceId());
                    });

                case HOME_SERVICE, VENDOR_BOOKING ->
                    homeServiceBookingRepo.findById(String.valueOf(event.getReferenceId())).ifPresent(hsb -> {
                        log.warn("[ModuleConfirm] Payment failed for home service booking {}", event.getReferenceId());
                    });

                case SPORTS_REGISTRATION ->
                    sportsRegistrationRepo.findById(event.getReferenceId()).ifPresent(sr -> {
                        sr.setStatus(com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.PENDING);
                        sportsRegistrationRepo.save(sr);
                        log.warn("[ModuleConfirm] Payment failed for sports registration {}", event.getReferenceId());
                    });

                case MAINTENANCE_BILL ->
                    // A failed attempt takes nothing away from earlier payments.
                    log.warn("[ModuleConfirm] Payment failed for maintenance invoice {}", event.getReferenceId());

                default ->
                    log.debug("[ModuleConfirm] No failure handler for referenceType={}", event.getReferenceType());
            }
        } catch (Exception e) {
            log.error("[ModuleConfirm] onPaymentFailed error for payment order {}: {}",
                    event.getInternalOrderId(), e.getMessage(), e);
        }
    }

    /**
     * Maintenance is reconciled from the ledger and utility bills carry no record here. A priced record
     * needs payments covering its price. A type without a price is confirmed only on a payment the
     * office recorded itself, for a record of its own community.
     */
    private boolean mayConfirm(PaymentOrder order) {
        PaymentReferenceType type = order.getReferenceType();
        if (type == PaymentReferenceType.MAINTENANCE_BILL || type == PaymentReferenceType.BBPS_BILL) {
            return true;
        }
        if (pricing.supports(type)) {
            return pricing.covered(order);
        }
        return order.getGateway() == PaymentGateway.MANUAL
                && type == PaymentReferenceType.SPORTS_REGISTRATION
                && sportsRegistrationRepo.findById(order.getReferenceId())
                        .map(r -> r.getCommunity() != null && order.getCommunityId().equals(r.getCommunity().getId()))
                        .orElse(false);
    }
}
