package com.manacommunity.api.payments.service;

import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.food.entity.FoodGroceryOrder;
import com.manacommunity.api.food.entity.FoodOrder;
import com.manacommunity.api.food.repository.FoodGroceryOrderRepository;
import com.manacommunity.api.food.repository.FoodOrderRepository;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.health.repository.HealthDoctorRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.trip.entity.TripBooking;
import com.manacommunity.api.trip.repository.TripBookingRepository;
import com.manacommunity.api.trip.repository.TripRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Who owns a payable record and what it costs, read from the record itself. A payment type with no
 * entry here has no price the server can stand behind, so no order can be raised for it through the
 * shared payments API. Maintenance bills, which allow part payment, are priced by
 * {@code InvoiceSettlementService}.
 */
@Service
@RequiredArgsConstructor
public class PayablePricing {

    private static final Set<PaymentReferenceType> PRICED = EnumSet.of(
            PaymentReferenceType.EVENT_REGISTRATION, PaymentReferenceType.POOJA_BOOKING,
            PaymentReferenceType.AMENITY_BOOKING, PaymentReferenceType.HEALTH_BOOKING,
            PaymentReferenceType.FOOD_ORDER, PaymentReferenceType.FOOD_GROCERY_ORDER,
            PaymentReferenceType.MARKETPLACE_ORDER, PaymentReferenceType.MARKET_LISTING_ORDER,
            PaymentReferenceType.TRIP_SETTLEMENT,
            PaymentReferenceType.KITTY_VENDOR_BOOKING, PaymentReferenceType.KITTY_EXPENSE_SHARE,
            PaymentReferenceType.VEHICLE_CARE_BOOKING, PaymentReferenceType.VEHICLE_CARE_PLAN,
            PaymentReferenceType.MANA_PAY_TOPUP);

    private final EventBookingRegistrationRepository eventRegistrations;
    private final ResourceBookingRepository resourceBookings;
    private final HealthAppointmentRepository appointments;
    private final HealthDoctorRepository doctors;
    private final FoodOrderRepository foodOrders;
    private final FoodGroceryOrderRepository groceryOrders;
    private final CommerceOrderRepository commerceOrders;
    private final TripBookingRepository tripBookings;
    private final TripRepository trips;
    private final PaymentOrderRepository paymentOrders;

    // Field-injected like the kitty repositories, so the constructor other code builds this with is unchanged.
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.marketplace.repository.MarketOrderRepository marketOrders;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.cfbos.wallet.repository.ManaPayTopupRepository manaPayTopups;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.socialcircle.repository.KittyPartyVendorBookingRepository kittyVendorBookings;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.socialcircle.repository.KittyPartyExpenseShareRepository kittyExpenseShares;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.repository.VehicleCareBookingRepository vehicleCareBookings;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.repository.VehicleCarePlanRepository vehicleCarePlans;

    /**
     * @param ownerId the member the record belongs to
     * @param price   what the whole record costs; null when it carries no price
     * @param settled already marked paid
     * @param closed  cancelled or rejected, so nothing is due
     */
    public record Payable(Long ownerId, BigDecimal price, boolean settled, boolean closed) {
    }

    public boolean supports(PaymentReferenceType type) {
        return PRICED.contains(type);
    }

    /** The amount a member must pay for their own record. */
    @Transactional(readOnly = true)
    public BigDecimal priceForPayer(PaymentReferenceType type, Long referenceId, Long communityId, Long payerId) {
        Payable payable = find(type, referenceId, communityId, payerId)
                .orElseThrow(() -> new ResourceNotFoundException(type.name(), referenceId));
        if (!Objects.equals(payable.ownerId(), payerId)) {
            throw new AccessDeniedException("You can only pay for your own record.");
        }
        if (payable.settled() || payable.closed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Nothing is due on this record.");
        }
        if (payable.price() == null || payable.price().signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This record has no price to pay.");
        }
        return payable.price();
    }

