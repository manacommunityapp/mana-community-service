package com.manacommunity.api.analytics.service;

import com.manacommunity.api.analytics.dto.PilotKpisResponse;
import com.manacommunity.api.analytics.repository.PilotKpiQueries;
import com.manacommunity.api.analytics.repository.PilotKpiQueries.CommissionTotal;
import com.manacommunity.api.analytics.repository.PilotKpiQueries.PaymentTotals;
import com.manacommunity.api.analytics.repository.PilotKpiQueries.Period;
import com.manacommunity.api.analytics.repository.PilotKpiQueries.ProviderBooking;
import com.manacommunity.api.analytics.repository.PilotKpiQueries.SellerOrder;
import com.manacommunity.api.analytics.repository.PilotKpiQueries.TicketTimes;
import com.manacommunity.api.analytics.repository.PilotKpiQueries.UserCount;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.model.CommerceSubscription;
import com.manacommunity.api.commerce.core.repository.CommerceSubscriptionRepository;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.manacommunity.api.payments.model.PaymentReferenceType.*;

/**
 * Pilot figures of one community. Every figure is counted from stored records; one that cannot be known is null,
 * never a typical value, because modules are expanded or stopped on what this returns.
 */
@Service
@RequiredArgsConstructor
public class PilotKpiService {

    private static final int VENDORS_SHOWN = 20;

    /** Always listed, so that a module nobody used shows as unused instead of missing. */
    private static final Set<PaymentReferenceType> PILOT_MODULES = EnumSet.of(AMENITY_BOOKING, MAINTENANCE_BILL,
            HOME_SERVICE, MARKETPLACE_ORDER, FOOD_ORDER, FOOD_GROCERY_ORDER, SPORTS_REGISTRATION, EVENT_REGISTRATION);

    private static final Set<PaymentReferenceType> BOOKINGS =
            EnumSet.of(AMENITY_BOOKING, HOME_SERVICE, MARKETPLACE_ORDER);

    /** The payment went through, whatever was refunded afterwards. */
    private static final Set<PaymentOrderStatus> SUCCEEDED = EnumSet.of(PaymentOrderStatus.SUCCESS,
            PaymentOrderStatus.REFUND_PENDING, PaymentOrderStatus.PARTIALLY_REFUNDED, PaymentOrderStatus.REFUNDED);

    private static final Set<CommerceOrderStatus> CANCELLED_ORDERS =
            EnumSet.of(CommerceOrderStatus.CANCELLED, CommerceOrderStatus.REFUNDED);

    private static final Set<String> ACCEPTED_BOOKINGS = Set.of("CONFIRMED", "IN_PROGRESS", "COMPLETED");

    private final PilotKpiQueries queries;
    private final CommerceSubscriptionRepository subscriptionRepo;
    private final AppUserRepository appUserRepo;

    @Transactional(readOnly = true)
    public PilotKpisResponse getPilotKpis(Long communityId, LocalDate from, LocalDate to) {
        return getPilotKpis(communityId, from, to, null, null, null);
    }

