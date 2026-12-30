package com.manacommunity.api.analytics;

import com.manacommunity.api.ManaCommunityServiceApplication;
import com.manacommunity.api.analytics.dto.PilotKpisResponse;
import com.manacommunity.api.analytics.dto.PilotKpisResponse.ModuleKpiDto;
import com.manacommunity.api.analytics.dto.PilotKpisResponse.VendorKpiDto;
import com.manacommunity.api.analytics.repository.PilotKpiQueries;
import com.manacommunity.api.analytics.service.PilotKpiService;
import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.commerce.core.model.CommerceChannel;
import com.manacommunity.api.commerce.core.model.CommerceDispute;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.model.CommerceSettlement;
import com.manacommunity.api.commerce.core.model.CommerceSubscription;
import com.manacommunity.api.fresh.dispatch.model.FreshVendorSettlement;
import com.manacommunity.api.fresh.dispatch.model.SettlementStatus;
import com.manacommunity.api.helpdesk.entity.Ticket;
import com.manacommunity.api.helpdesk.entity.TicketComment;
import com.manacommunity.api.homeservices.entity.HomeServiceBooking;
import com.manacommunity.api.homeservices.entity.HomeServiceCategory;
import com.manacommunity.api.homeservices.entity.HomeServiceProvider;
import com.manacommunity.api.homeservices.entity.HsBooking;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.vendor.entity.VmsVendor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static com.manacommunity.api.payments.model.PaymentOrderStatus.*;
import static com.manacommunity.api.payments.model.PaymentReferenceType.*;
import static org.assertj.core.api.Assertions.assertThat;

/** The pilot figures on a real database: counted from records, and empty when there are none. */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = ManaCommunityServiceApplication.class)
@Import({PilotKpiService.class, PilotKpiQueries.class})
@DisplayName("PilotKpiService")
class PilotKpiServiceTest {

    private static final LocalDate TO = LocalDate.now();
    private static final LocalDate FROM = TO.minusDays(29);
    private static final LocalDateTime LONG_AGO = FROM.minusDays(40).atTime(10, 0);

    @Autowired private PilotKpiService service;
    @Autowired private TestEntityManager em;

    private long next = 1;
    private Community society;
    private Community other;
    private AppUser old;
    private AppUser fresh;
    private AppUser staff;

    @BeforeEach
    void setUp() {
        society = society("PKPIA");
        other = society("PKPIB");
        old = person("old", society);
        staff = person("staff", society);
        joinedLongAgo(old);
        joinedLongAgo(staff);
        fresh = person("fresh", society);
    }

    @Test
    void aCommunityWithoutActivityShowsNoInventedFigures() {
        PilotKpisResponse k = figures();

        assertThat(k.getActiveResidents()).isEqualTo(3);
        assertThat(k.getSignups()).isEqualTo(1);
        assertThat(k.getActivatedResidents()).isZero();
        assertThat(k.getVendors()).isEmpty();
        assertThat(k.getSupport().getTickets()).isZero();
        assertThat(k.getSupport().getAvgFirstResponseHours()).isNull();
        assertThat(k.getSupport().getAvgResolutionHours()).isNull();
        assertThat(k.getRevenue().getGmv()).isEqualByComparingTo("0");
        assertThat(k.getRevenue().getCommission()).isNull();
        assertThat(module(k, MARKETPLACE_ORDER).getRevenue()).isNull();
        assertThat(k.getModules()).allSatisfy(m -> {
            assertThat(m.getActiveUsers()).isZero();
            assertThat(m.getCost()).isEqualByComparingTo("0");
        });
    }

    @Test
    void countsPaymentsByWhatHappenedToThem() {
        payment(AMENITY_BOOKING, 1, old, "1000", SUCCESS);
        payment(AMENITY_BOOKING, 2, fresh, "500", FAILED);
        payment(AMENITY_BOOKING, 2, fresh, "500", SUCCESS);
        payment(AMENITY_BOOKING, 3, old, "700", EXPIRED);
        PaymentOrder partly = payment(MAINTENANCE_BILL, 9, old, "400", PARTIALLY_REFUNDED);
        partly.setRefundedAmount(new BigDecimal("100"));
        payment(EVENT_REGISTRATION, 5, old, "250", REFUNDED);
        payment(MANA_PAY_TOPUP, 6, old, "5000", SUCCESS);
        before(payment(AMENITY_BOOKING, 7, old, "9999", SUCCESS));
        paymentIn(other, AMENITY_BOOKING, 8, old, "8888", SUCCESS);

        PilotKpisResponse k = figures();

        assertThat(k.getTransactions().getPaymentsStarted()).isEqualTo(7);
        assertThat(k.getTransactions().getPaymentsSucceeded()).isEqualTo(5);
        assertThat(k.getTransactions().getPaymentsFailed()).isEqualTo(1);
        assertThat(k.getTransactions().getBookingsWithPaymentStarted()).isEqualTo(3);
        assertThat(k.getTransactions().getBookingsPaid()).isEqualTo(2);
        assertThat(k.getRevenue().getGmv()).as("without the wallet top-up and the refunds").isEqualByComparingTo("1800");
        assertThat(k.getActivatedResidents()).as("only the new resident").isEqualTo(1);
        assertThat(k.getModules()).noneMatch(m -> m.getModule().equals("MANA_PAY_TOPUP"));
    }