    /** The record as seen from a community. The payer is needed to resolve trip bookings. */
    @Transactional(readOnly = true)
    public Optional<Payable> find(PaymentReferenceType type, Long referenceId, Long communityId, Long payerId) {
        if (type == null || referenceId == null || communityId == null) {
            return Optional.empty();
        }
        return switch (type) {
            case EVENT_REGISTRATION, POOJA_BOOKING -> eventRegistrations.findById(referenceId)
                    .filter(r -> in(r.getCommunity(), communityId))
                    .map(r -> new Payable(idOf(r.getUser()),
                            r.getBookingFee() == null ? null : BigDecimal.valueOf(r.getBookingFee()),
                            "PAID".equalsIgnoreCase(r.getPaymentStatus()),
                            "CANCELLED".equalsIgnoreCase(r.getStatus())));
            case AMENITY_BOOKING -> resourceBookings.findById(referenceId)
                    .filter(b -> in(b.getCommunity(), communityId))
                    .map(b -> new Payable(idOf(b.getBookedBy()), b.getTotalAmount(),
                            b.getPaymentStatus() == com.manacommunity.api.booking.entity.enums.PaymentStatus.PAID,
                            closed(b)));
            // The fee is the doctor's listed one; the figure saved on the appointment came with the request.
            case HEALTH_BOOKING -> appointments.findById(referenceId)
                    .map(a -> new Payable(a.getBookedByUserId(),
                            a.getDoctorId() == null ? null
                                    : doctors.findById(a.getDoctorId()).map(d -> d.getConsultationFee()).orElse(null),
                            a.getPaymentStatus() == com.manacommunity.api.booking.entity.enums.PaymentStatus.PAID,
                            false));
            case FOOD_ORDER -> foodOrders.findById(referenceId)
                    .filter(o -> in(o.getCommunity(), communityId))
                    .map(o -> new Payable(idOf(o.getUser()), o.getTotalAmount(),
                            o.getPaymentStatus() == FoodOrder.PaymentStatus.PAID, false));
            case FOOD_GROCERY_ORDER -> groceryOrders.findById(referenceId)
                    .filter(o -> in(o.getCommunity(), communityId))
                    .map(o -> new Payable(idOf(o.getUser()), o.getTotalAmount(),
                            o.getPaymentStatus() == FoodGroceryOrder.PaymentStatus.PAID, false));
            case MARKETPLACE_ORDER -> commerceOrders.findById(referenceId)
                    .filter(o -> in(o.getCommunity(), communityId))
                    .map(o -> new Payable(idOf(o.getBuyer()), o.getTotalAmount(),
                            "PAID".equalsIgnoreCase(o.getPaymentStatus()),
                            // A cancelled order (an unpaid daily basket at dispatch, say) is no longer payable.
                            o.getStatus() == com.manacommunity.api.commerce.core.model.CommerceOrderStatus.CANCELLED
                                    || o.getStatus() == com.manacommunity.api.commerce.core.model.CommerceOrderStatus.REFUNDED));
            // What is owed is the server's own total, and only the buyer may pay it. Cash-on-handover
            // orders are settled in person, never through a gateway, so nothing is due online on them.
            case MARKET_LISTING_ORDER -> marketOrders == null ? Optional.empty()
                    : marketOrders.findById(referenceId)
                            .filter(o -> in(o.getCommunity(), communityId))
                            .map(o -> new Payable(idOf(o.getBuyer()), o.getTotalAmount(),
                                    o.getPaymentStatus() == com.manacommunity.api.marketplace.entity.MarketOrder.PaymentStatus.PAID,
                                    o.getStatus() == com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus.CANCELLED
                                            || o.getStatus() == com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus.REFUNDED
                                            || o.getPaymentMethod() == com.manacommunity.api.marketplace.entity.MarketOrder.PaymentMethod.CASH_ON_HANDOVER));
            case TRIP_SETTLEMENT -> tripBooking(payerId, referenceId)
                    .filter(b -> trips.findById(b.getTripId())
                            .map(t -> communityId.equals(t.getCommunityId())).orElse(false))
                    .map(b -> new Payable(b.getUserId(), b.getTotalAmount(),
                            "PAID".equalsIgnoreCase(b.getPaymentStatus()),
                            "CANCELLED".equalsIgnoreCase(b.getStatus())));
            case KITTY_VENDOR_BOOKING -> kittyVendorBookings == null ? Optional.empty()
                    : kittyVendorBookings.findById(referenceId)
                            .filter(b -> in(b.getCommunity(), communityId))
                            .map(b -> new Payable(idOf(b.getBookedBy()), b.getTotalAmount(),
                                    "PAID".equalsIgnoreCase(b.getPaymentStatus()),
                                    "CANCELLED".equalsIgnoreCase(b.getStatus())
                                            || "REFUNDED".equalsIgnoreCase(b.getStatus())));
            case KITTY_EXPENSE_SHARE -> kittyExpenseShares == null ? Optional.empty()
                    : kittyExpenseShares.findById(referenceId)
                            .filter(s -> {
                                Long commId = s.getCommunityId() != null ? s.getCommunityId()
                                        : (s.getExpense() != null && s.getExpense().getCommunity() != null
                                                ? s.getExpense().getCommunity().getId() : null);
                                return communityId.equals(commId);
                            })
                            .map(s -> new Payable(idOf(s.getUser()), s.getShareAmount(),
                                    "SETTLED".equalsIgnoreCase(s.getSettlementStatus()),
                                    "WAIVED".equalsIgnoreCase(s.getSettlementStatus())));
            // The booking's own total: the service (unless a plan wash covered it) plus add-ons.
            case VEHICLE_CARE_BOOKING -> vehicleCareBookings == null ? Optional.empty()
                    : vehicleCareBookings.findById(referenceId)
                            .filter(b -> communityId.equals(b.getCommunityId()))
                            .map(b -> new Payable(idOf(b.getResident()), b.getTotalAmount(),
                                    !"PENDING_PAYMENT".equals(b.getStatus()) && !"PAYMENT_FAILED".equals(b.getStatus()),
                                    "CANCELLED".equals(b.getStatus())));
            // The plan's listed price. An expired unpaid plan can still be paid; that starts it.
            case VEHICLE_CARE_PLAN -> vehicleCarePlans == null ? Optional.empty()
                    : vehicleCarePlans.findById(referenceId)
                            .filter(p -> communityId.equals(p.getCommunityId()))
                            .map(p -> new Payable(idOf(p.getResident()),
                                    p.getPlanCatalog() == null ? null : p.getPlanCatalog().getPrice(),
                                    !"PENDING_PAYMENT".equals(p.getStatus()) && !"EXPIRED".equals(p.getStatus()),
                                    "CANCELLED".equals(p.getStatus())));
            // The amount the resident asked to add, fixed when the top-up was created; only they may pay it.
            case MANA_PAY_TOPUP -> manaPayTopups == null ? Optional.empty()
                    : manaPayTopups.findById(referenceId)
                            .filter(t -> communityId.equals(t.getCommunityId()))
                            .map(t -> new Payable(t.getUserId(), t.getAmount(),
                                    t.getStatus() == com.manacommunity.api.cfbos.wallet.entity.ManaPayTopup.Status.CREDITED,
                                    false));
            default -> Optional.empty();
        };
    }