    @Transactional(readOnly = true)
    public PilotKpisResponse getPilotKpis(
            Long communityId,
            LocalDate from,
            LocalDate to,
            Double gatewayMdrRate,
            Double perTxnFixedCost,
            Double moduleHostingAllocation) {

        Objects.requireNonNull(communityId, "communityId");
        Period period = new Period(from, to);
        CostModel costs = new CostModel(
                orDefault(gatewayMdrRate, "0.02"), orDefault(perTxnFixedCost, "2"), orDefault(moduleHostingAllocation, "0"));

        List<PaymentTotals> payments = queries.paymentTotals(communityId, period);
        CommissionTotal settled = queries.settledCommission(communityId, period);
        BigDecimal commission = settled.count() == 0 ? null : settled.amount();

        Map<PaymentReferenceType, List<UserCount>> records = new EnumMap<>(PaymentReferenceType.class);
        records.put(AMENITY_BOOKING, queries.facilityBookings(communityId, period));
        records.put(HOME_SERVICE, queries.homeServiceBookings(communityId, period));
        records.put(MARKETPLACE_ORDER, queries.marketplaceOrders(communityId, period));

        Map<PaymentReferenceType, Set<Long>> users = new EnumMap<>(PaymentReferenceType.class);
        queries.payers(communityId, period).forEach(p ->
                users.computeIfAbsent(p.type(), k -> new HashSet<>()).add(p.userId()));
        records.forEach((type, rows) -> rows.forEach(r ->
                users.computeIfAbsent(type, k -> new HashSet<>()).add(r.userId())));

        Set<Long> newResidents = queries.newResidentIds(communityId, period);
        long activated = users.values().stream().flatMap(Set::stream).distinct().filter(newResidents::contains).count();

        PilotKpisResponse.TransactionsKpiDto transactions = transactions(communityId, period, payments, records);

        return PilotKpisResponse.builder()
                .activeResidents(appUserRepo.countByCommunityIdAndIsActiveTrue(communityId))
                .signups(newResidents.size())
                .activatedResidents(activated)
                .funnel(List.of(
                        new PilotKpisResponse.FunnelStageDto("New residents", newResidents.size()),
                        new PilotKpisResponse.FunnelStageDto("New residents who booked, ordered or paid", activated),
                        new PilotKpisResponse.FunnelStageDto("Bookings and orders", transactions.getBookingsCreated()),
                        new PilotKpisResponse.FunnelStageDto("Payments started", transactions.getPaymentsStarted()),
                        new PilotKpisResponse.FunnelStageDto("Payments succeeded", transactions.getPaymentsSucceeded())))
                .transactions(transactions)
                .vendors(vendors(communityId, period))
                .support(support(communityId, period))
                .revenue(revenue(communityId, period, payments, commission))
                .modules(modules(payments, records, users, commission, costs, period))
                .costCalibration(PilotKpisResponse.CostCalibrationDto.builder()
                        .gatewayMdrRate(costs.gatewayRate().doubleValue())
                        .perTxnFixedCost(costs.perTransaction().doubleValue())
                        .moduleHostingAllocation(costs.hostingPerMonth().doubleValue())
                        .build())
                .build();
    }

    private PilotKpisResponse.TransactionsKpiDto transactions(Long communityId, Period period, List<PaymentTotals> payments,
                                                              Map<PaymentReferenceType, List<UserCount>> records) {
        long payable = 0;
        long paid = 0;
        for (PaymentReferenceType type : BOOKINGS) {
            payable += queries.bookingsWithPayment(communityId, period, type, EnumSet.allOf(PaymentOrderStatus.class));
            paid += queries.bookingsWithPayment(communityId, period, type, SUCCEEDED);
        }
        return PilotKpisResponse.TransactionsKpiDto.builder()
                .bookingsCreated(records.values().stream().mapToLong(PilotKpiService::sum).sum())
                .paymentsStarted(count(payments, p -> true))
                .paymentsSucceeded(count(payments, p -> SUCCEEDED.contains(p.status())))
                .paymentsFailed(count(payments, p -> p.status() == PaymentOrderStatus.FAILED))
                .bookingsWithPaymentStarted(payable)
                .bookingsPaid(paid)
                .build();
    }

    // ── Vendors ──────────────────────────────────────────────────────────────

    private List<PilotKpisResponse.VendorKpiDto> vendors(Long communityId, Period period) {
        List<PilotKpisResponse.VendorKpiDto> rows = new ArrayList<>();

        Set<Long> disputed = queries.disputedOrderIds(communityId, period);
        Map<String, List<SellerOrder>> bySeller = queries.sellerOrders(communityId, period).stream()
                .filter(o -> o.sellerId() != null || o.vendorId() != null)
                .collect(Collectors.groupingBy(o -> o.vendorId() != null ? "vendor-" + o.vendorId() : "seller-" + o.sellerId(),
                        LinkedHashMap::new, Collectors.toList()));
        bySeller.forEach((id, orders) -> rows.add(PilotKpisResponse.VendorKpiDto.builder()
                .vendorId(id)
                .name(orders.stream().map(o -> o.vendorName() != null ? o.vendorName() : o.sellerName())
                        .filter(Objects::nonNull).findFirst().orElse(id))
                .kind("MARKETPLACE")
                .orders(orders.size())
                // Sellers cannot accept or refuse a marketplace order, so there is no rate to give.
                .acceptanceRate(null)
                .onTimeRate(rate(orders, o -> o.promisedOn() != null && o.deliveredAt() != null,
                        o -> !o.deliveredAt().toLocalDate().isAfter(o.promisedOn())))
                .cancellationRate(rate(orders, o -> true, o -> CANCELLED_ORDERS.contains(o.status())))
                .disputeRate(rate(orders, o -> true, o -> disputed.contains(o.orderId())))
                .build()));

        Map<Long, List<ProviderBooking>> byProvider = queries.providerBookings(communityId, period).stream()
                .collect(Collectors.groupingBy(ProviderBooking::providerId, LinkedHashMap::new, Collectors.toList()));
        byProvider.forEach((id, bookings) -> rows.add(PilotKpisResponse.VendorKpiDto.builder()
                .vendorId("provider-" + id)
                .name(bookings.get(0).providerName())
                .kind("HOME_SERVICE")
                .orders(bookings.size())
                .acceptanceRate(rate(bookings, b -> ACCEPTED_BOOKINGS.contains(b.status()) || "REJECTED".equals(b.status()),
                        b -> !"REJECTED".equals(b.status())))
                .onTimeRate(rate(bookings, b -> b.completedAt() != null && b.promisedOn() != null,
                        b -> !b.completedAt().toLocalDate().isAfter(b.promisedOn())))
                .cancellationRate(rate(bookings, b -> true, b -> "CANCELLED".equals(b.status())))
                // Home service bookings have no dispute record.
                .disputeRate(null)
                .build()));

        rows.sort(Comparator.comparingLong(PilotKpisResponse.VendorKpiDto::getOrders).reversed()
                .thenComparing(PilotKpisResponse.VendorKpiDto::getName));
        return rows.size() > VENDORS_SHOWN ? new ArrayList<>(rows.subList(0, VENDORS_SHOWN)) : rows;
    }

