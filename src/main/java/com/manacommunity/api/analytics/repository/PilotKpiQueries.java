package com.manacommunity.api.analytics.repository;

import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.fresh.dispatch.model.SettlementStatus;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads the pilot figures of one community from the records the server keeps itself (payments, bookings, orders,
 * tickets and settlements). Usage events are not used: anybody can post them, and only the web app sends them.
 */
@Repository
public class PilotKpiQueries {

    /** The server runs, and stores its local date-times, in this zone. */
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    /** Money that reached us and was not, or not fully, given back. */
    public static final Set<PaymentOrderStatus> KEPT = Set.of(PaymentOrderStatus.SUCCESS, PaymentOrderStatus.PARTIALLY_REFUNDED);

    /** Cash and wallet payments cost no payment-company fee. */
    private static final Set<PaymentGateway> WITHOUT_GATEWAY_FEE = Set.of(PaymentGateway.MANUAL, PaymentGateway.MANA_PAY);

    @PersistenceContext
    private EntityManager em;

    /** First day and last day, both included. */
    public record Period(LocalDate first, LocalDate last) {
        LocalDateTime start() { return first.atStartOfDay(); }
        LocalDateTime end() { return last.plusDays(1).atStartOfDay(); }
        OffsetDateTime startAt() { return start().atZone(ZONE).toOffsetDateTime(); }
        OffsetDateTime endAt() { return end().atZone(ZONE).toOffsetDateTime(); }
        public long days() { return last.toEpochDay() - first.toEpochDay() + 1; }
    }

    /** {@code value} is net of refunds; {@code onlineValue} is what the payment companies charged their fee on. */
    public record PaymentTotals(PaymentReferenceType type, PaymentOrderStatus status, long count,
                                BigDecimal value, BigDecimal onlineValue, BigDecimal convenienceFees) { }

    public record ModuleUser(PaymentReferenceType type, Long userId) { }

    /** Bookings or orders one person made. */
    public record UserCount(Long userId, long count) { }

    public record SellerOrder(Long orderId, String vendorId, String vendorName, Long sellerId, String sellerName,
                              CommerceOrderStatus status, LocalDate promisedOn, LocalDateTime deliveredAt) { }

    public record ProviderBooking(Long providerId, String providerName, String status, LocalDate promisedOn,
                                  LocalDateTime completedAt) { }

    public record TicketTimes(Long ticketId, LocalDateTime createdAt, LocalDateTime resolvedAt) { }

    public record TicketReply(Long ticketId, LocalDateTime firstReplyAt) { }

    /** {@code count} tells "nothing was settled yet" from "settled, and the commission was zero". */
    public record CommissionTotal(long count, BigDecimal amount) { }

    public Set<Long> newResidentIds(Long communityId, Period period) {
        return new HashSet<>(em.createQuery("""
                SELECT u.id FROM AppUser u WHERE u.community.id = :communityId
                AND u.createdAt >= :start AND u.createdAt < :end""", Long.class)
                .setParameter("communityId", communityId)
                .setParameter("start", period.start()).setParameter("end", period.end())
                .getResultList());
    }