    @Test
    void aModuleEarnsItsFeesNotItsSales() {
        PaymentOrder online = payment(AMENITY_BOOKING, 1, old, "1000", SUCCESS);
        online.setConvenienceFeeAmount(new BigDecimal("50"));
        PaymentOrder cash = payment(AMENITY_BOOKING, 2, old, "600", SUCCESS, PaymentGateway.MANUAL);
        facilityBooking(old, BookingStatus.CONFIRMED);
        facilityBooking(old, BookingStatus.COMPLETED);
        facilityBooking(fresh, BookingStatus.CONFIRMED);
        facilityBooking(staff, BookingStatus.CANCELLED);
        assertThat(cash.getId()).isNotNull();

        ModuleKpiDto m = module(figures(), AMENITY_BOOKING);

        assertThat(m.getActiveUsers()).as("the payer also booked, and counts once").isEqualTo(2);
        assertThat(m.getOrderCount()).isEqualTo(3);
        assertThat(m.getOrderValue()).isEqualByComparingTo("1600");
        assertThat(m.getRevenue()).isEqualByComparingTo("50");
        assertThat(m.getCost()).as("2% of the 1050 paid online, and 2 rupees for each booking").isEqualByComparingTo("27");

        em.flush();
        PilotKpisResponse own = service.getPilotKpis(society.getId(), FROM, TO, 0.01, 1.0, 300.0);
        assertThat(module(own, AMENITY_BOOKING).getCost()).as("30 days of hosting").isEqualByComparingTo("313.5");
        assertThat(own.getCostCalibration().getGatewayMdrRate()).isEqualTo(0.01);
    }

    @Test
    void commissionIsWhatSettlementsCharged() {
        settlement(society, "120", "PAID", TO);
        settlement(society, "999", "PAID", TO.plusDays(1));
        settlement(society, "999", "PAID", FROM.minusDays(1));
        settlement(society, "30", "PENDING", FROM);
        settlement(other, "777", "PAID", TO);
        freshSettlement("45", SettlementStatus.PROCESSED);
        freshSettlement("500", SettlementStatus.FAILED);

        PilotKpisResponse k = figures();

        assertThat(k.getRevenue().getCommission()).isEqualByComparingTo("195");
        assertThat(module(k, MARKETPLACE_ORDER).getRevenue()).isEqualByComparingTo("195");
    }

    @Test
    void measuresSellersOnTheirOwnOrders() {
        AppUser seller = person("seller", society);
        order(seller, CommerceOrderStatus.DELIVERED, TO.minusDays(2), TO.minusDays(2));
        CommerceOrder late = order(seller, CommerceOrderStatus.DELIVERED, TO.minusDays(3), TO.minusDays(1));
        order(seller, CommerceOrderStatus.CANCELLED, null, null);
        order(seller, CommerceOrderStatus.CONFIRMED, null, null);
        order(seller, CommerceOrderStatus.PENDING, null, null);
        em.persist(CommerceDispute.builder().disputeCode("D-" + next++).order(late).user(old)
                .channel(late.getChannel()).reason("LATE").description("Late").requestedResolution("REFUND").build());

        PilotKpisResponse k = figures();

        assertThat(k.getVendors()).hasSize(1);
        VendorKpiDto v = k.getVendors().get(0);
        assertThat(v.getName()).isEqualTo(seller.getFullName());
        assertThat(v.getOrders()).as("an unpaid order has not reached the seller").isEqualTo(4);
        assertThat(v.getOnTimeRate()).isEqualTo(0.5);
        assertThat(v.getCancellationRate()).isEqualTo(0.25);
        assertThat(v.getDisputeRate()).isEqualTo(0.25);
        assertThat(v.getAcceptanceRate()).as("sellers cannot refuse an order").isNull();
        assertThat(module(k, MARKETPLACE_ORDER).getOrderCount()).isEqualTo(3);
    }