    // ── Support ──────────────────────────────────────────────────────────────

    private PilotKpisResponse.SupportKpiDto support(Long communityId, Period period) {
        List<TicketTimes> tickets = queries.tickets(communityId, period);
        Map<Long, LocalDateTime> replies = queries.firstReplies(communityId, period).stream()
                .collect(Collectors.toMap(PilotKpiQueries.TicketReply::ticketId, PilotKpiQueries.TicketReply::firstReplyAt));
        return PilotKpisResponse.SupportKpiDto.builder()
                .tickets(tickets.size())
                .avgFirstResponseHours(averageHours(tickets, t -> replies.get(t.ticketId())))
                .avgResolutionHours(averageHours(tickets, TicketTimes::resolvedAt))
                .build();
    }

    private static Double averageHours(List<TicketTimes> tickets,
                                       java.util.function.Function<TicketTimes, LocalDateTime> until) {
        var hours = tickets.stream()
                .filter(t -> t.createdAt() != null && until.apply(t) != null && !until.apply(t).isBefore(t.createdAt()))
                .mapToDouble(t -> Duration.between(t.createdAt(), until.apply(t)).toSeconds() / 3600.0)
                .average();
        return hours.isPresent()
                ? BigDecimal.valueOf(hours.getAsDouble()).setScale(1, RoundingMode.HALF_UP).doubleValue() : null;
    }

    // ── Revenue ──────────────────────────────────────────────────────────────

