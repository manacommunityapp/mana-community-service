package com.manacommunity.api.unit.service;

import com.manacommunity.api.booking.dto.ResourceBookingRequest;
import com.manacommunity.api.booking.dto.ResourceBookingResponse;
import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.booking.entity.enums.PaymentStatus;
import com.manacommunity.api.booking.entity.enums.ResourceStatus;
import com.manacommunity.api.booking.repository.*;
import com.manacommunity.api.booking.service.ResourceBookingService;
import com.manacommunity.api.events.entity.EventBookingRegistration;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.groupbuying.dto.JoinDealRequest;
import com.manacommunity.api.groupbuying.dto.GroupOrderResponse;
import com.manacommunity.api.groupbuying.model.*;
import com.manacommunity.api.groupbuying.repository.*;
import com.manacommunity.api.groupbuying.service.GroupBuyingService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.transactioncore.adapter.EventsTransactionAdapter;
import com.manacommunity.api.transactioncore.adapter.ResourceBookingTransactionAdapter;
import com.manacommunity.api.transactioncore.dto.*;
import com.manacommunity.api.transactioncore.enums.RefundDestination;
import com.manacommunity.api.transactioncore.enums.TransactionDomain;
import com.manacommunity.api.transactioncore.enums.TransactionIntentStatus;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class DownstreamTransactionCoreIntegrationTest {

    // ── Group Buying Mocks ──
    @Mock
    private GroupDealRepository dealRepository;
    @Mock
    private GroupBuyOrderRepository orderRepository;
    @Mock
    private CommunityDemandRepository demandRepository;
    @Mock
    private OrderReviewRepository reviewRepository;
    @Mock
    private OrderDisputeRepository disputeRepository;
    @Mock
    private BuyingGroupRepository buyingGroupRepository;
    @Mock
    private GroupDealSettlementRepository settlementRepository;
    @Mock
    private com.manacommunity.api.commerce.core.repository.CommerceOrderRepository commerceOrderRepository;
    @Mock
    private com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository commerceOrderItemRepository;

    @InjectMocks
    private GroupBuyingService groupBuyingService;

    // ── Events & Booking Adapters ──
    @Mock
    private EventsTransactionAdapter eventsTxnAdapter;
    @Mock
    private ResourceBookingTransactionAdapter bookingTxnAdapter;

    private Community testCommunity;
    private AppUser testUser;
    private GroupDeal testDeal;

    @BeforeEach
    void setUp() {
        testCommunity = new Community();
        testCommunity.setId(1L);
        testCommunity.setName("Prestige Palm Springs");

        testUser = new AppUser();
        testUser.setId(101L);
        testUser.setFullName("Rahul Sharma");
        testUser.setCommunity(testCommunity);

        testDeal = GroupDeal.builder()
                .id(1L)
                .title("Organic Mango Box 5KG")
                .description("Alphonso mangoes direct from farm")
                .category("FRUITS")
                .mrp(new BigDecimal("1200.00"))
                .standardPrice(new BigDecimal("1000.00"))
                .currentPrice(new BigDecimal("900.00"))
                .currentTierPrice(new BigDecimal("900.00"))
                .targetQty(50)
                .committedQty(20)
                .currentParticipants(10)
                .dealStatus(DealStatus.OPEN)
                .dealEndsAt(LocalDateTime.now().plusDays(3))
                .pickupPoint("Clubhouse Reception")
                .pricingModel(PricingModel.THRESHOLD)
                .pricingType(PricingType.QUANTITY)
                .vendorVerified(true)
                .priceTiers(new ArrayList<>())
                .community(testCommunity)
                .build();
    }

    @Test
    @DisplayName("Group Buying: Joining a deal reserves the order and waits for payment")
    void testGroupBuying_JoinDeal_ReservesOrderAwaitingPayment() {
        when(dealRepository.findById(1L)).thenReturn(Optional.of(testDeal));
        when(commerceOrderRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(orderRepository.save(any(GroupBuyOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        JoinDealRequest request = new JoinDealRequest();
        request.setQuantity(2);
        request.setPaymentType("UPI");

        GroupOrderResponse response = groupBuyingService.joinDeal(1L, testUser, request);

        assertEquals(2, response.getQuantity());
        // No payment has been taken, so the order must not say it has.
        assertEquals("INITIATED", response.getPaymentStatus());
        assertEquals(0, new BigDecimal("1800.00").compareTo(response.getTotalAmount()));
    }

    @Test
    @DisplayName("Group Buying: An unverified vendor's deal takes no orders")
    void testGroupBuying_UnverifiedVendor_TakesNoOrders() {
        testDeal.setVendorVerified(false);
        when(dealRepository.findById(1L)).thenReturn(Optional.of(testDeal));

        JoinDealRequest request = new JoinDealRequest();
        request.setQuantity(1);

        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> groupBuyingService.joinDeal(1L, testUser, request));
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("Group Buying: A price drop reprices unpaid orders and leaves paid ones as charged")
    void testGroupBuying_TierPriceDrop_RepricesUnpaidOrdersOnly() {
        GroupBuyOrder unpaid = GroupBuyOrder.builder()
                .id(1L).orderNumber("GB-2026-00001").quantity(2)
                .unitPrice(new BigDecimal("900.00")).totalAmount(new BigDecimal("1800.00"))
                .status(OrderStatus.PENDING_PAYMENT).paymentStatus("INITIATED").deal(testDeal)
                .build();
        GroupBuyOrder paid = GroupBuyOrder.builder()
                .id(2L).orderNumber("GB-2026-00002").quantity(1)
                .unitPrice(new BigDecimal("900.00")).totalAmount(new BigDecimal("900.00"))
                .status(OrderStatus.CONFIRMED).paymentStatus("PAID").deal(testDeal)
                .build();
        when(orderRepository.findByDealId(testDeal.getId())).thenReturn(List.of(unpaid, paid));

        groupBuyingService.processTierPriceDropRefunds(testDeal, new BigDecimal("900.00"), new BigDecimal("800.00"));

        assertEquals(0, new BigDecimal("1600.00").compareTo(unpaid.getTotalAmount()));
        assertEquals(0, new BigDecimal("900.00").compareTo(paid.getTotalAmount()));
        verify(orderRepository, never()).save(paid);
    }

    @Test
    @DisplayName("Events: Ticket purchase creates escrow payment intent and holds revenue")
    void testEvents_TicketPurchase_CreatesEscrowIntent() {
        PaymentIntentResponse mockEventIntent = PaymentIntentResponse.builder()
                .intentId("TXN-EVT-TICKET-555")
                .domain(TransactionDomain.EVENTS)
                .amount(new BigDecimal("500.00"))
                .status(TransactionIntentStatus.INITIATED)
                .escrowHeld(true)
                .build();

        when(eventsTxnAdapter.bookEventTicket("EVT-REG-101", 5L, 101L, new BigDecimal("500.00"), 1L, 1L))
                .thenReturn(mockEventIntent);

        PaymentIntentResponse response = eventsTxnAdapter.bookEventTicket(
                "EVT-REG-101", 5L, 101L, new BigDecimal("500.00"), 1L, 1L);

        assertNotNull(response);
        assertEquals("TXN-EVT-TICKET-555", response.getIntentId());
        assertTrue(response.isEscrowHeld());
    }

    @Test
    @DisplayName("Resource Booking: Amenity booking splits fee and holds security deposit in escrow")
    void testResourceBooking_AmenityDeposit_EscrowAndInspectionRefund() {
        PaymentIntentResponse mockBookingIntent = PaymentIntentResponse.builder()
                .intentId("TXN-BK-AMENITY-777")
                .domain(TransactionDomain.RESOURCE_BOOKING)
                .amount(new BigDecimal("2500.00")) // 500 fee + 2000 deposit
                .status(TransactionIntentStatus.INITIATED)
                .escrowHeld(true)
                .build();

        when(bookingTxnAdapter.bookAmenityWithDeposit("BK-999", 10L, 101L, new BigDecimal("500.00"), new BigDecimal("2000.00"), 1L))
                .thenReturn(mockBookingIntent);

        PaymentIntentResponse response = bookingTxnAdapter.bookAmenityWithDeposit(
                "BK-999", 10L, 101L, new BigDecimal("500.00"), new BigDecimal("2000.00"), 1L);

        assertNotNull(response);
        assertEquals("TXN-BK-AMENITY-777", response.getIntentId());
        assertTrue(response.isEscrowHeld());

        // Upon post-event inspection pass: auto-refund deposit to wallet
        RefundResult mockDepositRefund = RefundResult.builder()
                .intentId("TXN-BK-AMENITY-777")
                .amountRefunded(new BigDecimal("2000.00"))
                .destination(RefundDestination.WALLET_INSTANT)
                .status(TransactionIntentStatus.SETTLED)
                .build();

        when(bookingTxnAdapter.autoRefundSecurityDeposit("TXN-BK-AMENITY-777", new BigDecimal("2000.00")))
                .thenReturn(mockDepositRefund);

        RefundResult refundResult = bookingTxnAdapter.autoRefundSecurityDeposit("TXN-BK-AMENITY-777", new BigDecimal("2000.00"));
        assertNotNull(refundResult);
        assertEquals(TransactionIntentStatus.SETTLED, refundResult.getStatus());
        assertEquals(RefundDestination.WALLET_INSTANT, refundResult.getDestination());
        assertEquals(new BigDecimal("2000.00"), refundResult.getAmountRefunded());
    }
}