    public List<PaymentTotals> paymentTotals(Long communityId, Period period) {
        return em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$PaymentTotals(
                    p.referenceType, p.status, COUNT(p), SUM(p.amount - p.refundedAmount),
                    SUM(CASE WHEN p.gateway IN :noFee THEN 0 ELSE p.amount + p.convenienceFeeAmount END),
                    SUM(p.convenienceFeeAmount))
                FROM PaymentOrder p WHERE p.communityId = :communityId
                AND p.createdAt >= :start AND p.createdAt < :end
                GROUP BY p.referenceType, p.status""", PaymentTotals.class)
                .setParameter("noFee", WITHOUT_GATEWAY_FEE)
                .setParameter("communityId", communityId)
                .setParameter("start", period.startAt()).setParameter("end", period.endAt())
                .getResultList();
    }

    public List<ModuleUser> payers(Long communityId, Period period) {
        return em.createQuery("""
                SELECT DISTINCT new com.manacommunity.api.analytics.repository.PilotKpiQueries$ModuleUser(
                    p.referenceType, p.payerUserId)
                FROM PaymentOrder p WHERE p.communityId = :communityId AND p.status IN :kept
                AND p.createdAt >= :start AND p.createdAt < :end""", ModuleUser.class)
                .setParameter("communityId", communityId).setParameter("kept", KEPT)
                .setParameter("start", period.startAt()).setParameter("end", period.endAt())
                .getResultList();
    }

    /** How many different bookings of these kinds had a payment in one of these states. */
    public long bookingsWithPayment(Long communityId, Period period, PaymentReferenceType type,
                                    Collection<PaymentOrderStatus> statuses) {
        return em.createQuery("""
                SELECT COUNT(DISTINCT p.referenceId) FROM PaymentOrder p
                WHERE p.communityId = :communityId AND p.referenceType = :type AND p.status IN :statuses
                AND p.createdAt >= :start AND p.createdAt < :end""", Long.class)
                .setParameter("communityId", communityId).setParameter("type", type).setParameter("statuses", statuses)
                .setParameter("start", period.startAt()).setParameter("end", period.endAt())
                .getSingleResult();
    }

    public List<UserCount> facilityBookings(Long communityId, Period period) {
        return em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$UserCount(b.bookedBy.id, COUNT(b))
                FROM ResourceBooking b WHERE b.community.id = :communityId AND b.status NOT IN :dropped
                AND b.createdAt >= :start AND b.createdAt < :end GROUP BY b.bookedBy.id""", UserCount.class)
                .setParameter("communityId", communityId)
                .setParameter("dropped", Set.of(BookingStatus.CANCELLED, BookingStatus.REJECTED))
                .setParameter("start", period.start()).setParameter("end", period.end())
                .getResultList();
    }

    /** Orders not yet paid (PENDING) are not orders the seller has received. */
    public List<UserCount> marketplaceOrders(Long communityId, Period period) {
        return em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$UserCount(o.buyer.id, COUNT(o))
                FROM CommerceOrder o WHERE o.community.id = :communityId AND o.status NOT IN :dropped
                AND o.createdAt >= :start AND o.createdAt < :end GROUP BY o.buyer.id""", UserCount.class)
                .setParameter("communityId", communityId)
                .setParameter("dropped", Set.of(CommerceOrderStatus.PENDING, CommerceOrderStatus.CANCELLED,
                        CommerceOrderStatus.REFUNDED))
                .setParameter("start", period.start()).setParameter("end", period.end())
                .getResultList();
    }

    /** Home services has two booking tables; the second one stores its status as a database enum. */
    public List<UserCount> homeServiceBookings(Long communityId, Period period) {
        List<UserCount> bookings = new java.util.ArrayList<>(em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$UserCount(b.residentUserId, COUNT(b))
                FROM HomeServiceBooking b WHERE b.communityId = :communityId AND b.status NOT IN ('CANCELLED', 'REJECTED')
                AND b.createdAt >= :start AND b.createdAt < :end GROUP BY b.residentUserId""", UserCount.class)
                .setParameter("communityId", communityId)
                .setParameter("start", period.start()).setParameter("end", period.end())
                .getResultList());
        List<Object[]> dispatched = em.createQuery("""
                SELECT b.userId, b.status, COUNT(b) FROM HsBooking b WHERE b.communityId = :communityId
                AND b.createdAt >= :start AND b.createdAt < :end GROUP BY b.userId, b.status""", Object[].class)
                .setParameter("communityId", communityId)
                .setParameter("start", period.startAt().toInstant()).setParameter("end", period.endAt().toInstant())
                .getResultList();
        for (Object[] row : dispatched) {
            if (!"CANCELLED".equals(row[1])) {
                bookings.add(new UserCount((Long) row[0], (Long) row[2]));
            }
        }
        return bookings;
    }

    public List<SellerOrder> sellerOrders(Long communityId, Period period) {
        return em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$SellerOrder(
                    o.id, o.vendorId, o.vendorName, s.id, s.fullName, o.status, o.estimatedDeliveryDate, o.actualDeliveryAt)
                FROM CommerceOrder o LEFT JOIN o.seller s
                WHERE o.community.id = :communityId AND o.status <> :unpaid
                AND o.createdAt >= :start AND o.createdAt < :end""", SellerOrder.class)
                .setParameter("communityId", communityId).setParameter("unpaid", CommerceOrderStatus.PENDING)
                .setParameter("start", period.start()).setParameter("end", period.end())
                .getResultList();
    }

    public Set<Long> disputedOrderIds(Long communityId, Period period) {
        return new HashSet<>(em.createQuery("""
                SELECT DISTINCT d.order.id FROM CommerceDispute d WHERE d.order.community.id = :communityId
                AND d.order.createdAt >= :start AND d.order.createdAt < :end""", Long.class)
                .setParameter("communityId", communityId)
                .setParameter("start", period.start()).setParameter("end", period.end())
                .getResultList());
    }

    public List<ProviderBooking> providerBookings(Long communityId, Period period) {
        return em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$ProviderBooking(
                    p.id, p.name, b.status, b.scheduledDate, b.completedAt)
                FROM HomeServiceBooking b JOIN b.provider p WHERE b.communityId = :communityId
                AND b.createdAt >= :start AND b.createdAt < :end""", ProviderBooking.class)
                .setParameter("communityId", communityId)
                .setParameter("start", period.start()).setParameter("end", period.end())
                .getResultList();
    }

    public List<TicketTimes> tickets(Long communityId, Period period) {
        return em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$TicketTimes(
                    t.id, t.createdAt, t.resolvedAt)
                FROM Ticket t WHERE t.community.id = :communityId
                AND t.createdAt >= :start AND t.createdAt < :end""", TicketTimes.class)
                .setParameter("communityId", communityId)
                .setParameter("start", period.start()).setParameter("end", period.end())
                .getResultList();
    }

    /** The first comment on each ticket by somebody other than the resident who raised it. */
    public List<TicketReply> firstReplies(Long communityId, Period period) {
        return em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$TicketReply(t.id, MIN(c.createdAt))
                FROM TicketComment c JOIN c.ticket t WHERE t.community.id = :communityId
                AND c.author.id <> t.raisedBy.id
                AND t.createdAt >= :start AND t.createdAt < :end GROUP BY t.id""", TicketReply.class)
                .setParameter("communityId", communityId)
                .setParameter("start", period.start()).setParameter("end", period.end())
                .getResultList();
    }

    /** Commission actually charged in seller settlements whose last day falls in the period. */
    public CommissionTotal settledCommission(Long communityId, Period period) {
        // Marketplace settlements store the first moment after their last day, in UTC.
        CommissionTotal marketplace = em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$CommissionTotal(
                    COUNT(s), COALESCE(SUM(s.platformFee), 0))
                FROM CommerceSettlement s WHERE s.community.id = :communityId
                AND s.status NOT IN ('FAILED', 'CANCELLED', 'REJECTED')
                AND s.cycleEndDate > :start AND s.cycleEndDate <= :end""", CommissionTotal.class)
                .setParameter("communityId", communityId)
                .setParameter("start", period.start().toInstant(ZoneOffset.UTC))
                .setParameter("end", period.end().toInstant(ZoneOffset.UTC))
                .getSingleResult();
        CommissionTotal fresh = em.createQuery("""
                SELECT new com.manacommunity.api.analytics.repository.PilotKpiQueries$CommissionTotal(
                    COUNT(s), COALESCE(SUM(s.manaCommissionAmount), 0))
                FROM FreshVendorSettlement s WHERE s.vendor.community.id = :communityId AND s.status <> :failed
                AND s.settlementPeriodEnd BETWEEN :first AND :last""", CommissionTotal.class)
                .setParameter("communityId", communityId).setParameter("failed", SettlementStatus.FAILED)
                .setParameter("first", period.first()).setParameter("last", period.last())
                .getSingleResult();
        return new CommissionTotal(marketplace.count() + fresh.count(), marketplace.amount().add(fresh.amount()));
    }
}