    private PilotKpisResponse.RevenueKpiDto revenue(Long communityId, Period period, List<PaymentTotals> payments,
                                                    BigDecimal commission) {
        List<CommerceSubscription> subscriptions = subscriptionRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        List<CommerceSubscription> active = subscriptions.stream().filter(s -> "ACTIVE".equalsIgnoreCase(s.getStatus())).toList();
        BigDecimal fees = total(payments, PaymentTotals::convenienceFees);
        return PilotKpisResponse.RevenueKpiDto.builder()
                // Adding money to a wallet is not a sale; spending it is, and is counted then.
                .gmv(total(payments.stream().filter(p -> p.type() != MANA_PAY_TOPUP).toList(), PaymentTotals::value))
                .commission(commission)
                .convenienceFees(fees)
                .subscriptionMrr(active.stream().map(PilotKpiService::monthlyValue)
                        .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP))
                .subscribers(active.size())
                .churnedSubscribers(subscriptions.stream().filter(s -> stoppedDuring(s, period)).count())
                .build();
    }

    private static BigDecimal monthlyValue(CommerceSubscription s) {
        if (s.getUnitPrice() == null) return BigDecimal.ZERO;
        BigDecimal perDelivery = s.getUnitPrice().multiply(BigDecimal.valueOf(s.getQuantity() == null ? 1 : s.getQuantity()));
        int deliveriesPerYear = switch (s.getFrequency() == null ? "WEEKLY" : s.getFrequency().toUpperCase()) {
            case "DAILY" -> 365;
            case "FORTNIGHTLY" -> 26;
            case "MONTHLY" -> 12;
            default -> 52;
        };
        return perDelivery.multiply(BigDecimal.valueOf(deliveriesPerYear)).divide(BigDecimal.valueOf(12), 4, RoundingMode.HALF_UP);
    }

    /** A subscription that ran its agreed number of deliveries is also marked CANCELLED, but nobody left. */
    private static boolean stoppedDuring(CommerceSubscription s, Period period) {
        if (!"CANCELLED".equalsIgnoreCase(s.getStatus()) || s.getUpdatedAt() == null) return false;
        if (s.getTotalCycles() != null && s.getCompletedCycles() != null && s.getCompletedCycles() >= s.getTotalCycles()) return false;
        LocalDate stopped = s.getUpdatedAt().toLocalDate();
        return !stopped.isBefore(period.first()) && !stopped.isAfter(period.last());
    }

    // ── Modules ──────────────────────────────────────────────────────────────

    private List<PilotKpisResponse.ModuleKpiDto> modules(List<PaymentTotals> payments,
                                                         Map<PaymentReferenceType, List<UserCount>> records,
                                                         Map<PaymentReferenceType, Set<Long>> users,
                                                         BigDecimal commission, CostModel costs, Period period) {
        Set<PaymentReferenceType> shown = EnumSet.copyOf(PILOT_MODULES);
        shown.addAll(users.keySet());
        shown.remove(MANA_PAY_TOPUP);

        List<PilotKpisResponse.ModuleKpiDto> scorecard = new ArrayList<>();
        for (PaymentReferenceType module : shown) {
            List<PaymentTotals> own = payments.stream().filter(p -> p.type() == module).toList();
            long paid = count(own, p -> PilotKpiQueries.KEPT.contains(p.status()));
            long orders = Math.max(paid, sum(records.getOrDefault(module, List.of())));
            BigDecimal fees = total(own, PaymentTotals::convenienceFees);
            // What the platform keeps, not what residents paid. Commission is only known once sellers are settled.
            BigDecimal income = module != MARKETPLACE_ORDER ? fees : commission == null ? null : fees.add(commission);
            scorecard.add(PilotKpisResponse.ModuleKpiDto.builder()
                    .module(module.name())
                    .activeUsers(users.getOrDefault(module, Set.of()).size())
                    .orderCount(orders)
                    .orderValue(total(own, PaymentTotals::value))
                    .revenue(income)
                    .cost(costs.of(total(own, PaymentTotals::onlineValue), orders, period))
                    .build());
        }
        return scorecard;
    }

    private record CostModel(BigDecimal gatewayRate, BigDecimal perTransaction, BigDecimal hostingPerMonth) {
        BigDecimal of(BigDecimal onlineValue, long orders, Period period) {
            if (orders == 0 && onlineValue.signum() == 0) return BigDecimal.ZERO;
            return onlineValue.multiply(gatewayRate)
                    .add(perTransaction.multiply(BigDecimal.valueOf(orders)))
                    .add(hostingPerMonth.multiply(BigDecimal.valueOf(period.days())).divide(BigDecimal.valueOf(30), 4, RoundingMode.HALF_UP))
                    .setScale(2, RoundingMode.HALF_UP);
        }
    }

    // ── Small helpers ────────────────────────────────────────────────────────

    private static BigDecimal orDefault(Double value, String fallback) {
        return value != null && value >= 0 ? BigDecimal.valueOf(value) : new BigDecimal(fallback);
    }

    private static long sum(Collection<UserCount> rows) {
        return rows.stream().mapToLong(UserCount::count).sum();
    }

    private static long count(List<PaymentTotals> payments, Predicate<PaymentTotals> which) {
        return payments.stream().filter(which).mapToLong(PaymentTotals::count).sum();
    }

    /** Adds up an amount over the payments we kept. */
    private static BigDecimal total(List<PaymentTotals> payments, java.util.function.Function<PaymentTotals, BigDecimal> amount) {
        return payments.stream().filter(p -> PilotKpiQueries.KEPT.contains(p.status()))
                .map(amount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Share of the countable rows that match, or null when there is nothing to count. */
    private static <T> Double rate(List<T> rows, Predicate<T> countable, Predicate<T> matches) {
        List<T> base = rows.stream().filter(countable).toList();
        return base.isEmpty() ? null : (double) base.stream().filter(matches).count() / base.size();
    }
}