    @Test
    void measuresHomeServiceProvidersOnTheirBookings() {
        HomeServiceCategory category = em.persist(HomeServiceCategory.builder().name("Plumbing " + next++).build());
        HomeServiceProvider provider = em.persist(HomeServiceProvider.builder().communityId(society.getId())
                .name("Asha Repairs").phone("90000").category(category).build());
        homeBooking(provider, "COMPLETED", TO.atTime(9, 0));
        homeBooking(provider, "COMPLETED", TO.plusDays(1).atTime(9, 0));
        homeBooking(provider, "CONFIRMED", null);
        homeBooking(provider, "REJECTED", null);
        homeBooking(provider, "REQUESTED", null);
        HsBooking second = new HsBooking();
        second.setCommunityId(society.getId());
        second.setUserId(fresh.getId());
        second.setCategory("PLUMBING");
        second.setBookingType("SCHEDULED");
        second.setStatus("PENDING");
        second.setCreatedAt(java.time.Instant.now());
        em.persist(second);

        PilotKpisResponse k = figures();

        VendorKpiDto v = k.getVendors().get(0);
        assertThat(v.getName()).isEqualTo("Asha Repairs");
        assertThat(v.getOrders()).isEqualTo(5);
        assertThat(v.getAcceptanceRate()).as("the unanswered request does not count").isEqualTo(0.75);
        assertThat(v.getOnTimeRate()).isEqualTo(0.5);
        assertThat(v.getDisputeRate()).isNull();
        assertThat(module(k, HOME_SERVICE).getOrderCount()).isEqualTo(5);
        assertThat(module(k, HOME_SERVICE).getActiveUsers()).isEqualTo(2);
    }

    @Test
    void measuresHowFastTicketsAreAnsweredAndResolved() {
        LocalDateTime raised = TO.minusDays(2).atTime(10, 0);
        Ticket answered = ticket(society, raised, raised.plusHours(6));
        comment(answered, old, raised.plusMinutes(5));
        comment(answered, staff, raised.plusHours(2));
        comment(answered, staff, raised.plusHours(5));
        ticket(society, raised, null);
        ticket(society, LONG_AGO, LONG_AGO.plusHours(90));
        ticket(other, raised, raised.plusHours(50));

        PilotKpisResponse k = figures();

        assertThat(k.getSupport().getTickets()).isEqualTo(2);
        assertThat(k.getSupport().getAvgFirstResponseHours()).as("the resident's own comment is no answer").isEqualTo(2.0);
        assertThat(k.getSupport().getAvgResolutionHours()).isEqualTo(6.0);
    }

    @Test
    void subscriptionsAreWorthWhatTheyBringInAMonth() {
        subscription("ACTIVE", "MONTHLY", "100", null, 0, LocalDateTime.now());
        subscription("ACTIVE", "WEEKLY", "12", null, 0, LocalDateTime.now());
        subscription("CANCELLED", "WEEKLY", "10", null, 2, LocalDateTime.now());
        subscription("CANCELLED", "WEEKLY", "10", 4, 4, LocalDateTime.now());
        subscription("CANCELLED", "WEEKLY", "10", null, 2, LONG_AGO);

        PilotKpisResponse k = figures();

        assertThat(k.getRevenue().getSubscriptionMrr()).isEqualByComparingTo("152");
        assertThat(k.getRevenue().getSubscribers()).isEqualTo(2);
        assertThat(k.getRevenue().getChurnedSubscribers()).as("finished and earlier ones did not leave now").isEqualTo(1);
    }

    // ── Records ──────────────────────────────────────────────────────────────

    private PilotKpisResponse figures() {
        em.flush();
        em.clear();
        return service.getPilotKpis(society.getId(), FROM, TO);
    }

    private static ModuleKpiDto module(PilotKpisResponse k, PaymentReferenceType type) {
        return k.getModules().stream().filter(m -> m.getModule().equals(type.name())).findFirst().orElseThrow();
    }

    private Community society(String code) {
        Community community = TestDataBuilder.community(null, code);
        community.setName(code);
        return em.persist(community);
    }

    private AppUser person(String name, Community community) {
        AppUser user = TestDataBuilder.appUser(null, name + community.getName() + "@test.com", "MEMBER");
        user.setCommunity(community);
        user.setPhone(String.valueOf(9_100_000_000L + next++));
        return em.persist(user);
    }

    private void joinedLongAgo(AppUser user) {
        em.flush();
        em.getEntityManager().createQuery("UPDATE AppUser u SET u.createdAt = :at WHERE u.id = :id")
                .setParameter("at", LONG_AGO).setParameter("id", user.getId()).executeUpdate();
    }