    /** Trip bookings have text ids; their payment orders carry the unsigned hash of it. */
    @Transactional(readOnly = true)
    public Optional<TripBooking> tripBooking(Long payerId, Long referenceId) {
        if (payerId == null || referenceId == null) {
            return Optional.empty();
        }
        return tripBookings.findByUserIdOrderByBookedAtDesc(payerId).stream()
                .filter(b -> tripReference(b.getId()) == referenceId)
                .findFirst();
    }

    static long tripReference(String bookingId) {
        return (long) bookingId.hashCode() & 0xFFFFFFFFL;
    }

    /** True once successful payments for the record add up to its price. */
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public boolean covered(PaymentOrder order) {
        BigDecimal price = find(order.getReferenceType(), order.getReferenceId(), order.getCommunityId(),
                order.getPayerUserId()).map(Payable::price).orElse(null);
        if (price == null || price.signum() <= 0) {
            return false;
        }
        BigDecimal received = paymentOrders
                .findByReferenceTypeAndReferenceId(order.getReferenceType(), order.getReferenceId()).stream()
                .filter(o -> order.getCommunityId().equals(o.getCommunityId()))
                .filter(o -> o.getStatus() == PaymentOrderStatus.SUCCESS
                        || o.getStatus() == PaymentOrderStatus.PARTIALLY_REFUNDED)
                .map(o -> o.getRefundedAmount() == null ? o.getAmount() : o.getAmount().subtract(o.getRefundedAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return received.compareTo(price) >= 0;
    }

    private static boolean in(Community community, Long communityId) {
        return community != null && communityId.equals(community.getId());
    }

    private static Long idOf(AppUser user) {
        return user == null ? null : user.getId();
    }

    private static boolean closed(ResourceBooking booking) {
        return booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REJECTED;
    }
}