    private void before(PaymentOrder order) {
        em.flush();
        em.getEntityManager().createQuery("UPDATE PaymentOrder p SET p.createdAt = :at WHERE p.id = :id")
                .setParameter("at", OffsetDateTime.now().minusDays(60)).setParameter("id", order.getId()).executeUpdate();
    }

    private PaymentOrder payment(PaymentReferenceType type, long ref, AppUser payer, String amount, PaymentOrderStatus status) {
        return payment(type, ref, payer, amount, status, PaymentGateway.CASHFREE);
    }

    private PaymentOrder payment(PaymentReferenceType type, long ref, AppUser payer, String amount,
                                 PaymentOrderStatus status, PaymentGateway gateway) {
        return save(society, type, ref, payer, amount, status, gateway);
    }

    private void paymentIn(Community community, PaymentReferenceType type, long ref, AppUser payer, String amount,
                           PaymentOrderStatus status) {
        save(community, type, ref, payer, amount, status, PaymentGateway.CASHFREE);
    }

    private PaymentOrder save(Community community, PaymentReferenceType type, long ref, AppUser payer, String amount,
                              PaymentOrderStatus status, PaymentGateway gateway) {
        return em.persist(PaymentOrder.builder().communityId(community.getId()).idempotencyKey("pilot-" + next++)
                .gateway(gateway).referenceType(type).referenceId(ref).payerUserId(payer.getId())
                .amount(new BigDecimal(amount)).status(status).build());
    }

    private void facilityBooking(AppUser by, BookingStatus status) {
        Resource hall = em.persist(Resource.builder().name("Hall " + next).community(society).build());
        ResourceBooking booking = ResourceBooking.builder().bookingNumber("PB-" + next++).resource(hall).bookedBy(by)
                .bookingDate(TO).startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(10, 0)).status(status)
                .community(society).build();
        em.persist(booking);
    }

    private CommerceOrder order(AppUser seller, CommerceOrderStatus status, LocalDate promised, LocalDate delivered) {
        return em.persist(CommerceOrder.builder().orderNumber("PO-" + next++).channel(CommerceChannel.MARKETPLACE)
                .buyer(old).seller(seller).community(society).status(status)
                .subtotalAmount(BigDecimal.TEN).totalAmount(BigDecimal.TEN).estimatedDeliveryDate(promised)
                .actualDeliveryAt(delivered == null ? null : delivered.atTime(18, 0)).build());
    }

    private void homeBooking(HomeServiceProvider provider, String status, LocalDateTime completed) {
        em.persist(HomeServiceBooking.builder().communityId(society.getId()).residentUserId(old.getId()).provider(provider)
                .scheduledDate(TO).status(status).completedAt(completed).build());
    }

    private void settlement(Community community, String fee, String status, LocalDate lastDay) {
        em.persist(CommerceSettlement.builder().settlementNumber("S-" + next++).community(community).vendorId("v")
                .cycleStartDate(lastDay.minusDays(6).atStartOfDay(ZoneOffset.UTC).toInstant())
                .cycleEndDate(lastDay.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant())
                .platformFee(new BigDecimal(fee)).status(status).build());
    }

    private void freshSettlement(String commission, SettlementStatus status) {
        VmsVendor vendor = em.persist(VmsVendor.builder().businessName("Farm " + next).community(society).build());
        em.persist(FreshVendorSettlement.builder().settlementReference("F-" + next++).vendor(vendor)
                .settlementPeriodStart(FROM).settlementPeriodEnd(TO).manaCommissionAmount(new BigDecimal(commission))
                .status(status).build());
    }

    private Ticket ticket(Community community, LocalDateTime raised, LocalDateTime resolved) {
        Ticket ticket = Ticket.builder().ticketNumber("PT-" + next++).subject("Tap").description("Leaks")
                .raisedBy(old).community(community).resolvedAt(resolved).build();
        ticket.setCreatedAt(raised);
        return em.persist(ticket);
    }

    private void comment(Ticket ticket, AppUser author, LocalDateTime at) {
        TicketComment comment = em.persist(TicketComment.builder().ticket(ticket).author(author).message("Note").build());
        em.flush();
        em.getEntityManager().createQuery("UPDATE TicketComment c SET c.createdAt = :at WHERE c.id = :id")
                .setParameter("at", at).setParameter("id", comment.getId()).executeUpdate();
    }

    private void subscription(String status, String frequency, String price, Integer total, int done, LocalDateTime changed) {
        em.persist(CommerceSubscription.builder().subscriptionCode("SUB-" + next++).community(society).customerUser(old)
                .productName("Milk").unitPrice(new BigDecimal(price)).frequency(frequency).status(status)
                .nextRunDate(TO).totalCycles(total).completedCycles(done).updatedAt(changed).build());
    }
}
